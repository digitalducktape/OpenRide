package dev.digitalducktape.openride.core.webhook

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebhookUrlRuleTest {
    private fun allowed(url: String) = WebhookUrlRule.check(url) is UrlCheck.Allowed

    @Test
    fun `https goes anywhere`() {
        assertTrue(allowed("https://hooks.example.com/openride/abc123"))
        assertTrue(allowed("https://203.0.113.9:8443/ride"))
        assertTrue(allowed("HTTPS://Example.COM"))
    }

    @Test
    fun `plain http to private IPv4 literals is allowed`() {
        listOf(
            "http://10.0.0.5/hook",
            "http://172.16.0.1:8080/hook",
            "http://172.31.255.255/hook",
            "http://192.168.0.10:8123/api/webhook/openride",
            "http://127.0.0.1:9000/",
            "http://169.254.10.20/",
            "http://100.64.0.1/",
            "http://100.101.102.103:8123/",
            "http://100.127.255.255/",
        ).forEach { assertTrue(it, allowed(it)) }
    }

    @Test
    fun `just outside Tailscale's range is public`() {
        listOf("http://100.63.255.255/", "http://100.128.0.1/").forEach { assertFalse(it, allowed(it)) }
    }

    /** [InetAddress.getByAddress] builds an address without any lookup. */
    private fun ip(vararg bytes: Int) = InetAddress.getByAddress(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test
    fun `resolved addresses on the home network are private`() {
        listOf(
            ip(10, 0, 0, 5), ip(172, 16, 0, 1), ip(192, 168, 1, 20), ip(127, 0, 0, 1), ip(169, 254, 1, 1),
            ip(100, 64, 0, 1), ip(100, 127, 255, 255),
            InetAddress.getByName("::1"), InetAddress.getByName("fe80::1"), InetAddress.getByName("fd12:3456::1"),
            InetAddress.getByName("::ffff:192.168.1.20"),
        ).forEach { assertTrue(it.hostAddress, WebhookUrlRule.isPrivate(it)) }
    }

    @Test
    fun `resolved public addresses are not private`() {
        listOf(
            ip(8, 8, 8, 8), ip(203, 0, 113, 9), ip(172, 32, 0, 1), ip(100, 128, 0, 1), ip(192, 169, 0, 1),
            InetAddress.getByName("2001:db8::1"), InetAddress.getByName("::ffff:8.8.8.8"),
        ).forEach { assertFalse(it.hostAddress, WebhookUrlRule.isPrivate(it)) }
    }

    @Test
    fun `plain http to public IPv4 literals is refused`() {
        listOf(
            "http://8.8.8.8/hook",
            "http://172.15.0.1/hook",
            "http://172.32.0.1/hook",
            "http://192.169.0.1/hook",
            "http://11.0.0.1/hook",
            "http://203.0.113.9/hook",
        ).forEach { assertFalse(it, allowed(it)) }
    }

    @Test
    fun `IPv4 written in ways a resolver reads differently is refused`() {
        // 010 is octal 8 to inet_aton: 010.0.0.1 is 8.0.0.1. A bare number or hex is an address too.
        assertFalse(allowed("http://010.0.0.1/"))
        assertFalse(allowed("http://3232235777/"))
        assertFalse(allowed("http://0xc0a80101/"))
        assertFalse(allowed("http://192.168.1.300/"))
    }

    @Test
    fun `plain http to private IPv6 literals is allowed, public refused`() {
        assertTrue(allowed("http://[::1]:8080/"))
        assertTrue(allowed("http://[fd12:3456:789a::1]/hook"))
        assertTrue(allowed("http://[fc00::1]/hook"))
        assertTrue(allowed("http://[fe80::1]/hook"))
        assertFalse(allowed("http://[2001:db8::1]/hook"))
        assertFalse(allowed("http://[::ffff:8.8.8.8]/hook"))
    }

    @Test
    fun `plain http to single-label and dot-local names is allowed`() {
        listOf(
            "http://umbrel/hook",
            "http://homeassistant:8123/api/webhook/x",
            "http://umbrel.local:8080/hook",
            "http://Umbrel.Local/hook",
            "http://nas.lan.local/",
            "http://localhost:3000/",
        ).forEach { assertTrue(it, allowed(it)) }
    }

    @Test
    fun `plain http to any other name is refused with the reason`() {
        listOf(
            "http://example.com/hook",
            "http://umbrel.lan/hook",
            "http://local/hook".replace("local", "local.example.com"),
            "http://evil.local.example.com/",
            "http://localxlocal.com/",
        ).forEach { assertFalse(it, allowed(it)) }
        assertEquals(UrlCheck.Refused(WebhookUrlRule.PLAIN_HTTP_REFUSED), WebhookUrlRule.check("http://example.com/"))
    }

    @Test
    fun `other schemes and non-URLs are refused`() {
        listOf("ftp://192.168.0.10/", "192.168.0.10:8080", "umbrel.local", "", "https://", "http:// spaces .local/", "file:///etc/hosts")
            .forEach { assertEquals(it, UrlCheck.Refused(WebhookUrlRule.NOT_A_URL), WebhookUrlRule.check(it)) }
    }
}
