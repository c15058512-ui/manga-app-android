package mihon.feature.ads

import android.content.Context
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import mihon.feature.membership.Membership
import tachiyomi.domain.manga.model.Manga

private object AdConfig {
    const val BANNER = BuildConfig.BANNER_UNIT
    const val INTERSTITIAL = BuildConfig.INTERSTITIAL_UNIT

    @Volatile
    private var initialized = false

    @Volatile
    private var initializing = false
    private val pending = mutableListOf<() -> Unit>()

    fun isUnitConfigured(unitId: String): Boolean = unitId.isNotBlank()

    fun whenReady(context: Context, onReady: () -> Unit) {
        if (!AdConsent.canRequestAds.value) return
        if (initialized) {
            onReady()
            return
        }
        synchronized(this) {
            pending.add(onReady)
            if (initializing) return
            initializing = true
        }
        MobileAds.initialize(context.applicationContext) {
            val callbacks: List<() -> Unit>
            synchronized(this) {
                initialized = true
                initializing = false
                callbacks = pending.toList()
                pending.clear()
            }
            callbacks.forEach { it() }
        }
    }

    fun request(): AdRequest = AdRequest.Builder().build()
}

@Composable
fun ReaderBanner(
    modifier: Modifier = Modifier,
    hasUnsafeListing: Boolean = false,
) {
    val consentGranted by AdConsent.canRequestAds.collectAsState()
    val membership by Membership.state.collectAsState()
    val context = LocalContext.current
    val preferences = remember(context) { context.appGraph.sourcePreferences }
    val warnings by remember { preferences.enabledContentWarnings.changes() }
        .collectAsState(initial = remember { preferences.enabledContentWarnings.get() })
    val rating by remember { preferences.maxContentRating.changes() }
        .collectAsState(initial = remember { preferences.maxContentRating.get() })
    val filterInstalled by remember { preferences.applyContentWarningsToInstalled.changes() }
        .collectAsState(initial = remember { preferences.applyContentWarningsToInstalled.get() })

    val eligible = AdEligibility.canShowBanner(
        consentGranted = consentGranted,
        isMember = membership.member,
        unitConfigured = AdConfig.isUnitConfigured(AdConfig.BANNER),
        filterInstalled = filterInstalled,
        enabledWarnings = warnings,
        maxContentRating = rating,
        hasUnsafeListing = hasUnsafeListing,
    )
    if (!eligible) return

    val bannerLabel = stringResource(R.string.ad_banner)
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.coerceAtLeast(320)
    val adSize = remember(context, widthDp) {
        AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
    }
    val adView = remember(context, adSize) {
        AdView(context).apply {
            setAdSize(adSize)
            adUnitId = AdConfig.BANNER
            AdConfig.whenReady(context) {
                post {
                    if (AdConsent.canRequestAds.value && Membership.state.value.member == false) {
                        loadAd(AdConfig.request())
                    }
                }
            }
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, adView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> adView.resume()
                Lifecycle.Event.ON_PAUSE -> adView.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            adView.destroy()
        }
    }

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.semantics { contentDescription = bannerLabel },
            factory = { adView },
        )
    }
}

internal class ChapterAds {
    private val breaks = ChapterBreaks()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedLastShown: Long? = null
    private var cached: InterstitialAd? = null
    private var loadedAt = 0L
    private var loading = false

    private fun ensureLastShownLoaded(context: Context) {
        if (cachedLastShown != null) return
        ioScope.launch {
            val prefs = context.getSharedPreferences("ad_frequency", Context.MODE_PRIVATE)
            if (cachedLastShown == null) {
                cachedLastShown = prefs.getLong("last_shown", 0L)
            }
        }
    }

    fun onChapter(
        activity: ComponentActivity,
        manga: Manga?,
        current: Long,
        next: Long?,
        readingMode: Int,
    ) {
        val appContext = activity.applicationContext
        ensureLastShownLoaded(appContext)
        val sourcePreferences = activity.appGraph.sourcePreferences
        val eligible = AdEligibility.canShowChapterAd(
            consentGranted = AdConsent.canRequestAds.value,
            isMember = Membership.state.value.member,
            unitConfigured = AdConfig.isUnitConfigured(AdConfig.INTERSTITIAL),
            hasManga = manga != null,
            isSafeSource = manga != null && activity.appGraph.extensionManager.isSafeSource(manga.source),
            contentRating = manga?.contentRating,
            readingMode = readingMode,
            filterInstalled = sourcePreferences.applyContentWarningsToInstalled.get(),
            enabledWarnings = sourcePreferences.enabledContentWarnings.get(),
        )
        val loadedLastShown = cachedLastShown
        val now = System.currentTimeMillis()
        val due = breaks.advance(current, next, eligible, now, loadedLastShown ?: Long.MAX_VALUE)
        if (!eligible) {
            cached = null
            return
        }
        if (SystemClock.elapsedRealtime() - loadedAt > 55 * 60_000L) cached = null
        val ad = cached
        if (loadedLastShown != null &&
            due &&
            ad != null &&
            activity.lifecycle.currentState == Lifecycle.State.RESUMED &&
            activity.hasWindowFocus() &&
            !activity.isFinishing
        ) {
            cached = null
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdShowedFullScreenContent() {
                    breaks.shown()
                    cachedLastShown = now
                    ioScope.launch {
                        appContext.getSharedPreferences("ad_frequency", Context.MODE_PRIVATE)
                            .edit { putLong("last_shown", now) }
                    }
                }

                override fun onAdFailedToShowFullScreenContent(error: AdError) {
                    cached = null
                }

                override fun onAdDismissedFullScreenContent() {
                    preload(appContext)
                }
            }
            ad.show(activity)
        } else if (ad == null && !loading) {
            // Only preload here. A late callback must never display an ad over a page or WebView.
            preload(appContext)
        }
    }

    private fun preload(context: Context) {
        if (loading || !AdConsent.canRequestAds.value || Membership.state.value.member != false ||
            !AdConfig.isUnitConfigured(AdConfig.INTERSTITIAL)
        ) {
            return
        }
        loading = true
        AdConfig.whenReady(context) {
            InterstitialAd.load(
                context,
                AdConfig.INTERSTITIAL,
                AdConfig.request(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        loading = false
                        if (AdConsent.canRequestAds.value && Membership.state.value.member == false) {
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

    fun clear() {
        cached = null
    }
}
