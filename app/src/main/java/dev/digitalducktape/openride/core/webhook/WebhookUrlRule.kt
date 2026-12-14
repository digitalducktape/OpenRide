package dev.digitalducktape.openride.core.webhook

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException

/** Whether a webhook address may be used, and why not. */
sealed interface UrlCheck {
    data class Allowed(val uri: URI) : UrlCheck
    data class Refused(val reason: String) : UrlCheck
}

/**
 * Which addresses the ride webhook (#105) may send to. HTTPS goes anywhere. Plain HTTP only goes
 * to the home network: a private IP literal, a single-label name (`umbrel`) or a `.local` name.
 *
 * Android's network security config can't express this rule, so the sender checks it on every
 * send, and the app's cleartext policy is left as it is (see [DefaultWebhookTransport]).
 *
 * [check] examines only the address's text; nothing is looked up, so it never touches the network.
 * Names are resolved when sent, and [DefaultWebhookTransport] refuses plain HTTP unless every
 * address they resolve to passes [isPrivate].
 */
object WebhookUrlRule {
    const val NOT_A_URL = "Enter the full address, starting with https:// or http://"
    const val PLAIN_HTTP_REFUSED = "Use https://. Plain http:// only works on your home network (like 192.168.1.20)."

    fun check(raw: String): UrlCheck {
        val uri = try {
            URI(raw.trim())
        } catch (e: URISyntaxException) {
            return UrlCheck.Refused(NOT_A_URL)
        }
        val host = uri.host
        if (host.isNullOrEmpty()) return UrlCheck.Refused(NOT_A_URL)
        return when (uri.scheme?.lowercase()) {
            "https" -> UrlCheck.Allowed(uri)
            "http" -> if (allowsPlainHttp(host)) UrlCheck.Allowed(uri) else UrlCheck.Refused(PLAIN_HTTP_REFUSED)
            else -> UrlCheck.Refused(NOT_A_URL)
        }
    }

    /** True for a private IP literal, a single-label name or a `.local` name. */
    fun allowsPlainHttp(host: String): Boolean {
        val name = host.removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase()
        if (name.isEmpty()) return false
        if (':' in name) return isPrivateIpv6(name)
        if (IPV4_SHAPE.matches(name)) return isPrivateIpv4(name)
        val labels = name.split('.')
        if (labels.any { it.isEmpty() }) return false
        // A single label must name something: an all-digit or hex one ("3232235777", "0xc0a80101")
        // is an IPv4 address in disguise to the resolver, and could be a public one.
        if (labels.size == 1) return labels[0].any { it in 'a'..'z' } && !HEX_NUMBER.matches(labels[0])
        return labels.last() == "local"
    }

    /**
     * Whether a resolved address is on the home network: the same ranges as [allowsPlainHttp]'s
     * literals. Java maps `::ffff:a.b.c.d` to [Inet4Address], so mapped addresses get the IPv4 check.
     */
    fun isPrivate(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
            address.address.let { isCgnat(it[0].toInt() and 0xff, it[1].toInt() and 0xff) }
        is Inet6Address -> address.isLoopbackAddress || address.isLinkLocalAddress ||
            (address.address[0].toInt() and 0xfe) == 0xfc
        else -> false
    }

    /** 100.64.0.0/10, the shared address space Tailscale gives each device. */
    private fun isCgnat(a: Int, b: Int) = a == 100 && b in 64..127

    /**
     * 10/8, 172.16/12 and 192.168/16 (RFC 1918), 127/8 loopback, 169.254/16 link-local and
     * 100.64/10 (Tailscale). Only the
     * plain dotted-decimal form counts: an octet with a leading zero reads as octal to some
     * resolvers (`010.0.0.1` is 8.0.0.1), so it isn't trusted.
     */
    private fun isPrivateIpv4(name: String): Boolean {
        val parts = name.split('.')
        if (parts.any { it.length > 1 && it.startsWith('0') }) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            a == 127 ||
            (a == 169 && b == 254) ||
            isCgnat(a, b)
    }

    /** `::1`, unique-local fc00::/7 and link-local fe80::/10. [java.net.URI] has already checked the syntax. */
    private fun isPrivateIpv6(name: String): Boolean {
        val address = name.substringBefore('%')
        if (address == "::1") return true
        if (address.startsWith(":")) return false
        val first = address.substringBefore(':').toIntOrNull(16) ?: return false
        return (first and 0xfe00) == 0xfc00 || (first and 0xffc0) == 0xfe80
    }

    private val IPV4_SHAPE = Regex("""\d+\.\d+\.\d+\.\d+""")
    private val HEX_NUMBER = Regex("""0x[0-9a-f]+""")
}
