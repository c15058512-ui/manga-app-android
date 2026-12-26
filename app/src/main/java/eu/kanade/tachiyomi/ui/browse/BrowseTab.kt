package eu.kanade.tachiyomi.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.result.ResultEffect
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.TabbedScreen
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.ui.browse.extension.ExtensionsViewModel
import eu.kanade.tachiyomi.ui.browse.extension.extensionsTab
import eu.kanade.tachiyomi.ui.browse.migration.sources.migrateSourceTab
import eu.kanade.tachiyomi.ui.browse.source.sourcesTab
import eu.kanade.tachiyomi.ui.home.TopLevelRoute
import eu.kanade.tachiyomi.ui.main.MainActivity
import mihon.app.di.appGraph
import mihon.core.navigation.GlobalSearchRoute
import mihon.core.navigation.LocalNavigator
import mihon.domain.extension.model.ContentWarning
import mihon.feature.ads.ReaderBanner
import mihon.feature.engine.sourcePacksTab
import tachiyomi.i18n.MR

@Composable
fun BrowseTab() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current

    // Hoisted for extensions tab's search bar
    val extensionsViewModel = metroViewModel<ExtensionsViewModel>()
    val extensionsSearchQuery by extensionsViewModel.searchQuery.collectAsStateWithLifecycle()
    val loadedExtensions by context.appGraph.extensionManager.loadedExtensionsFlow
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val packs by context.appGraph.sourcePackStore.packsFlow.collectAsStateWithLifecycle()
    val hasUnsafeInstalled = remember(loadedExtensions, packs) {
        packs.any { it.nsfw } ||
            loadedExtensions.any { it.contentWarning == ContentWarning.NSFW }
    }

    val tabs = if (BuildConfig.APK_EXTENSIONS_ENABLED) {
        listOf(
            sourcesTab(),
            extensionsTab(extensionsViewModel),
            migrateSourceTab(),
        )
    } else {
        listOf(
            sourcesTab(),
            sourcePacksTab(),
            migrateSourceTab(),
        )
    }

    val state = rememberPagerState { tabs.size }

    Column {
        Box(Modifier.weight(1f)) {
            TabbedScreen(
                titleRes = MR.strings.browse,
                tabs = tabs,
                state = state,
                searchQuery = extensionsSearchQuery,
                onChangeSearchQuery = extensionsViewModel::search,
            )
        }
        ReaderBanner(
            modifier = Modifier.navigationBarsPadding(),
            hasUnsafeListing = hasUnsafeInstalled || state.currentPage == 2,
        )
    }

    LaunchedEffect(Unit) {
        (context as? MainActivity)?.ready = true
    }

    ResultEffect<BrowseShowExtensionsEvent> {
        state.scrollToPage(1)
    }

    ResultEffect<Unit>(resultKey = TopLevelRoute.Browse.reselectEventKey) {
        navigator.push(GlobalSearchRoute())
    }
}

data object BrowseShowExtensionsEvent
