package mihon.feature.membership

import android.app.Activity
import android.app.Application
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.getCustomerInfoWith
import com.revenuecat.purchases.getOfferingsWith
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import com.revenuecat.purchases.purchaseWith
import com.revenuecat.purchases.restorePurchasesWith
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object Membership {
    private const val ENTITLEMENT = "member"

    data class State(
        // Unknown entitlement must never result in an ad request.
        val member: Boolean? = null,
        val packages: List<Package> = emptyList(),
        val busy: Boolean = false,
        val message: Int? = null,
    )

    private var client: Purchases? = null
    val configured: Boolean get() = client != null
    private val current = MutableStateFlow(State())
    val state = current.asStateFlow()

    fun initialize(application: Application) {
        val key = BuildConfig.REVENUECAT_KEY
        if (key.isBlank() || key.endsWith("REPLACE_ME")) {
            current.value = State(member = false, message = R.string.billing_unavailable)
            return
        }
        client = Purchases.configure(PurchasesConfiguration.Builder(application, key).build()).apply {
            updatedCustomerInfoListener = UpdatedCustomerInfoListener(::updateMember)
        }
    }

    fun refresh() {
        client?.getCustomerInfoWith(onSuccess = ::updateMember)
    }

    private fun updateMember(info: CustomerInfo) {
        val active = info.entitlements[ENTITLEMENT]?.isActive == true
        current.update { it.copy(member = active) }
    }

    fun loadPackages() {
        val purchases = client ?: return
        if (current.value.busy || current.value.member == true) return
        current.update { it.copy(busy = true, message = null) }
        purchases.getOfferingsWith(onError = { failed() }) { offerings ->
            val packages = offerings.current?.availablePackages.orEmpty()
            current.update {
                it.copy(
                    busy = false,
                    packages = packages,
                    message = if (packages.isEmpty()) R.string.billing_unavailable else null,
                )
            }
        }
    }

    fun purchase(activity: Activity, plan: Package) {
        val purchases = client ?: return
        if (current.value.busy || current.value.member == true) return
        current.update { it.copy(busy = true, message = null) }
        purchases.purchaseWith(
            PurchaseParams.Builder(activity, plan).build(),
            onError = { _, cancelled ->
                if (cancelled) current.update { it.copy(busy = false) } else failed()
            },
        ) { _, info -> completed(info) }
    }

    fun restore() {
        val purchases = client ?: return
        if (current.value.busy) return
        current.update { it.copy(busy = true, message = null) }
        purchases.restorePurchasesWith(onError = { failed() }, onSuccess = ::completed)
    }

    private fun completed(info: CustomerInfo) {
        updateMember(info)
        current.update {
            it.copy(busy = false, message = if (it.member == true) null else R.string.membership_not_found)
        }
    }

    private fun failed() {
        current.update { it.copy(busy = false, message = R.string.billing_error) }
    }
}
