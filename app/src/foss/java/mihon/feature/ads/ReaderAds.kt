package mihon.feature.ads

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tachiyomi.domain.manga.model.Manga

@Composable
fun ReaderBanner(
    modifier: Modifier = Modifier,
    hasUnsafeListing: Boolean = false,
) = Unit

internal class ChapterAds {
    fun onChapter(
        activity: ComponentActivity,
        manga: Manga?,
        current: Long,
        next: Long?,
        readingMode: Int,
    ) = Unit

    fun clear() = Unit
}
