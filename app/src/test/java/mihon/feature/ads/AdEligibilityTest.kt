package mihon.feature.ads

import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.ContentRating

class AdEligibilityTest {
    private val safeWarnings = setOf(ContentWarning.SAFE, ContentWarning.MIXED)

    @Test
    fun `banners fail closed without consent, membership check, unit id, or safe filters`() {
        assertTrue(
            AdEligibility.canShowBanner(
                consentGranted = true,
                isMember = false,
                unitConfigured = true,
                filterInstalled = true,
                enabledWarnings = safeWarnings,
                maxContentRating = ContentRating.Teen,
                hasUnsafeListing = false,
            ),
        )
        assertFalse(
            AdEligibility.canShowBanner(false, false, true, true, safeWarnings, ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, null, true, true, safeWarnings, ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, true, true, true, safeWarnings, ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, false, false, true, safeWarnings, ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, false, true, false, safeWarnings, ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, false, true, true, setOf(ContentWarning.NSFW), ContentRating.Teen),
        )
        assertFalse(
            AdEligibility.canShowBanner(true, false, true, true, safeWarnings, ContentRating.Mature),
        )
        assertFalse(
            AdEligibility.canShowBanner(
                true,
                false,
                true,
                true,
                safeWarnings,
                ContentRating.Teen,
                hasUnsafeListing = true,
            ),
        )
    }

    @Test
    fun `chapter interstitials are suppressed in continuous vertical modes`() {
        assertFalse(
            AdEligibility.canShowChapterAd(
                consentGranted = true,
                isMember = false,
                unitConfigured = true,
                hasManga = true,
                isSafeSource = true,
                contentRating = ContentRating.Everyone,
                readingMode = ReadingMode.WEBTOON.flagValue,
                filterInstalled = true,
                enabledWarnings = safeWarnings,
            ),
        )
        assertFalse(
            AdEligibility.canShowChapterAd(
                consentGranted = true,
                isMember = false,
                unitConfigured = true,
                hasManga = true,
                isSafeSource = true,
                contentRating = ContentRating.Everyone,
                readingMode = ReadingMode.CONTINUOUS_VERTICAL.flagValue,
                filterInstalled = true,
                enabledWarnings = safeWarnings,
            ),
        )
        assertTrue(
            AdEligibility.canShowChapterAd(
                consentGranted = true,
                isMember = false,
                unitConfigured = true,
                hasManga = true,
                isSafeSource = true,
                contentRating = ContentRating.Teen,
                readingMode = ReadingMode.RIGHT_TO_LEFT.flagValue,
                filterInstalled = true,
                enabledWarnings = safeWarnings,
            ),
        )
    }
}
