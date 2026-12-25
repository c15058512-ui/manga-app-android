package mihon.feature.membership

import eu.kanade.tachiyomi.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MembershipStateTest {
    @Test
    fun `unconfigured state disables billing and selects free tier`() {
        val state = MembershipTransitions.unconfigured()
        assertEquals(false, state.member)
        assertEquals(R.string.billing_unavailable, state.message)
        assertFalse(state.busy)
    }

    @Test
    fun `loading and empty offerings transition cleanly`() {
        val loading = MembershipTransitions.loadingPackages(
            MembershipState(error = true, message = R.string.billing_error),
        )
        assertTrue(loading.busy)
        assertFalse(loading.error)
        assertNull(loading.message)

        val empty = MembershipTransitions.packagesLoaded(loading, emptyList())
        assertFalse(empty.busy)
        assertEquals(R.string.billing_unavailable, empty.message)

        val plan = MembershipPlan("monthly", "Premium", "€1.99", "P1M")
        val loaded = MembershipTransitions.packagesLoaded(loading, listOf(plan))
        assertEquals(listOf(plan), loaded.packages)
        assertNull(loaded.message)
    }

    @Test
    fun `cancel pending restore and error transitions preserve consistent state`() {
        val busy = MembershipTransitions.loadingPackages(MembershipState())
        val cancelled = MembershipTransitions.purchaseCancelled(busy)
        assertFalse(cancelled.busy)
        assertNull(cancelled.message)

        val pending = MembershipTransitions.purchasePending(busy)
        assertFalse(pending.busy)
        assertEquals(R.string.billing_pending, pending.message)

        val notFound = MembershipTransitions.actionCompleted(
            busy,
            active = false,
            productId = null,
            expirationMillis = null,
        )
        assertEquals(false, notFound.member)
        assertEquals(R.string.membership_not_found, notFound.message)

        val active = MembershipTransitions.actionCompleted(
            busy,
            active = true,
            productId = "monthly",
            expirationMillis = 999L,
        )
        assertEquals(true, active.member)
        assertEquals("monthly", active.activeProductId)
        assertEquals(999L, active.expirationMillis)
        assertNull(active.message)

        val offline = MembershipTransitions.refreshFailed(MembershipState(member = null))
        assertTrue(offline.error)
        assertEquals(R.string.billing_error, offline.message)

        val keepKnown = MembershipTransitions.refreshFailed(active)
        assertFalse(keepKnown.error)
        assertEquals(true, keepKnown.member)
    }
}
