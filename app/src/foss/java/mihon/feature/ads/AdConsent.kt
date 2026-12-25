package mihon.feature.ads

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object AdConsent {
    val canRequestAds = MutableStateFlow(false).asStateFlow()
    val privacyOptionsRequired = MutableStateFlow(false).asStateFlow()

    fun requestConsent(activity: Activity) = Unit
    fun showPrivacyOptionsForm(activity: Activity) = Unit
}
