package com.pdns.switcher.qr.parse

import com.pdns.switcher.qr.model.LinkWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkSafetyTest {

    @Test
    fun cleanHttpsLinkHasNoWarnings() {
        val assessment = LinkSafety.assess("https://example.com/path?q=1")
        assertEquals("https", assessment.scheme)
        assertEquals("example.com", assessment.host)
        assertEquals(emptyList<LinkWarning>(), assessment.warnings)
    }

    @Test
    fun schemeAndHostAreLowercasedAndStandardPortIgnored() {
        val assessment = LinkSafety.assess("HTTPS://Example.COM:443/Index")
        assertEquals("https", assessment.scheme)
        assertEquals("example.com", assessment.host)
        assertEquals(emptyList<LinkWarning>(), assessment.warnings)
    }

    @Test
    fun insecureHttp() {
        assertEquals(listOf(LinkWarning.INSECURE_HTTP), LinkSafety.assess("http://example.com").warnings)
        assertEquals(listOf(LinkWarning.INSECURE_HTTP), LinkSafety.assess("http://example.com:80/").warnings)
    }

    @Test
    fun shortener() {
        assertEquals(listOf(LinkWarning.SHORTENER), LinkSafety.assess("https://bit.ly/abc").warnings)
        assertEquals(listOf(LinkWarning.SHORTENER), LinkSafety.assess("https://www.tinyurl.com/x").warnings)
        assertEquals(listOf(LinkWarning.SHORTENER), LinkSafety.assess("https://t.co/x").warnings)
        assertEquals(emptyList<LinkWarning>(), LinkSafety.assess("https://microsoft.co/x").warnings)
    }

    @Test
    fun ipAddresses() {
        val ipv4 = LinkSafety.assess("https://192.168.1.10/login")
        assertEquals("192.168.1.10", ipv4.host)
        assertEquals(listOf(LinkWarning.IP_ADDRESS), ipv4.warnings)

        val ipv6 = LinkSafety.assess("https://[2001:db8::1]:8443/")
        assertEquals("[2001:db8::1]", ipv6.host)
        assertEquals(listOf(LinkWarning.IP_ADDRESS, LinkWarning.NON_STANDARD_PORT), ipv6.warnings)
    }

    @Test
    fun lookalikeDomains() {
        assertEquals(listOf(LinkWarning.LOOKALIKE_DOMAIN), LinkSafety.assess("https://xn--pple-43d.com/").warnings)
        val cyrillic = LinkSafety.assess("https://аpple.com/")
        assertEquals(listOf(LinkWarning.LOOKALIKE_DOMAIN), cyrillic.warnings)
    }

    @Test
    fun credentialsInUrl() {
        val assessment = LinkSafety.assess("https://paypal.com@evil.example/login")
        assertEquals("evil.example", assessment.host)
        assertEquals(listOf(LinkWarning.CREDENTIALS_IN_URL), assessment.warnings)
        val withPassword = LinkSafety.assess("https://user:pass@example.com:8080/")
        assertEquals("example.com", withPassword.host)
        assertEquals(listOf(LinkWarning.CREDENTIALS_IN_URL, LinkWarning.NON_STANDARD_PORT), withPassword.warnings)
    }

    @Test
    fun nonStandardPort() {
        val assessment = LinkSafety.assess("https://example.com:8080/")
        assertEquals("example.com", assessment.host)
        assertEquals(listOf(LinkWarning.NON_STANDARD_PORT), assessment.warnings)
    }

    @Test
    fun unusualScheme() {
        val market = LinkSafety.assess("market://details?id=com.example")
        assertEquals("market", market.scheme)
        assertEquals("details", market.host)
        assertEquals(listOf(LinkWarning.UNUSUAL_SCHEME), market.warnings)

        val intent = LinkSafety.assess("INTENT://scan/#Intent;end")
        assertEquals("intent", intent.scheme)
        assertTrue(LinkWarning.UNUSUAL_SCHEME in intent.warnings)
    }

    @Test
    fun combinedWarnings() {
        val assessment = LinkSafety.assess("http://admin@10.0.0.1:8080/")
        assertEquals(
            listOf(
                LinkWarning.INSECURE_HTTP,
                LinkWarning.IP_ADDRESS,
                LinkWarning.CREDENTIALS_IN_URL,
                LinkWarning.NON_STANDARD_PORT,
            ),
            assessment.warnings,
        )
    }

    @Test
    fun garbageDoesNotThrow() {
        val assessment = LinkSafety.assess("not a url at all")
        assertEquals("", assessment.scheme)
        LinkSafety.assess("")
        LinkSafety.assess("https://")
        LinkSafety.assess("https://[::1")
    }

    @Test
    fun leadingSlashesAndBackslashesAreSkippedForWebSchemes() {
        val tripleSlash = LinkSafety.assess("https:///xn--pypal-4ve.com/login")
        assertEquals("xn--pypal-4ve.com", tripleSlash.host)
        assertEquals(listOf(LinkWarning.LOOKALIKE_DOMAIN), tripleSlash.warnings)

        val backslash = LinkSafety.assess("https://\\1.2.3.4/")
        assertEquals("1.2.3.4", backslash.host)
        assertEquals(listOf(LinkWarning.IP_ADDRESS), backslash.warnings)

        assertEquals("example.com", LinkSafety.assess("https:example.com/x").host)
    }

    @Test
    fun missingHost() {
        assertEquals(listOf(LinkWarning.MISSING_HOST), LinkSafety.assess("https://").warnings)
        assertEquals(listOf(LinkWarning.MISSING_HOST), LinkSafety.assess("https:///?q=1").warnings)
        assertEquals(
            listOf(LinkWarning.INSECURE_HTTP, LinkWarning.MISSING_HOST, LinkWarning.CREDENTIALS_IN_URL),
            LinkSafety.assess("http://user@/").warnings,
        )
    }

    @Test
    fun percentEncodedHostIsDecodedBeforeChecks() {
        val assessment = LinkSafety.assess("https://p%D0%B0ypal.com/")
        assertTrue(assessment.host.startsWith("xn--"))
        assertEquals(listOf(LinkWarning.LOOKALIKE_DOMAIN), assessment.warnings)
        assertEquals("example.com", LinkSafety.assess("https://ex%61mple.com/").host)
        assertEquals(listOf(LinkWarning.SHORTENER), LinkSafety.assess("https://bit%2Ely/x").warnings)
    }

    @Test
    fun whatwgStyleIpv4Hosts() {
        for (url in listOf(
            "https://127.1/",
            "https://192.168.1/",
            "https://0300.0250.0.1/",
            "https://0xC0.0xA8.0.1/",
            "https://3232235777/",
            "https://0x7f000001/",
            "https://example.com.127/",
        )) {
            assertEquals(url, listOf(LinkWarning.IP_ADDRESS), LinkSafety.assess(url).warnings)
        }
        assertEquals(emptyList<LinkWarning>(), LinkSafety.assess("https://1.example.com/").warnings)
        assertEquals(emptyList<LinkWarning>(), LinkSafety.assess("https://0xcafe.com/").warnings)
    }
}
