package mihon.feature.crash

import android.content.Context
import eu.kanade.tachiyomi.BuildConfig
import io.sentry.Breadcrumb
import io.sentry.Sentry
import io.sentry.android.core.SentryAndroid

object CrashReporter {
    @Volatile
    private var enabled: Boolean = false

    fun init(context: Context, optIn: Boolean) {
        enabled = optIn && BuildConfig.SENTRY_DSN.isNotBlank()
        if (!enabled) return
        if (Sentry.isEnabled()) return
        SentryAndroid.init(context.applicationContext) { options ->
            options.dsn = BuildConfig.SENTRY_DSN
            options.release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
            options.environment = "${BuildConfig.DISTRIBUTION_FLAVOR}-${BuildConfig.BUILD_TYPE}"
            options.dataCollection.userInfo = false
            options.isEnableAutoSessionTracking = false
            options.setBeforeBreadcrumb { breadcrumb, _ -> breadcrumb.also(::scrubBreadcrumb) }
            options.setBeforeSend { event, _ ->
                event.message?.apply {
                    message = message?.let(::scrub)
                    formatted = formatted?.let(::scrub)
                    params = params?.map(::scrub)
                }
                event.exceptions?.forEach { it.value = it.value?.let(::scrub) }
                event.breadcrumbs?.forEach(::scrubBreadcrumb)
                event.request = null
                event
            }
        }
    }

    private val sensitive = listOf(
        Regex("""(?i)\bbearer\s+[^\s,;"']+"""),
        Regex("""eyJ[A-Za-z0-9._=-]+"""),
        Regex("""(?i)passphrase["']?\s*(?:[:=]|\s)\s*.*"""),
        Regex("""[^\s@]+@[^\s@]+"""),
        Regex("""\?[^\s]*"""),
    )

    internal fun scrub(value: String) = sensitive.fold(value) { text, pattern ->
        pattern.replace(text, "[redacted]")
    }

    private fun scrubBreadcrumb(crumb: Breadcrumb) {
        crumb.message = crumb.message?.let(::scrub)
        crumb.data.toMap().forEach { (key, value) ->
            when {
                key.lowercase() in setOf("passphrase", "authorization", "query", "query_string", "email", "token") ->
                    crumb.removeData(key)
                value is String -> crumb.setData(key, scrub(value))
                value is Map<*, *> || value is Collection<*> -> crumb.removeData(key)
            }
        }
    }

    fun setEnabled(context: Context, optIn: Boolean) {
        val shouldEnable = optIn && BuildConfig.SENTRY_DSN.isNotBlank()
        if (shouldEnable == enabled) return
        if (shouldEnable) {
            init(context, true)
        } else {
            enabled = false
            if (Sentry.isEnabled()) {
                Sentry.close()
            }
        }
    }

    fun captureException(throwable: Throwable) {
        if (enabled && Sentry.isEnabled()) {
            Sentry.captureException(throwable)
        }
    }
}
