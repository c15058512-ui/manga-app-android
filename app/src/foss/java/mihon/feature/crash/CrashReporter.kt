package mihon.feature.crash

import android.content.Context

@Suppress("UNUSED_PARAMETER")
object CrashReporter {
    fun init(context: Context, optIn: Boolean) = Unit

    fun setEnabled(context: Context, optIn: Boolean) = Unit

    fun captureException(throwable: Throwable) = Unit
}
