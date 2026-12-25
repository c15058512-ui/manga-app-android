package mihon.feature.engine

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale

private const val MAX_REDIRECTS = 5
private const val MAX_RESPONSE_BYTES = 6 * 1024 * 1024 // 6 MiB

object EngineHostSecurity {
    fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimEnd('.').removeSurrounding("[", "]").lowercase(Locale.ROOT)
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
            host.endsWith(".internal") || host == "metadata.google.internal"
        ) {
            return true
        }
        // Check literal IPv4 / IPv6
        val ipv4 = host.split('.').mapNotNull { it.toIntOrNull() }
        if (ipv4.size == 4 && host.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))) {
            val (a, b) = ipv4
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 100 && b in 64..127) return true // CGNAT
            if (a == 169 && b == 254) return true // link-local / cloud metadata
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a >= 224) return true
            return false
        }
        if (host.contains(':')) {
            if (host == "::" || host == "::1") return true
            if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")) return true
            if (host.startsWith("::ffff:")) return isPrivateOrLocalHost(host.removePrefix("::ffff:"))
        }
        return false
    }

    fun isPrivateAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 100 && b in 64..127) return true
            if (a == 169 && b == 254) return true
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a >= 224) return true
        } else if (addr is Inet6Address && bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            if ((first and 0xfe) == 0xfc) return true // fc00::/7 ULA
            // IPv4-mapped ::ffff:a.b.c.d
            val isMapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xff) == 0xff && (bytes[11].toInt() and 0xff) == 0xff
            if (isMapped) {
                val v4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                return isPrivateAddress(v4)
            }
        }
        return false
    }

    fun originOf(rawUrl: String): String? {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        val portPart = if (parsed.port == 443) "" else ":${parsed.port}"
        val host = if (parsed.host.contains(':')) "[${parsed.host}]" else parsed.host
        return "https://$host$portPart"
    }

    fun isOriginAllowed(rawUrl: String, exactOrigins: List<String>, wildcardPatterns: List<String>): Boolean {
        val origin = originOf(rawUrl) ?: return false
        if (exactOrigins.any { it.equals(origin, ignoreCase = true) }) return true
        return wildcardPatterns.any { pattern ->
            if (!pattern.startsWith("https://*.")) return@any false
            val suffix = pattern.removePrefix("https://*").lowercase(Locale.ROOT)
            val low = origin.lowercase(Locale.ROOT)
            low.startsWith("https://") && low.endsWith(suffix) && !low.contains("@")
        }
    }
}

@Inject
@SingleIn(AppScope::class)
class EngineHostBridge(
    private val networkHelper: NetworkHelper,
    private val json: Json,
) : QuickJsHostBridge {

    private val sessionClient: OkHttpClient by lazy {
        networkHelper.client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val cookielessClient: OkHttpClient by lazy {
        networkHelper.client.newBuilder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    override fun requestSync(requestJson: String): String {
        return try {
            val req = json.parseToJsonElement(requestJson).jsonObject
            val initialUrl = req["url"]?.jsonPrimitive?.contentOrNull
                ?: throw IOException("Missing request URL")
            val method = (req["method"]?.jsonPrimitive?.contentOrNull ?: "GET").uppercase(Locale.ROOT)
            if (method != "GET" && method != "POST") {
                throw IOException("Unsupported HTTP method: $method")
            }
            val cookiesMode = req["cookies"]?.jsonPrimitive?.contentOrNull ?: "omit"
            val origins = req["origins"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
            val originPatterns = req["originPatterns"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?: emptyList()
            val headersObj = req["headers"] as? JsonObject
            val headerBuilder = Headers.Builder()
            headersObj?.forEach { (k, v) ->
                val value = v.jsonPrimitive.contentOrNull ?: return@forEach
                val lower = k.lowercase(Locale.ROOT)
                if (lower !in FORBIDDEN_HEADERS) {
                    headerBuilder.set(k, value)
                }
            }
            if (headerBuilder["User-Agent"] == null) {
                headerBuilder.set("User-Agent", networkHelper.defaultUserAgentProvider())
            }

            val client = if (cookiesMode == "session") sessionClient else cookielessClient
            var currentUrl = initialUrl
            var currentMethod = method
            val visited = mutableSetOf<String>()

            for (hop in 0..MAX_REDIRECTS) {
                val parsed = currentUrl.toHttpUrlOrNull()
                    ?: throw IOException("Invalid URL: $currentUrl")
                if (!parsed.isHttps) throw IOException("Only HTTPS requests are allowed")
                if (!EngineHostSecurity.isOriginAllowed(currentUrl, origins, originPatterns)) {
                    throw IOException("Unapproved origin: ${EngineHostSecurity.originOf(currentUrl)}")
                }
                if (EngineHostSecurity.isPrivateOrLocalHost(parsed.host)) {
                    throw IOException("Blocked private/local host: ${parsed.host}")
                }
                val resolved = InetAddress.getAllByName(parsed.host)
                if (resolved.any { EngineHostSecurity.isPrivateAddress(it) }) {
                    throw IOException("Blocked DNS resolution to private address: ${parsed.host}")
                }
                if (!visited.add(currentUrl)) throw IOException("Redirect loop detected")

                val request = Request.Builder()
                    .url(parsed)
                    .headers(headerBuilder.build())
                    .method(
                        currentMethod,
                        if (currentMethod == "POST") ByteArray(0).toRequestBody() else null,
                    )
                    .build()

                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        val location = response.header("Location")
                            ?: throw IOException("Redirect without Location header")
                        val nextUrl = parsed.resolve(location)?.toString()
                            ?: throw IOException("Invalid redirect target: $location")
                        if (!EngineHostSecurity.isOriginAllowed(nextUrl, origins, originPatterns)) {
                            throw IOException("Unapproved redirect origin: ${EngineHostSecurity.originOf(nextUrl)}")
                        }
                        currentUrl = nextUrl
                        if (code in setOf(301, 302, 303) && currentMethod == "POST") {
                            currentMethod = "GET"
                        }
                        if (hop == MAX_REDIRECTS) throw IOException("Too many redirects")
                        return@use
                    }

                    val bodyStream = response.body.byteStream()
                    val buf = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val n = bodyStream.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) {
                            throw IOException("Response exceeds 6 MiB limit")
                        }
                        out.write(buf, 0, n)
                    }
                    val contentType = response.header("Content-Type").orEmpty()
                    val retryAfter = response.header("Retry-After")?.toLongOrNull()
                    val bodyText = if (contentType.startsWith("image/", ignoreCase = true)) {
                        ""
                    } else {
                        out.toString(Charsets.UTF_8.name())
                    }
                    return buildJsonObject {
                        put("status", code)
                        put("url", currentUrl)
                        put("contentType", contentType)
                        put("body", bodyText)
                        put("bytes", total)
                        if (retryAfter != null) put("retryAfter", retryAfter)
                    }.toString()
                }
            }
            throw IOException("Too many redirects")
        } catch (e: Exception) {
            buildJsonObject {
                put("status", 0)
                put("url", "")
                put("contentType", "text/plain")
                put("body", e.message ?: "Network error")
                put("bytes", 0)
            }.toString()
        }
    }

    private companion object {
        val FORBIDDEN_HEADERS = setOf(
            "host",
            "cookie",
            "authorization",
            "proxy-authorization",
            "connection",
            "content-length",
            "transfer-encoding",
        )
    }
}
