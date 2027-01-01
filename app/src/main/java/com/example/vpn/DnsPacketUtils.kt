package com.example.vpn

/**
 * Pure-Kotlin IPv4 / UDP / DNS packet parser & builder for HesnDnsVpnService.
 * Handles RFC 1035 domain extraction, ad/tracker domain blocking, and valid IPv4+UDP response wrapping.
 */
object DnsPacketUtils {

    private val blockedSuffixes = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "ads.facebook.com",
        "an.facebook.com",
        "analytics.tiktok.com",
        "ads-api.tiktok.com",
        "ads.twitter.com",
        "analytics.twitter.com",
        "ads.yahoo.com",
        "adnxs.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "criteo.com",
        "criteo.net",
        "outbrain.com",
        "taboola.com",
        "scorecardresearch.com",
        "quantserve.com",
        "advertising.com",
        "admob.com",
        "app-measurement.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "chartboost.com",
        "ironsrc.com",
        "inmobi.com",
        "moatads.com",
        "branch.io",
        "adjust.com",
        "appsflyer.com",
        "mixpanel.com",
        "hotjar.com",
        "segment.io",
        "flurry.com",
        "popads.net",
        "propellerads.com",
        "zedo.com",
        "tapjoy.com"
    )

    data class ParsedUdpDnsQuery(
        val ipHeaderLength: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val srcPort: Int,
        val dstPort: Int,
        val dnsPayload: ByteArray,
        val queryDomain: String?
    )

    /**
     * Parses an IPv4 packet read from the TUN interface. Returns null if not a UDP port 53 DNS query.
     */
    fun parseIpv4UdpDnsQuery(packet: ByteArray, length: Int): ParsedUdpDnsQuery? {
        if (length < 28) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return null // 17 = UDP

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
        val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return null

        val udpLength = ((packet[ihl + 4].toInt() and 0xFF) shl 8) or (packet[ihl + 5].toInt() and 0xFF)
        val payloadOffset = ihl + 8
        val payloadLength = minOf(udpLength - 8, length - payloadOffset)
        if (payloadLength < 12) return null

        val dnsPayload = packet.copyOfRange(payloadOffset, payloadOffset + payloadLength)
        val domain = extractQueryDomain(dnsPayload)

        return ParsedUdpDnsQuery(
            ipHeaderLength = ihl,
            srcIp = srcIp,
            dstIp = dstIp,
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            queryDomain = domain
        )
    }

    /**
     * Extracts the first queried domain name from a raw RFC 1035 DNS message.
     */
    fun extractQueryDomain(dns: ByteArray): String? {
        if (dns.size < 13) return null
        var index = 12
        val parts = mutableListOf<String>()
        var safety = 0
        while (index < dns.size && safety < 64) {
            val labelLen = dns[index].toInt() and 0xFF
            if (labelLen == 0) break
            // Stop on compression pointer in question section
            if ((labelLen and 0xC0) != 0) break
            index++
            if (index + labelLen > dns.size) return null
            parts.add(String(dns, index, labelLen, Charsets.US_ASCII))
            index += labelLen
            safety++
        }
        if (parts.isEmpty()) return null
        return parts.joinToString(".").lowercase()
    }

    /**
     * Checks whether the queried domain matches the built-in ad/tracker blocklist.
     */
    fun isBlockedDomain(domain: String?): Boolean {
        if (domain.isNullOrBlank()) return false
        val normalized = domain.lowercase().trimEnd('.')
        return blockedSuffixes.any { suffix ->
            normalized == suffix || normalized.endsWith(".$suffix")
        }
    }

    /**
     * Builds a clean NXDOMAIN DNS response so blocked trackers fail instantly with zero wait.
     */
    fun buildNxDomainResponse(query: ByteArray): ByteArray {
        val response = query.copyOf()
        if (response.size < 12) return response
        // QR=1 (response), Opcode=0, AA=0, TC=0, RD=copy
        val rd = query[2].toInt() and 0x01
        response[2] = (0x80 or rd).toByte()
        // RA=1, Z=0, RCODE=3 (NXDOMAIN)
        response[3] = 0x83.toByte()
        // ANCOUNT, NSCOUNT, ARCOUNT = 0
        for (i in 6 until 12) {
            response[i] = 0
        }
        return response
    }

    /**
     * Wraps a raw DNS response payload in a valid IPv4 + UDP response packet addressed back to the querying app.
     */
    fun buildIpv4UdpResponse(
        originalQuery: ParsedUdpDnsQuery,
        dnsResponsePayload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val udpTotalLen = udpHeaderLen + dnsResponsePayload.size
        val ipTotalLen = ipHeaderLen + udpTotalLen
        val packet = ByteArray(ipTotalLen)

        // IPv4 Header
        packet[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        packet[1] = 0x00 // DSCP / ECN
        packet[2] = ((ipTotalLen ushr 8) and 0xFF).toByte()
        packet[3] = (ipTotalLen and 0xFF).toByte()
        packet[4] = 0x00
        packet[5] = 0x00
        packet[6] = 0x40.toByte() // Don't Fragment
        packet[7] = 0x00
        packet[8] = 64.toByte() // TTL
        packet[9] = 17.toByte() // Protocol: UDP
        packet[10] = 0x00 // Checksum placeholder
        packet[11] = 0x00

        // Swap Source and Destination IP addresses
        System.arraycopy(originalQuery.dstIp, 0, packet, 12, 4)
        System.arraycopy(originalQuery.srcIp, 0, packet, 16, 4)

        val ipChecksum = computeIpv4Checksum(packet, 0, ipHeaderLen)
        packet[10] = ((ipChecksum ushr 8) and 0xFF).toByte()
        packet[11] = (ipChecksum and 0xFF).toByte()

        // UDP Header (swap ports)
        val udpOffset = ipHeaderLen
        packet[udpOffset] = ((originalQuery.dstPort ushr 8) and 0xFF).toByte()
        packet[udpOffset + 1] = (originalQuery.dstPort and 0xFF).toByte()
        packet[udpOffset + 2] = ((originalQuery.srcPort ushr 8) and 0xFF).toByte()
        packet[udpOffset + 3] = (originalQuery.srcPort and 0xFF).toByte()
        packet[udpOffset + 4] = ((udpTotalLen ushr 8) and 0xFF).toByte()
        packet[udpOffset + 5] = (udpTotalLen and 0xFF).toByte()
        packet[udpOffset + 6] = 0x00
        packet[udpOffset + 7] = 0x00

        // DNS Payload
        System.arraycopy(dnsResponsePayload, 0, packet, udpOffset + udpHeaderLen, dnsResponsePayload.size)

        // Compute valid UDP checksum with IPv4 pseudo-header
        val udpChecksum = computeUdpChecksum(packet, ipHeaderLen, udpTotalLen)
        packet[udpOffset + 6] = ((udpChecksum ushr 8) and 0xFF).toByte()
        packet[udpOffset + 7] = (udpChecksum and 0xFF).toByte()

        return packet
    }

    private fun computeIpv4Checksum(buffer: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + length) {
            val word = ((buffer[i].toInt() and 0xFF) shl 8) or (buffer[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun computeUdpChecksum(packet: ByteArray, udpOffset: Int, udpLength: Int): Int {
        var sum = 0L
        // Pseudo header: src IP (12..15) + dst IP (16..19) + protocol (17) + UDP length
        for (i in 12 until 20 step 2) {
            sum += (((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)).toLong()
        }
        sum += 17L // UDP protocol
        sum += udpLength.toLong()

        var i = udpOffset
        val end = udpOffset + udpLength
        while (i + 1 < end) {
            sum += (((packet[i].toInt() and 0xFF) shl 8) or (packet[i + 1].toInt() and 0xFF)).toLong()
            i += 2
        }
        if (i < end) {
            sum += ((packet[i].toInt() and 0xFF) shl 8).toLong()
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        val result = (sum.inv() and 0xFFFFL).toInt()
        return if (result == 0) 0xFFFF else result
    }
}
