package mihon.feature.membership

import eu.kanade.tachiyomi.R

data class MembershipPlan(
    val id: String,
    val title: String,
    val formattedPrice: String,
    val billingPeriod: String?,
)

data class MembershipState(
    // Unknown entitlement must never result in an ad request.
    val member: Boolean? = null,
    val packages: List<MembershipPlan> = emptyList(),
    val busy: Boolean = false,
    val message: Int? = null,
    val error: Boolean = false,
    val activeProductId: String? = null,
    val expirationMillis: Long? = null,
)

internal object MembershipTransitions {
    fun unconfigured(): MembershipState = MembershipState(
        member = false,
        message = R.string.billing_unavailable,
    )

    fun loadingPackages(current: MembershipState): MembershipState =
        current.copy(busy = true, message = null, error = false)

    fun packagesLoaded(current: MembershipState, plans: List<MembershipPlan>): MembershipState =
        current.copy(
            busy = false,
            packages = plans,
            message = if (plans.isEmpty()) R.string.billing_unavailable else null,
            error = false,
        )

    fun purchaseCancelled(current: MembershipState): MembershipState =
        current.copy(busy = false)

    fun purchasePending(current: MembershipState): MembershipState =
        current.copy(busy = false, message = R.string.billing_pending, error = false)

    fun entitlementUpdated(
        current: MembershipState,
        active: Boolean,
        productId: String?,
        expirationMillis: Long?,
    ): MembershipState = current.copy(
        member = active,
        activeProductId = if (active) productId else null,
        expirationMillis = if (active) expirationMillis else null,
    )

    fun actionCompleted(
        current: MembershipState,
        active: Boolean,
        productId: String?,
        expirationMillis: Long?,
    ): MembershipState =
        entitlementUpdated(current, active, productId, expirationMillis).copy(
            busy = false,
            message = if (active) null else R.string.membership_not_found,
            error = false,
        )

    fun failed(current: MembershipState, messageRes: Int = R.string.billing_error): MembershipState =
        current.copy(busy = false, message = messageRes, error = true)

    fun refreshFailed(current: MembershipState): MembershipState =
        if (current.member == null) current.copy(error = true, message = R.string.billing_error) else current
}
