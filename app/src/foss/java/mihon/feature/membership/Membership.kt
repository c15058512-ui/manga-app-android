package mihon.feature.membership

import android.app.Activity
import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object Membership {
    val configured: Boolean = false
    val state = MutableStateFlow(MembershipTransitions.unconfigured()).asStateFlow()

    fun initialize(application: Application) = Unit
    fun logIn(appUserId: String) = Unit
    fun logOut() = Unit
    fun refresh() = Unit
    fun loadPackages(force: Boolean = false) = Unit
    fun purchase(activity: Activity, planId: String) = Unit
    fun restore() = Unit
}
