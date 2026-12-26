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
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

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
        if (host.contains(':') || host.all { it.isDigit() || it == '.' }) {
            return runCatching { isPrivateAddress(InetAddress.getByName(host)) }.getOrDefault(true)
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
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        val portPart = if (parsed.port == 443) "" else ":${parsed.port}"
        val host = if (parsed.host.contains(':')) "[${parsed.host}]" else parsed.host
        return "https://$host$portPart"
    }

    fun isOriginAllowed(rawUrl: String, exactOrigins: List<String>, wildcardPatterns: List<String>): Boolean {
        val origin = originOf(rawUrl) ?: return false
        val url = rawUrl.toHttpUrlOrNull() ?: return false
        if (isPrivateOrLocalHost(url.host) || url.host.split('.').any { it.isEmpty() }) return false
        val exact = exactOrigins.any {
            it.equals(origin, ignoreCase = true) || (url.port == 443 && it.equals("$origin:443", ignoreCase = true))
        }
        if (exact) return true
        return wildcardPatterns.any { pattern ->
            if (!pattern.startsWith("https://*.")) return@any false
            val suffix = pattern.removePrefix("https://*.").lowercase(Locale.ROOT)
            val domain = suffix.substringBefore(':')
            val labels = domain.split('.')
            val port = if (':' in suffix) suffix.substringAfter(':').toIntOrNull() else 443
            labels.size >= 2 && labels.none { it.isEmpty() } && url.port == port &&
                url.host.endsWith(".$domain") && url.host.length > domain.length + 1
        }
    }

    private val forwarded = setOf("accept", "accept-language", "referer", "user-agent")

    fun redirectHeaders(headers: Headers, from: String, to: String): Headers {
        if (originOf(from) == originOf(to)) return headers
        val builder = Headers.Builder()
        for ((key, value) in headers) {
            if (key.lowercase(Locale.ROOT) in forwarded) builder.add(key, value)
        }
        return builder.build()
    }
}

internal class SafePublicDns(private val delegate: Dns) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (addresses.isEmpty() || addresses.any(EngineHostSecurity::isPrivateAddress)) {
            throw UnknownHostException("Blocked private address")
        }
        return addresses
    }
}

private class OriginInterceptor(
    private val origins: List<String>,
    private val patterns: List<String>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        for (hop in 0..MAX_REDIRECTS) {
            val current = request.url.toString()
            if (!EngineHostSecurity.isOriginAllowed(current, origins, patterns)) throw IOException("Blocked origin")
            val response = chain.proceed(request)
            if (!response.isRedirect) return response
            response.use {
                val location = it.header("Location") ?: throw IOException("Missing redirect location")
                val next = request.url.resolve(location) ?: throw IOException("Invalid redirect")
                val builder = request.newBuilder().url(next)
                    .headers(EngineHostSecurity.redirectHeaders(request.headers, current, next.toString()))
                if (it.code in 301..303 && request.method == "POST") builder.get()
                request = builder.build()
            }
        }
        throw IOException("Too many redirects")
    }
}

internal fun retryAfterSeconds(header: String, now: Long = System.currentTimeMillis()): Long? {
    header.trim().toLongOrNull()?.let { return it.coerceAtLeast(0L) }
    return runCatching {
        val time = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        ((time - now + 999) / 1000).coerceAtLeast(0L)
    }.getOrNull()
}

@Inject
@SingleIn(AppScope::class)
class EngineHostBridge(
    private val networkHelper: NetworkHelper,
    private val json: Json,
) : QuickJsHostBridge {

    private val sessionClient: OkHttpClient by lazy {
        networkHelper.client.newBuilder()
            // The general client can launch a WebView outside the pack's origin policy.
            .apply {
                interceptors().clear()
                networkInterceptors().clear()
            }
            .dns(SafePublicDns(networkHelper.client.dns))
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val cookielessClient: OkHttpClient by lazy {
        sessionClient.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
    }

    fun createImageClient(origins: List<String>, originPatterns: List<String>, cookiesMode: String): OkHttpClient {
        val client = if (cookiesMode == "session") sessionClient else cookielessClient
        return client.newBuilder().addInterceptor(OriginInterceptor(origins, originPatterns)).build()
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

            val client = createImageClient(origins, originPatterns, cookiesMode)
            val request = Request.Builder()
                .url(initialUrl)
                .headers(headerBuilder.build())
                .method(method, if (method == "POST") ByteArray(0).toRequestBody() else null)
                .build()

            client.newCall(request).execute().use { response ->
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
                    .substringBefore(';').trim().lowercase(Locale.ROOT)
                val retryAfter = response.header("Retry-After")?.let { retryAfterSeconds(it) }
                val bodyText = if (contentType.startsWith("image/", ignoreCase = true)) {
                    ""
                } else {
                    out.toString((response.body.contentType()?.charset() ?: Charsets.UTF_8).name())
                }
                buildJsonObject {
                    put("status", response.code)
                    put("url", response.request.url.toString())
                    put("contentType", contentType)
                    put("body", bodyText)
                    put("bytes", total)
                    if (retryAfter != null) put("retryAfter", retryAfter)
                }.toString()
            }
        } catch (e: Exception) {
            buildJsonObject {
                put("status", 0)
                put("url", "")
                put("contentType", "text/plain")
                put("body", "")
                put("errorKind", "http")
                put("message", e.message ?: "Network error")
                put("bytes", 0)
            }.toString()
        }
    }

    internal companion object {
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
