package app.bulls.downloadmanager.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import app.bulls.downloadmanager.Graph
import app.bulls.downloadmanager.browser.BrowserTab
import app.bulls.downloadmanager.browser.PullListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Material's pull-to-refresh around a web page. A WebView keeps its touches to itself, so it reports the pull
 * (see PullGesture), and this moves Material's own circle with it.
 */
@Composable
fun RefreshablePage(tab: BrowserTab, content: @Composable BoxScope.() -> Unit) {
    val tabs = Graph.tabs
    val state = rememberPullToRefreshState()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val reach = with(LocalDensity.current) { PullToRefreshDefaults.PositionalThreshold.toPx() }
    val isAllowed = rememberUpdatedState(tab.url.isNotEmpty() && tab.reader == null && !tab.isPreparingReader && tab.problem == null && tabs.fullscreenView == null)
    val view = tab.webView

    DisposableEffect(view, reach) {
        val listener = Puller(state, scope, reach, { isAllowed.value }, haptics::tick, { tab.isRefreshing }) { tabs.refreshByPull(tab) }
        view?.pullListener = listener
        onDispose { if (view?.pullListener === listener) view.pullListener = null }
    }
    // Material hides the circle when the loading ends. This also covers a page that was ready before the circle came to rest.
    LaunchedEffect(tab, tab.isRefreshing) { if (!tab.isRefreshing) state.animateToHidden() }

    PullToRefreshBox(
        isRefreshing = tab.isRefreshing,
        onRefresh = { tabs.refreshByPull(tab) },
        modifier = Modifier.fillMaxSize(),
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = tab.isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        content = content,
    )
}

/** Turns the way of the finger into the way of the circle. */
internal class Puller(
    private val state: PullToRefreshState,
    private val scope: CoroutineScope,
    private val reach: Float,
    private val allowed: () -> Boolean,
    private val onReached: () -> Unit,
    private val isRefreshing: () -> Boolean,
    private val refresh: () -> Unit,
) : PullListener {
    private var part = 0f

    override val isAllowed: Boolean get() = allowed() && !isRefreshing()

    override fun onPull(pixels: Float) {
        val next = follow(pixels)
        if (part < 1f && next >= 1f) onReached()
        part = next
        scope.launch { state.snapTo(next) }
    }

    override fun onRelease(isCancelled: Boolean) {
        val isEnough = part >= 1f && !isCancelled && allowed()
        part = 0f
        if (isEnough) refresh()
        scope.launch {
            if (isEnough && isRefreshing()) state.animateToThreshold()
            // Pages from the phone's own cache can be ready before the circle has come to rest.
            if (!isRefreshing()) state.animateToHidden()
        }
    }

    /** The circle moves half as far as the finger, and more slowly behind the point where letting go reloads. */
    private fun follow(pixels: Float): Float {
        val way = pixels * 0.5f / reach
        return if (way <= 1f) way else 1f + (way - 1f).coerceAtMost(2f) * 0.25f
    }
}
