package mihon.feature.ads

import android.content.Context
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import mihon.app.di.appGraph
import mihon.domain.extension.model.ContentWarning
import mihon.feature.membership.Membership
import tachiyomi.domain.manga.model.ContentRating
import tachiyomi.domain.manga.model.Manga

private object AdConfig {
    const val BANNER = BuildConfig.BANNER_UNIT
    const val INTERSTITIAL = BuildConfig.INTERSTITIAL_UNIT
    private var initialized = false

    fun request(context: Context): AdRequest {
        if (!initialized) {
            MobileAds.initialize(context.applicationContext) {}
            initialized = true
        }
        return AdRequest.Builder().build()
    }
}

@Composable
fun ReaderBanner() {
    val membership by Membership.state.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (membership.member != false || lifecycle != Lifecycle.State.RESUMED) return

    val preferences = LocalContext.current.appGraph.sourcePreferences
    val warnings by remember { preferences.enabledContentWarnings.changes() }.collectAsState(initial = null)
    val rating by remember { preferences.maxContentRating.changes() }.collectAsState(initial = null)
    val filterInstalled by remember { preferences.applyContentWarningsToInstalled.changes() }
        .collectAsState(initial = false)
    if (!filterInstalled || warnings?.contains(ContentWarning.NSFW) != false ||
        (rating ?: ContentRating.Adults) > ContentRating.Teen
    ) {
        return
    }

    val bannerLabel = stringResource(R.string.ad_banner)
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.size(320.dp, 50.dp).semantics { contentDescription = bannerLabel },
            factory = { context ->
                AdView(context).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = AdConfig.BANNER
                    loadAd(AdConfig.request(context))
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

internal class ChapterAds {
    private val breaks = ChapterBreaks()
    private var cached: InterstitialAd? = null
    private var loadedAt = 0L
    private var loading = false

    fun onChapter(activity: ComponentActivity, manga: Manga?, current: Long, next: Long?) {
        val eligible = membershipAllowsAds() && manga != null &&
            (manga.contentRating ?: ContentRating.Teen) <= ContentRating.Teen &&
            activity.appGraph.extensionManager.isSafeSource(manga.source)
        val prefs = activity.getSharedPreferences("ad_frequency", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val due = breaks.advance(current, next, eligible, now, prefs.getLong("last_shown", 0))
        if (!eligible) {
            cached = null
            return
        }
        if (SystemClock.elapsedRealtime() - loadedAt > 55 * 60_000L) cached = null
        val ad = cached
        if (due && ad != null && activity.lifecycle.currentState == Lifecycle.State.RESUMED &&
            activity.hasWindowFocus() && !activity.isFinishing
        ) {
            cached = null
            breaks.shown()
            prefs.edit { putLong("last_shown", now) }
            ad.show(activity)
        } else if (ad == null && !loading) {
            // Only preload here. A late callback must never display an ad over a page or WebView.
            loading = true
            val context = activity.applicationContext
            InterstitialAd.load(
                context,
                AdConfig.INTERSTITIAL,
                AdConfig.request(context),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        loading = false
                        if (membershipAllowsAds()) {
                            cached = ad
                            loadedAt = SystemClock.elapsedRealtime()
                        }
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        loading = false
                    }
                },
            )
        }
    }

    private fun membershipAllowsAds() = Membership.state.value.member == false
}
