package mihon.feature.membership

import android.app.Activity
import android.app.Application
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesErrorCode
import com.revenuecat.purchases.getCustomerInfoWith
import com.revenuecat.purchases.getOfferingsWith
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import com.revenuecat.purchases.purchaseWith
import com.revenuecat.purchases.restorePurchasesWith
import eu.kanade.tachiyomi.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object Membership {
    private const val ENTITLEMENT = "member"

    private var client: Purchases? = null
    private var packageMap: Map<String, Package> = emptyMap()
    val configured: Boolean get() = client != null
    private val current = MutableStateFlow(MembershipState())
    val state = current.asStateFlow()

    fun initialize(application: Application) {
        val key = BuildConfig.REVENUECAT_KEY
        if (key.isBlank() || key.endsWith("REPLACE_ME")) {
            current.value = MembershipTransitions.unconfigured()
            return
        }
        client = Purchases.configure(PurchasesConfiguration.Builder(application, key).build()).apply {
            updatedCustomerInfoListener = UpdatedCustomerInfoListener(::updateMember)
        }
        refresh()
    }

    fun logIn(appUserId: String) {
        val purchases = client ?: return
        runCatching { purchases.logIn(appUserId) }.getOrElse { refresh() }
    }

    fun logOut() {
        val purchases = client ?: return
        runCatching { if (!purchases.isAnonymous) purchases.logOut() }.getOrElse { refresh() }
    }

    fun refresh() {
        client?.getCustomerInfoWith(
            onError = { current.update(MembershipTransitions::refreshFailed) },
            onSuccess = ::updateMember,
        )
    }

    private fun updateMember(info: CustomerInfo) {
        val ent = info.entitlements[ENTITLEMENT]
        val active = ent?.isActive == true
        current.update {
            MembershipTransitions.entitlementUpdated(
                it,
                active = active,
                productId = ent?.productIdentifier,
                expirationMillis = ent?.expirationDate?.time,
            )
        }
    }

    fun loadPackages(force: Boolean = false) {
        val purchases = client ?: return
        if (current.value.busy || current.value.member == true) return
        if (!force && current.value.packages.isNotEmpty()) return
        current.update(MembershipTransitions::loadingPackages)
        purchases.getOfferingsWith(onError = { failed() }) { offerings ->
            val available = offerings.current?.availablePackages.orEmpty()
            packageMap = available.associateBy { it.identifier }
            val plans = available.map { pkg ->
                MembershipPlan(
                    id = pkg.identifier,
                    title = pkg.product.name,
                    formattedPrice = pkg.product.price.formatted,
                    billingPeriod = pkg.product.period?.iso8601,
                )
            }
            current.update { MembershipTransitions.packagesLoaded(it, plans) }
        }
    }

    fun purchase(activity: Activity, planId: String) {
        val purchases = client ?: return
        val pkg = packageMap[planId] ?: return
        if (current.value.busy || current.value.member == true) return
        current.update(MembershipTransitions::loadingPackages)
        purchases.purchaseWith(
            PurchaseParams.Builder(activity, pkg).build(),
            onError = { error, cancelled ->
                when {
                    cancelled -> current.update(MembershipTransitions::purchaseCancelled)
                    error.code == PurchasesErrorCode.PaymentPendingError ->
                        current.update(MembershipTransitions::purchasePending)
                    else -> failed()
                }
            },
        ) { _, info -> completed(info) }
    }

    fun restore() {
        val purchases = client ?: return
        if (current.value.busy) return
        current.update(MembershipTransitions::loadingPackages)
        purchases.restorePurchasesWith(onError = { failed() }, onSuccess = ::completed)
    }

    private fun completed(info: CustomerInfo) {
        val ent = info.entitlements[ENTITLEMENT]
        val active = ent?.isActive == true
        current.update {
            MembershipTransitions.actionCompleted(
                it,
                active = active,
                productId = ent?.productIdentifier,
                expirationMillis = ent?.expirationDate?.time,
            )
        }
    }

    private fun failed() {
        current.update { MembershipTransitions.failed(it) }
    }
}
