package mihon.feature.ads

import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import mihon.domain.extension.model.ContentWarning
import tachiyomi.domain.manga.model.ContentRating

internal object AdEligibility {
    fun canShowBanner(
        consentGranted: Boolean,
        isMember: Boolean?,
        unitConfigured: Boolean,
        filterInstalled: Boolean,
        enabledWarnings: Set<ContentWarning>?,
        maxContentRating: ContentRating?,
        hasUnsafeListing: Boolean = false,
    ): Boolean {
        if (!consentGranted || isMember != false || !unitConfigured) return false
        if (!filterInstalled || hasUnsafeListing) return false
        if (enabledWarnings == null || ContentWarning.NSFW in enabledWarnings) return false
        return (maxContentRating ?: ContentRating.Adults) <= ContentRating.Teen
    }

    fun isContinuousReadingMode(readingMode: Int): Boolean {
        return ReadingMode.fromPreference(readingMode).type is ReadingMode.ViewerType.Webtoon
    }

    fun canShowChapterAd(
        consentGranted: Boolean,
        isMember: Boolean?,
        unitConfigured: Boolean,
        hasManga: Boolean,
        isSafeSource: Boolean,
        contentRating: ContentRating?,
        readingMode: Int,
        filterInstalled: Boolean,
        enabledWarnings: Set<ContentWarning>?,
    ): Boolean {
        if (!consentGranted || isMember != false || !unitConfigured) return false
        if (!hasManga || !isSafeSource || isContinuousReadingMode(readingMode)) return false
        if (!filterInstalled || enabledWarnings == null || ContentWarning.NSFW in enabledWarnings) return false
        return (contentRating ?: ContentRating.Teen) <= ContentRating.Teen
    }
}
