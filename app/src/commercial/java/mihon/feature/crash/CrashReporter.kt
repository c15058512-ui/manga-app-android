package mihon.feature.crash

import android.content.Context
import eu.kanade.tachiyomi.BuildConfig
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
            options.isSendDefaultPii = false
            options.isEnableAutoSessionTracking = false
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
