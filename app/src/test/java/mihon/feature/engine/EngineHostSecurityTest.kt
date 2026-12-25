package mihon.feature.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress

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
}
