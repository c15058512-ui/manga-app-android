package mihon.feature.ads

import android.app.Activity
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

object AdConsent {
    private val canRequest = MutableStateFlow(false)
    val canRequestAds = canRequest.asStateFlow()

    private val privacyOptions = MutableStateFlow(false)
    val privacyOptionsRequired = privacyOptions.asStateFlow()

    @Volatile
    private var requested = false

    fun requestConsent(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        sync(info)
        if (requested) return
        requested = true

        val params = ConsentRequestParameters.Builder().build()
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) {
                        logcat(LogPriority.WARN) { "UMP form error: ${formError.message}" }
                    }
                    sync(info)
                }
            },
            { requestError ->
                logcat(LogPriority.WARN) { "UMP update error: ${requestError.message}" }
                sync(info)
            },
        )
    }

    fun showPrivacyOptionsForm(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            if (formError != null) {
                logcat(LogPriority.WARN) { "UMP privacy options error: ${formError.message}" }
            }
            sync(info)
        }
    }

    private fun sync(info: ConsentInformation) {
        canRequest.value = info.canRequestAds()
        privacyOptions.value =
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }
}
