package app.ytf.ui

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import app.ytf.YoutubeHosts
import app.ytf.YoutubeSuggest
import app.ytf.YtfApplication
import app.ytf.ui.theme.Ink
import app.ytf.ui.theme.Mute
import app.ytf.ui.theme.Panel
import app.ytf.ui.theme.Paper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession

private enum class Tab { Home, Shorts, Search, You }

private fun newSession(): GeckoSession {
    return GeckoSession(
        GeckoSessionSettings.Builder()
            .useTrackingProtection(false)
            .suspendMediaWhenInactive(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .userAgentOverride(YoutubeHosts.FIREFOX_UA)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build(),
    ).also { session ->
        session.setActive(true)
        session.setFocused(true)
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    }
}

private fun isWatchUrl(url: String?): Boolean {
    val value = url.orEmpty()
    return value.contains("/watch") || value.contains("/shorts/")
}

@Composable
fun YtfScreen(
    runtime: GeckoRuntime,
    startUrl: String,
    onFullscreenChange: (Boolean) -> Unit,
    onWatchingChange: (Boolean) -> Unit,
) {
    val mainSession = remember {
        YtfApplication.instance.mainSession ?: newSession().also { session ->
            YtfApplication.instance.mainSession = session
        }
    }
    val spareSession = remember {
        YtfApplication.instance.spareSession ?: newSession().also { session ->
            YtfApplication.instance.spareSession = session
        }
    }
    var contentSession by remember { mutableStateOf(mainSession) }
    var miniSession by remember { mutableStateOf<GeckoSession?>(null) }
    var miniUrl by remember { mutableStateOf("") }
    var popupSession by remember { mutableStateOf<GeckoSession?>(null) }
    var mainView by remember { mutableStateOf<GeckoView?>(null) }
    var spareView by remember { mutableStateOf<GeckoView?>(null) }

    var canGoBack by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(!mainSession.isOpen) }
    var firstPaint by remember { mutableStateOf(mainSession.isOpen) }
    var showLoader by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(Tab.Home) }
    var query by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var blockedHint by remember { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    var authInProgress by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(YtfApplication.instance.signedIn) }
    var overlayOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var needsReattach by remember { mutableStateOf(false) }
    var lastGoodUrl by remember { mutableStateOf(startUrl) }
    var suppressLoader by remember { mutableStateOf(false) }

    fun otherSession(session: GeckoSession): GeckoSession {
        return if (session === spareSession) mainSession else spareSession
    }

    fun viewFor(session: GeckoSession): GeckoView? {
        return if (session === spareSession) spareView else mainView
    }

    fun keepSessionAlive(session: GeckoSession) {
        session.setActive(true)
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    }

    fun activeSession(): GeckoSession = popupSession ?: contentSession

    fun bindFrontSession() {
        val front = popupSession ?: contentSession
        val view = viewFor(contentSession) ?: return
        if (view.session !== front) {
            view.setSession(front)
        }
        keepSessionAlive(front)
        front.setFocused(miniSession == null)
        if (miniSession != null) {
            front.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        }
        miniSession?.let { mini ->
            keepSessionAlive(mini)
            mini.setFocused(true)
            YtfApplication.instance.resumePlayback(mini)
        }
    }

    fun restorePinnedSessions() {
        if (mainView?.session !== mainSession && popupSession == null) {
            mainView?.setSession(mainSession)
        }
        if (spareView?.session !== spareSession && popupSession == null) {
            spareView?.setSession(spareSession)
        }
        bindFrontSession()
    }

    fun attachIfNeeded(view: GeckoView?, session: GeckoSession?) {
        if (view == null || session == null || !view.isAttachedToWindow) return
        if (view.session !== session) {
            view.releaseSession()
            view.setSession(session)
        }
        session.setActive(true)
        session.setFocused(true)
        (view as? KeepAliveGeckoView)?.restoreDisplay()
    }

    fun reattachViewsAfterResume() {
        val popup = popupSession
        if (popup != null) {
            attachIfNeeded(viewFor(contentSession), popup)
        } else {
            attachIfNeeded(mainView, mainSession)
            attachIfNeeded(spareView, spareSession)
        }
        restorePinnedSessions()
        (mainView as? KeepAliveGeckoView)?.restoreDisplay()
        (spareView as? KeepAliveGeckoView)?.restoreDisplay()
        firstPaint = true
        loading = false
        showLoader = false
        suppressLoader = true
        val visible = popup ?: contentSession
        visible.setActive(true)
        visible.setFocused(true)
        val restore = lastGoodUrl.takeIf { YoutubeHosts.isYoutubeContent(it) || YoutubeHosts.isGoogleAuth(it) }
            ?: startUrl
        if (currentUrl.isBlank() || currentUrl == "about:blank") {
            Log.w("YTF", "Resume found blank page, reloading $restore")
            visible.loadUri(restore)
            currentUrl = restore
        }
        YtfApplication.instance.notifyForeground()
        if (!YtfApplication.instance.userPaused && (YtfApplication.instance.holdPlayback || isWatchUrl(currentUrl))) {
            YtfApplication.instance.resumePlayback(visible)
        }
        miniSession?.let { player ->
            keepSessionAlive(player)
            YtfApplication.instance.setKeepAlive(true, player)
            YtfApplication.instance.setMiniplayer(true, player)
        }
    }

    fun closePopup() {
        val popup = popupSession ?: return
        popupSession = null
        popup.close()
        restorePinnedSessions()
        signingIn = false
    }

    fun finishSignIn() {
        if (!authInProgress && popupSession == null && !signingIn) {
            contentSession.load(
                GeckoSession.Loader()
                    .uri(YoutubeHosts.HOME)
                    .flags(GeckoSession.LOAD_FLAGS_BYPASS_CACHE),
            )
            currentUrl = YoutubeHosts.HOME
            tab = Tab.Home
            return
        }
        authInProgress = false
        signingIn = false
        val popup = popupSession
        popupSession = null
        popup?.close()
        restorePinnedSessions()
        loading = false
        showLoader = false
        contentSession.load(
            GeckoSession.Loader()
                .uri(YoutubeHosts.HOME)
                .flags(GeckoSession.LOAD_FLAGS_BYPASS_CACHE),
        )
        currentUrl = YoutubeHosts.HOME
        lastGoodUrl = YoutubeHosts.HOME
        tab = Tab.Home
        mainHandler.postDelayed({
            contentSession.setActive(true)
            YtfApplication.instance.notifyForeground()
        }, 250)
    }

    fun holdMiniPlayback(player: GeckoSession) {
        keepSessionAlive(player)
        player.setFocused(true)
        contentSession.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        YtfApplication.instance.setKeepAlive(true, player)
        YtfApplication.instance.setMiniplayer(true, player)
        listOf(120L, 360L, 800L).forEach { wait ->
            mainHandler.postDelayed({
                if (miniSession === player) {
                    keepSessionAlive(player)
                    YtfApplication.instance.setMiniplayer(true, player)
                }
            }, wait)
        }
    }

    fun closeMiniplayer() {
        val mini = miniSession ?: return
        miniSession = null
        YtfApplication.instance.setMiniplayer(false, mini)
        YtfApplication.instance.setKeepAlive(false, mini)
        YtfApplication.instance.pausePlayback(mini)
        onWatchingChange(isWatchUrl(currentUrl))
    }

    fun expandMiniplayer() {
        val player = miniSession ?: return
        miniSession = null
        contentSession = player
        currentUrl = miniUrl.ifBlank { currentUrl }
        tab = tabFor(currentUrl)
        YtfApplication.instance.setMiniplayer(false, player)
        keepSessionAlive(player)
        player.setFocused(true)
        YtfApplication.instance.resumePlayback(player)
        onWatchingChange(true)
        mainHandler.postDelayed({
            keepSessionAlive(player)
            YtfApplication.instance.resumePlayback(player)
            YtfApplication.instance.setKeepAlive(false, player)
        }, 220)
    }

    fun enterMiniplayer(url: String) {
        val player = contentSession
        val next = otherSession(player)
        if (!next.isOpen) next.open(runtime)
        miniUrl = currentUrl
        miniSession = player
        contentSession = next
        holdMiniPlayback(player)
        keepSessionAlive(next)
        next.setFocused(false)
        next.loadUri(url)
        onWatchingChange(true)
    }

    fun open(url: String) {
        closePopup()
        signingIn = YoutubeHosts.isGoogleAuth(url)
        if (signingIn) authInProgress = true
        if (isWatchUrl(url)) {
            if (miniSession != null) closeMiniplayer()
            contentSession.loadUri(url)
            return
        }
        if (isWatchUrl(currentUrl) && miniSession == null) {
            enterMiniplayer(url)
            return
        }
        contentSession.loadUri(url)
    }

    fun navigateApp(url: String) {
        closePopup()
        signingIn = YoutubeHosts.isGoogleAuth(url)
        if (isWatchUrl(currentUrl) && miniSession == null && url != currentUrl) {
            enterMiniplayer(url)
            return
        }
        if (YtfApplication.instance.navigateInPage(url, contentSession)) {
            mainHandler.postDelayed({
                if (YtfApplication.instance.lastNavigateHandled != true) {
                    contentSession.loadUri(url)
                }
            }, 320)
            return
        }
        contentSession.loadUri(url)
    }

    LaunchedEffect(Unit) {
        while (true) {
            val nextSignedIn = YtfApplication.instance.signedIn
            val nextOverlay = YtfApplication.instance.overlayOpen
            if (signedIn != nextSignedIn) {
                signedIn = nextSignedIn
                if (nextSignedIn && authInProgress) finishSignIn()
            }
            if (overlayOpen != nextOverlay) overlayOpen = nextOverlay
            delay(400)
        }
    }

    fun attachDelegates(session: GeckoSession, popup: Boolean) {
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBackValue: Boolean) {
                if (session === popupSession || session === contentSession) {
                    canGoBack = canGoBackValue || popupSession != null
                }
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (session === miniSession) return
                if (session !== contentSession && session !== popupSession) return
                Log.i("YTF", "Location ${if (session === popupSession) "popup" else "content"}: $url")
                val unwrapped = YoutubeHosts.unwrapAppLink(url)
                if (unwrapped != null) {
                    Log.i("YTF", "Unwrapped location $url -> $unwrapped")
                    if (authInProgress || signingIn) {
                        finishSignIn()
                    } else {
                        session.loadUri(unwrapped)
                    }
                    return
                }
                // Spare sessions start on about:blank. Restoring that URL reloads the
                // watch page into the browse session and breaks the mini player.
                if (url == "about:blank") {
                    return
                }
                currentUrl = url.orEmpty()
                if (YoutubeHosts.isYoutubeContent(url) || YoutubeHosts.isGoogleAuth(url)) {
                    lastGoodUrl = url.orEmpty()
                }
                tab = tabFor(url)
                if (YoutubeHosts.isGoogleAuth(url)) {
                    signingIn = true
                    authInProgress = true
                } else if (authInProgress && YoutubeHosts.isYoutubeContent(url)) {
                    finishSignIn()
                    return
                } else {
                    signingIn = false
                }
                if (miniSession != null && isWatchUrl(currentUrl) && session === contentSession && !suppressLoader) {
                    closeMiniplayer()
                }
                onWatchingChange(miniSession != null || isWatchUrl(currentUrl))
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny> {
                val unwrapped = YoutubeHosts.unwrapAppLink(request.uri)
                if (unwrapped != null) {
                    Log.i("YTF", "Unwrapped load ${request.uri} -> $unwrapped")
                    mainHandler.post {
                        if (authInProgress || signingIn) {
                            finishSignIn()
                        } else {
                            session.loadUri(unwrapped)
                        }
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return if (YoutubeHosts.isAllowedTopLevel(request.uri)) {
                    GeckoResult.fromValue(AllowOrDeny.ALLOW)
                } else {
                    Log.w("YTF", "Blocked navigation: ${request.uri}")
                    if (authInProgress || signingIn) {
                        mainHandler.post { finishSignIn() }
                    } else {
                        blockedHint = "This app stays on YouTube"
                    }
                    GeckoResult.fromValue(AllowOrDeny.DENY)
                }
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny> {
                return if (YoutubeHosts.isBlockedAdHost(request.uri)) {
                    GeckoResult.fromValue(AllowOrDeny.DENY)
                } else {
                    GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (!YoutubeHosts.isAllowedTopLevel(uri)) {
                    blockedHint = "This app stays on YouTube"
                    return null
                }
                closePopup()
                val next = newSession()
                attachDelegates(next, popup = true)
                next.open(runtime)
                popupSession = next
                bindFrontSession()
                signingIn = YoutubeHosts.isGoogleAuth(uri)
                if (signingIn) authInProgress = true
                return GeckoResult.fromValue(next)
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                if (session === miniSession) return
                if (session !== contentSession && session !== popupSession) return
                if (url == "about:blank") return
                // After the first page is on screen, later loads should not flash the app loader.
                if (firstPaint || suppressLoader || miniSession != null) {
                    loading = false
                    showLoader = false
                    return
                }
                loading = true
            }

            override fun onProgressChange(session: GeckoSession, value: Int) {
                if (session === miniSession) return
                if (session !== contentSession && session !== popupSession) return
                if (value >= 100) {
                    loading = false
                    showLoader = false
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (session === miniSession) return
                if (session !== contentSession && session !== popupSession) return
                loading = false
                showLoader = false
                firstPaint = true
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                fullscreen = fullScreen
                onFullscreenChange(fullScreen)
            }

            override fun onCloseRequest(session: GeckoSession) {
                if (!popup) return
                if (authInProgress || signingIn) {
                    finishSignIn()
                } else {
                    closePopup()
                }
            }

            override fun onCrash(session: GeckoSession) {
                session.open(runtime)
                session.loadUri(if (popup) YoutubeHosts.SIGN_IN else YoutubeHosts.HOME)
            }
        }

        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                if (miniSession != null && session !== miniSession) return
                YtfApplication.instance.mediaSession = mediaSession
                YtfApplication.instance.updateMediaPlaying(true)
            }

            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                if (miniSession != null && session !== miniSession) return
                YtfApplication.instance.mediaSession = mediaSession
                YtfApplication.instance.updateMediaPlaying(true)
            }

            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                if (miniSession != null && session !== miniSession) return
                if (YtfApplication.instance.shouldResumeAfterSystemPause()) {
                    YtfApplication.instance.keepPlaybackAlive()
                    return
                }
                YtfApplication.instance.markUserPaused()
            }

            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                if (miniSession != null && session !== miniSession) return
                if (YtfApplication.instance.shouldResumeAfterSystemPause()) {
                    YtfApplication.instance.keepPlaybackAlive()
                    return
                }
                YtfApplication.instance.markUserPaused()
            }

            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                if (miniSession != null && session !== miniSession) return
                if (YtfApplication.instance.shouldResumeAfterSystemPause()) {
                    YtfApplication.instance.keepPlaybackAlive()
                    return
                }
                if (YtfApplication.instance.mediaSession === mediaSession) {
                    YtfApplication.instance.mediaSession = null
                }
                YtfApplication.instance.markUserPaused()
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                val allow = perm.permission == GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS
                val value = if (allow) {
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                } else {
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                }
                return GeckoResult.fromValue(value)
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                callback.reject()
            }
        }
    }

    DisposableEffect(mainSession, runtime) {
        attachDelegates(mainSession, popup = false)
        attachDelegates(spareSession, popup = false)
        if (!mainSession.isOpen) {
            mainSession.open(runtime)
            mainSession.loadUri(startUrl)
        }
        // Spare session is opened only when the mini player needs it.
        if (mainSession.isOpen) {
            firstPaint = true
            loading = false
        }
        onDispose {
            mainView?.releaseSession()
            spareView?.releaseSession()
            popupSession?.close()
            if (YtfApplication.instance.shuttingDown || !YtfApplication.instance.holdPlayback) {
                YtfApplication.instance.setKeepAlive(false)
            } else {
                mainSession.setActive(true)
                spareSession.setActive(true)
                miniSession?.setActive(true)
                YtfApplication.instance.keepPlaybackAlive()
            }
        }
    }

    LaunchedEffect(startUrl) {
        if (firstPaint && startUrl != YoutubeHosts.HOME) open(startUrl)
    }

    LaunchedEffect(miniSession, contentSession, popupSession) {
        restorePinnedSessions()
        val mini = miniSession ?: return@LaunchedEffect
        holdMiniPlayback(mini)
    }

    DisposableEffect(lifecycleOwner, mainView, spareView) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                needsReattach = true
            }
            if (event == Lifecycle.Event.ON_RESUME && needsReattach) {
                needsReattach = false
                reattachViewsAfterResume()
                mainHandler.post { reattachViewsAfterResume() }
                mainHandler.postDelayed({
                    reattachViewsAfterResume()
                    suppressLoader = false
                }, 220)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(blockedHint) {
        if (blockedHint != null) {
            delay(1800)
            blockedHint = null
        }
    }

    LaunchedEffect(loading, firstPaint, suppressLoader, miniSession) {
        val allowLoader = loading && !firstPaint && !suppressLoader && miniSession == null
        if (allowLoader) {
            delay(220)
            showLoader = loading && !firstPaint && !suppressLoader && miniSession == null
        } else {
            showLoader = false
        }
        if (loading && !firstPaint) {
            delay(4500)
            loading = false
            firstPaint = true
            showLoader = false
        }
    }

    LaunchedEffect(query, tab) {
        if (tab != Tab.Search || query.trim().length < 2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(160)
        suggestions = withContext(Dispatchers.IO) { YoutubeSuggest.fetch(query) }
    }

    LaunchedEffect(tab) {
        if (tab == Tab.Search) {
            delay(80)
            runCatching { searchFocus.requestFocus() }
        }
    }

    BackHandler(enabled = fullscreen || canGoBack || tab == Tab.Search || popupSession != null || miniSession != null || overlayOpen) {
        when {
            overlayOpen || YtfApplication.instance.overlayOpen -> {
                YtfApplication.instance.closeOverlay(contentSession)
                overlayOpen = false
            }
            fullscreen -> activeSession().exitFullScreen()
            popupSession != null && !canGoBack -> closePopup()
            tab == Tab.Search && query.isNotEmpty() -> {
                query = ""
                suggestions = emptyList()
                focus.clearFocus()
            }
            miniSession != null -> expandMiniplayer()
            canGoBack -> activeSession().goBack()
            popupSession != null -> closePopup()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (!fullscreen) {
                TopBar(
                    tab = tab,
                    query = query,
                    signingIn = signingIn,
                    signedIn = signedIn,
                    searchFocus = searchFocus,
                    onQueryChange = { query = it },
                    onSearchTab = { tab = Tab.Search },
                    suggestions = suggestions,
                    onSearch = {
                        if (query.isNotBlank()) {
                            suggestions = emptyList()
                            open(YoutubeHosts.searchUrl(query))
                            focus.clearFocus()
                        }
                    },
                    onSuggestion = { suggestion ->
                        query = suggestion
                        suggestions = emptyList()
                        open(YoutubeHosts.searchUrl(suggestion))
                        focus.clearFocus()
                    },
                    onSignIn = { open(YoutubeHosts.SIGN_IN) },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val miniOn = miniSession != null && !fullscreen
                fun viewModifier(session: GeckoSession): Modifier {
                    return when {
                        miniOn && session === miniSession -> Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .size(132.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .zIndex(2f)
                        session === contentSession -> Modifier
                            .fillMaxSize()
                            .zIndex(1f)
                        else -> Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 240.dp)
                            .size(118.dp)
                            .zIndex(0f)
                    }
                }
                val showMainView = contentSession === mainSession || miniSession === mainSession
                val showSpareView = contentSession === spareSession || miniSession === spareSession
                if (showMainView) {
                    AndroidView(
                        modifier = viewModifier(mainSession),
                        factory = { context ->
                            KeepAliveGeckoView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setSession(mainSession)
                                if (!mainSession.isOpen) {
                                    coverUntilFirstPaint(android.graphics.Color.parseColor("#0B0B0C"))
                                }
                                mainView = this
                            }
                        },
                        update = { view ->
                            val wanted = if (popupSession != null && contentSession === mainSession) {
                                popupSession
                            } else {
                                mainSession
                            }
                            if (wanted != null && view.session !== wanted) {
                                view.setSession(wanted)
                            }
                            if (miniSession === mainSession) {
                                keepSessionAlive(mainSession)
                            }
                        },
                    )
                }
                if (showSpareView) {
                    AndroidView(
                        modifier = viewModifier(spareSession),
                        factory = { context ->
                            KeepAliveGeckoView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setSession(spareSession)
                                spareView = this
                            }
                        },
                        update = { view ->
                            val wanted = if (popupSession != null && contentSession === spareSession) {
                                popupSession
                            } else {
                                spareSession
                            }
                            if (wanted != null && view.session !== wanted) {
                                view.setSession(wanted)
                            }
                            if (miniSession === spareSession) {
                                keepSessionAlive(spareSession)
                            }
                        },
                    )
                }
                if (showLoader && !firstPaint && miniSession == null) {
                    CoolLoader(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp)
                            .zIndex(3f),
                        size = 28.dp,
                    )
                }
                if (miniSession != null && !fullscreen) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .size(132.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .zIndex(4f)
                            .clickable(onClick = { expandMiniplayer() }),
                    )
                    Text(
                        text = "×",
                        color = Paper,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 16.dp)
                            .zIndex(5f)
                            .clip(CircleShape)
                            .background(Ink.copy(alpha = 0.78f))
                            .clickable(onClick = { closeMiniplayer() })
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            if (!fullscreen) {
                BottomBar(
                    tab = tab,
                    onTab = { next ->
                        tab = next
                        when (next) {
                            Tab.Home -> navigateApp(YoutubeHosts.HOME)
                            Tab.Shorts -> navigateApp(YoutubeHosts.SHORTS)
                            Tab.You -> navigateApp(YoutubeHosts.YOU)
                            Tab.Search -> Unit
                        }
                    },
                )
            }
        }

        Splash(visible = !firstPaint)

        AnimatedVisibility(
            visible = blockedHint != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 88.dp),
        ) {
            Text(
                text = blockedHint.orEmpty(),
                color = Paper,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Panel)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun TopBar(
    tab: Tab,
    query: String,
    signingIn: Boolean,
    signedIn: Boolean,
    searchFocus: FocusRequester,
    onQueryChange: (String) -> Unit,
    suggestions: List<String>,
    onSearchTab: () -> Unit,
    onSearch: () -> Unit,
    onSuggestion: (String) -> Unit,
    onSignIn: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Ink)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            YtfLogo(modifier = Modifier.weight(1f))
            if (signingIn) {
                Text("Signing in", color = Mute, fontSize = 13.sp)
                Spacer(Modifier.width(12.dp))
            }
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "Search",
                tint = Paper,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onSearchTab)
                    .padding(8.dp)
                    .size(22.dp),
            )
            if (!signedIn && !signingIn) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Sign in",
                    color = Paper,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onSignIn)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (tab == Tab.Search) {
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(Paper),
                textStyle = TextStyle(color = Paper, fontSize = 16.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Panel)
                    .focusRequester(searchFocus)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("Search YouTube", color = Mute, fontSize = 16.sp)
                    }
                    inner()
                },
            )
            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Panel)
                        .verticalScroll(rememberScrollState()),
                ) {
                    suggestions.forEach { suggestion ->
                        Text(
                            text = suggestion,
                            color = Paper,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSuggestion(suggestion) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(tab: Tab, onTab: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Panel)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        BottomItem("Home", Icons.Filled.Home, tab == Tab.Home) { onTab(Tab.Home) }
        BottomItem("Shorts", Icons.Outlined.PlayCircle, tab == Tab.Shorts) { onTab(Tab.Shorts) }
        BottomItem("Search", Icons.Filled.Search, tab == Tab.Search) { onTab(Tab.Search) }
        BottomItem("You", Icons.Filled.Person, tab == Tab.You) { onTab(Tab.You) }
    }
}

@Composable
private fun BottomItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Paper else Mute,
        )
        Text(
            text = label,
            color = if (selected) Paper else Mute,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun Splash(visible: Boolean) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Ink),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                YtfLogo(markWidth = 62.dp, markHeight = 44.dp, wordSize = 34.sp)
                Spacer(Modifier.height(22.dp))
                CoolLoader()
            }
        }
    }
}

private fun tabFor(url: String?): Tab {
    val value = url.orEmpty()
    return when {
        "/shorts" in value -> Tab.Shorts
        "search_query=" in value || "/results" in value -> Tab.Search
        "/feed/library" in value || "/feed/you" in value || YoutubeHosts.isGoogleAuth(url) -> Tab.You
        else -> Tab.Home
    }
}
