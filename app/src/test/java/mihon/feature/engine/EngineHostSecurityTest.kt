package mihon.feature.engine

import eu.kanade.tachiyomi.source.model.Page
import io.mockk.mockk
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.Headers.Companion.headersOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

class EngineHostSecurityTest {

    @Test
    fun blocksLocalAndPrivateHosts() {
        listOf(
            "localhost",
            "api.localhost",
            "router.local",
            "metadata.google.internal",
            "127.0.0.1",
            "10.0.0.5",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.10.1",
            "169.254.169.254",
            "100.64.0.1",
            "::1",
            "fc00::1",
            "fd12::1",
            "fe80::1",
            "::ffff:127.0.0.1",
            "",
        ).forEach { host ->
            assertTrue(EngineHostSecurity.isPrivateOrLocalHost(host), "Expected blocked: $host")
        }
    }

    @Test
    fun allowsPublicHosts() {
        listOf("example.com", "cdn.mangadex.org", "1.1.1.1", "8.8.8.8", "172.32.0.1").forEach { host ->
            assertFalse(EngineHostSecurity.isPrivateOrLocalHost(host), "Expected allowed: $host")
        }
    }

    @Test
    fun blocksPrivateInetAddresses() {
        assertTrue(EngineHostSecurity.isPrivateAddress(InetAddress.getByName("127.0.0.1")))
        assertTrue(EngineHostSecurity.isPrivateAddress(InetAddress.getByName("10.1.2.3")))
        assertTrue(EngineHostSecurity.isPrivateAddress(InetAddress.getByName("169.254.169.254")))
        assertTrue(EngineHostSecurity.isPrivateAddress(InetAddress.getByName("192.168.0.1")))
        assertFalse(EngineHostSecurity.isPrivateAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun validatesHttpsOriginsAndWildcards() {
        assertEquals("https://demo.example", EngineHostSecurity.originOf("https://demo.example/page/1"))
        assertNull(EngineHostSecurity.originOf("http://demo.example/page/1"))
        assertTrue(
            EngineHostSecurity.isOriginAllowed(
                "https://cdn1.demo.example/img.jpg",
                listOf("https://demo.example"),
                listOf("https://*.demo.example"),
            ),
        )
        assertFalse(
            EngineHostSecurity.isOriginAllowed(
                "https://evil.example/img.jpg",
                listOf("https://demo.example"),
                listOf("https://*.demo.example"),
            ),
        )
        assertFalse(
            EngineHostSecurity.isOriginAllowed(
                "http://demo.example/img.jpg",
                listOf("https://demo.example"),
                emptyList(),
            ),
        )
    }

    @Test
    fun rejectsInvalidWildcardsAndPorts() {
        val patterns = listOf("https://*.example.com")
        val invalid =
            listOf("example.com", "evil-example.com", "a..example.com", "a.example.com:8443", "guest@a.example.com")
        invalid.forEach {
            assertFalse(EngineHostSecurity.isOriginAllowed("https://$it", emptyList(), patterns))
        }
        assertFalse(EngineHostSecurity.isOriginAllowed("https://a.com", emptyList(), listOf("https://*.com")))
        val explicit = listOf("https://*.example.com:8443")
        assertTrue(EngineHostSecurity.isOriginAllowed("https://a.example.com:8443", emptyList(), explicit))
    }

    @Test
    fun redirectsForwardOnlySpecHeaders() {
        val headers = headersOf(
            "X-Private", "hidden", "Accept", "*/*", "Accept-Language", "en", "Referer", "ref", "User-Agent", "ua",
        )
        val from = "https://one.example"
        assertEquals(headers, EngineHostSecurity.redirectHeaders(headers, from, "$from/a"))
        val result = EngineHostSecurity.redirectHeaders(headers, from, "https://two.example")
        assertEquals(setOf("Accept", "Accept-Language", "Referer", "User-Agent"), result.names())
    }

    @Test
    fun rejectsMixedDnsAnswersAndRebinding() {
        val public = InetAddress.getByName("1.1.1.1")
        val local = InetAddress.getByName("127.0.0.1")
        var count = 0
        val dns = SafePublicDns(object : Dns {
            override fun lookup(hostname: String) = if (count++ == 0) listOf(public) else listOf(public, local)
        })
        assertEquals(listOf(public), dns.lookup("demo.example"))
        assertThrows<UnknownHostException> { dns.lookup("demo.example") }
    }

    private fun source(id: Long, packId: String = "demo"): DeclarativeSource {
        val pack = DeclarativeSource.parsePack(
            """{"id":"$packId","name":"Demo","language":"en","baseUrl":"https://demo.example",
                "mihonId":"$id","imageOrigins":["https://*.cdn.example","https://127.0.0.1"],
                "imageHeaders":{"Authorization":"bad","Cookie":"bad","Host":"bad","User-Agent":"test"}}""",
            Json,
        )
        return DeclarativeSource(pack, mockk(), Json, mockk())
    }

    @Test
    fun imageRequestsRequireAllowedPublicHttpsAndDropForbiddenHeaders() {
        val source = source(1)
        listOf("http://demo.example", "https://127.0.0.1", "https://other.example").forEach {
            assertThrows<IOException> { val _ = source.imageRequest(Page(imageUrl = it)) }
        }
        val request = source.imageRequest(Page(imageUrl = "https://a.cdn.example/image"))
        assertEquals("test", request.header("User-Agent"))
        EngineHostBridge.FORBIDDEN_HEADERS.forEach { assertNull(request.header(it)) }
    }

    @Test
    fun rejectsReservedAndConflictingSourceIds() {
        assertThrows<IllegalArgumentException> { requireSourceIdAvailable(source(0), emptyList()) }
        assertThrows<IllegalArgumentException> { requireSourceIdAvailable(source(1), listOf(source(1, "other"))) }
        requireSourceIdAvailable(source(1), listOf(source(1)))
    }

    @Test
    fun supportsBothRetryAfterFormats() {
        assertEquals(20L, retryAfterSeconds("20"))
        assertEquals(20L, retryAfterSeconds("Thu, 01 Jan 1970 00:00:20 GMT", 0))
    }
}
