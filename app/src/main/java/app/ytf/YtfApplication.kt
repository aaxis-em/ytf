package app.ytf

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

class YtfApplication : Application() {
    @Volatile
    var runtime: GeckoRuntime? = null
        private set

    @Volatile
    var adblockReady: Boolean = false
        private set

    @Volatile
    var adblockError: String? = null
        private set

    @Volatile
    var signedIn: Boolean = false
        private set

    @Volatile
    var overlayOpen: Boolean = false
        private set

    @Volatile
    var mediaPlaying: Boolean = false
        private set

    @Volatile
    var holdPlayback: Boolean = false
        private set

    @Volatile
    var appInForeground: Boolean = true

    @Volatile
    var mediaSession: org.mozilla.geckoview.MediaSession? = null

    @Volatile
    var mainSession: org.mozilla.geckoview.GeckoSession? = null

    @Volatile
    var spareSession: org.mozilla.geckoview.GeckoSession? = null

    private val shellPorts = mutableListOf<WebExtension.Port>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val keepAliveJobs = mutableListOf<Runnable>()

    @Volatile
    var lastNavigateHandled: Boolean? = null

    @Volatile
    var lastOverlayHandled: Boolean? = null

    @Volatile
    var playbackEpoch: Int = 0
        private set

    @Volatile
    var shuttingDown: Boolean = false
        private set

    @Volatile
    var userPaused: Boolean = false
        private set

    @Volatile
    var playbackTransitionUntil: Long = 0
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        signedIn = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_SIGNED_IN, false)
        PlaybackService.cancelNotifications(this)
    }

    fun updateSignedIn(value: Boolean) {
        if (signedIn == value) return
        signedIn = value
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_SIGNED_IN, value).apply()
        Log.i(TAG, if (value) "YouTube account signed in" else "YouTube account signed out")
    }

    @Synchronized
    fun startRuntime(): GeckoRuntime {
        runtime?.let { return it }

        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .extensionsProcessEnabled(true)
            .remoteDebuggingEnabled(false)
            .consoleOutput(false)
            .loginAutofillEnabled(true)
            .globalPrivacyControlEnabled(false)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
            .aboutConfigEnabled(false)
            .build()

        writeRuntimePrefs()
        val created = GeckoRuntime.create(this, settings)
        runtime = created
        disableWebAuthn()
        allowBackgroundMedia()
        installExtensions(created)
        return created
    }

    // Google 2-step verification can hang forever in GeckoView apps that are
    // not on Play Services' WebAuthn allowlist. Turning WebAuthn off lets
    // Google fall back to a code, prompt, or "Try another way".
    private fun writeRuntimePrefs() {
        val profile = geckoProfileDir() ?: return
        val userJs = File(profile, "user.js")
        userJs.writeText(
            """
            user_pref("security.webauth.webauthn", false);
            user_pref("security.webauth.webauthn_enable_softtoken", false);
            user_pref("security.webauthn.webauthn_enable_android_fido2.residentkey", false);
            user_pref("media.suspend-bkgnd-video.enabled", false);
            user_pref("media.block-autoplay-until-in-foreground", false);
            user_pref("media.autoplay.blocking_policy", 0);
            user_pref("network.cookie.cookieBehavior", 0);
            user_pref("network.cookie.cookieBehavior.pbmode", 0);
            """.trimIndent() + "\n",
        )
    }

    private fun allowBackgroundMedia() {
        val branch = GeckoPreferenceController.PREF_BRANCH_USER
        GeckoPreferenceController.setGeckoPref("media.suspend-bkgnd-video.enabled", false, branch).accept(
            { Log.i(TAG, "Background video suspend disabled") },
            { error -> Log.e(TAG, "Could not disable background video suspend", error) },
        )
        GeckoPreferenceController.setGeckoPref("media.block-autoplay-until-in-foreground", false, branch).accept(
            { Log.i(TAG, "Foreground autoplay block disabled") },
            { error -> Log.e(TAG, "Could not disable foreground autoplay block", error) },
        )
        GeckoPreferenceController.setGeckoPref("media.autoplay.blocking_policy", 0, branch).accept(
            { Log.i(TAG, "Autoplay blocking policy set to 0") },
            { error -> Log.e(TAG, "Could not set autoplay blocking policy", error) },
        )
        GeckoPreferenceController.setGeckoPref("network.cookie.cookieBehavior", 0, branch).accept(
            { Log.i(TAG, "Cookie behavior set to accept all") },
            { error -> Log.e(TAG, "Could not set cookie behavior", error) },
        )
        GeckoPreferenceController.setGeckoPref("network.cookie.cookieBehavior.pbmode", 0, branch).accept(
            { Log.i(TAG, "Private cookie behavior set to accept all") },
            { error -> Log.e(TAG, "Could not set private cookie behavior", error) },
        )
    }

    private fun geckoProfileDir(): File? {
        val mozilla = File(filesDir, "mozilla")
        val profilesIni = File(mozilla, "profiles.ini")
        if (!profilesIni.isFile) return null
        val path = profilesIni.readLines()
            .firstOrNull { it.startsWith("Path=") }
            ?.substringAfter("Path=")
            ?.trim()
            .orEmpty()
        if (path.isBlank()) return null
        val profile = File(mozilla, path)
        return profile.takeIf { it.isDirectory }
    }

    private fun disableWebAuthn() {
        val branch = GeckoPreferenceController.PREF_BRANCH_USER
        listOf(
            "security.webauth.webauthn",
            "security.webauth.webauthn_enable_softtoken",
            "security.webauthn.webauthn_enable_android_fido2.residentkey",
        ).forEach { pref ->
            GeckoPreferenceController.setGeckoPref(pref, false, branch).accept(
                { Log.i(TAG, "Set $pref=false") },
                { error -> Log.e(TAG, "Could not set $pref", error) },
            )
        }
    }

    private fun installExtensions(runtime: GeckoRuntime) {
        val controller = runtime.webExtensionController
        installOrUpdate(controller, SHELL_LOCATION, SHELL_ID, SHELL_VERSION) { extension ->
            Log.i(TAG, "YTF shell extension ready: ${extension?.metaData?.version}")
            extension?.setMessageDelegate(shellMessages, "browser")
        }
        installOrUpdate(controller, ADBLOCK_LOCATION, ADBLOCK_ID, expectedVersion = null) { extension ->
            adblockReady = extension != null
            adblockError = null
            Log.i(TAG, "AdBlocker Ultimate ready: ${extension?.metaData?.version}")
        }
    }

    private fun installOrUpdate(
        controller: org.mozilla.geckoview.WebExtensionController,
        location: String,
        id: String,
        expectedVersion: String?,
        onReady: (WebExtension?) -> Unit,
    ) {
        controller.ensureBuiltIn(location, id).accept(
            { extension: WebExtension? ->
                val installed = extension?.metaData?.version
                if (extension != null && expectedVersion != null && installed != expectedVersion) {
                    Log.i(TAG, "Updating $id from $installed to $expectedVersion")
                    controller.update(extension).accept(
                        { updated -> onReady(updated ?: extension) },
                        { error ->
                            Log.e(TAG, "Could not update $id", error)
                            onReady(extension)
                        },
                    )
                } else {
                    onReady(extension)
                }
            },
            { error ->
                if (id == ADBLOCK_ID) {
                    adblockReady = false
                    adblockError = error?.message ?: "AdBlocker Ultimate failed to start"
                }
                Log.e(TAG, "$id failed", error)
            },
        )
    }

    fun navigateInPage(url: String, session: org.mozilla.geckoview.GeckoSession? = null): Boolean {
        if (shellPorts.isEmpty()) return false
        lastNavigateHandled = null
        val payload = org.json.JSONObject()
            .put("action", "navigate")
            .put("url", url)
        return postToShell(payload, session)
    }

    fun setMiniplayer(enabled: Boolean, session: org.mozilla.geckoview.GeckoSession? = null) {
        // Broadcast so the watch page still gets mini mode if the port session does not match.
        postToShell(
            org.json.JSONObject()
                .put("action", "mini")
                .put("enabled", enabled),
        )
        if (enabled) resumePlayback(session)
    }

    fun setKeepAlive(enabled: Boolean, session: org.mozilla.geckoview.GeckoSession? = null) {
        postToShell(
            org.json.JSONObject()
                .put("action", "keepalive")
                .put("enabled", enabled),
            session,
        )
        if (enabled && !shuttingDown && !appInForeground) {
            PlaybackService.start(this)
        }
    }

    fun beginPlaybackTransition(windowMs: Long = 1800L) {
        playbackTransitionUntil = System.currentTimeMillis() + windowMs
    }

    fun inPlaybackTransition(): Boolean {
        return System.currentTimeMillis() < playbackTransitionUntil
    }

    fun keepPlaybackAlive() {
        if (shuttingDown || userPaused) return
        beginPlaybackTransition()
        if (mediaPlaying || holdPlayback) holdPlayback = true
        mainSession?.setActive(true)
        spareSession?.setActive(true)
        mainSession?.setPriorityHint(org.mozilla.geckoview.GeckoSession.PRIORITY_HIGH)
        spareSession?.setPriorityHint(org.mozilla.geckoview.GeckoSession.PRIORITY_HIGH)
        setKeepAlive(true)
        if (!appInForeground) PlaybackService.start(this)
        if (!holdPlayback && !mediaPlaying) return
        resumePlayback()
        val epoch = playbackEpoch
        cancelKeepAliveJobs()
        listOf(0L, 40L, 120L, 280L, 560L, 1000L, 1600L).forEach { wait ->
            val job = Runnable {
                if (shuttingDown || userPaused || epoch != playbackEpoch) return@Runnable
                if (!holdPlayback && !mediaPlaying && !inPlaybackTransition()) return@Runnable
                mainSession?.setActive(true)
                spareSession?.setActive(true)
                resumePlayback()
            }
            keepAliveJobs.add(job)
            if (wait == 0L) mainHandler.post(job) else mainHandler.postDelayed(job, wait)
        }
    }

    fun shutdownPlayback() {
        shuttingDown = true
        playbackEpoch += 1
        cancelKeepAliveJobs()
        holdPlayback = false
        userPaused = true
        setKeepAlive(false)
        pausePlayback()
        mediaSession = null
        mediaPlaying = false
        mainSession?.setActive(false)
        spareSession?.setActive(false)
        PlaybackService.stop(this)
        PlaybackService.cancelNotifications(this)
    }

    fun stopPlaybackAndClear() {
        shutdownPlayback()
    }

    fun allowPlaybackAgain() {
        shuttingDown = false
    }

    fun notifyForeground() {
        beginPlaybackTransition()
        postToShell(org.json.JSONObject().put("action", "foreground"))
        if (!userPaused && (holdPlayback || mediaPlaying)) resumePlayback()
    }

    fun notifyBackground() {
        postToShell(org.json.JSONObject().put("action", "background"))
    }

    private fun cancelKeepAliveJobs() {
        keepAliveJobs.forEach { mainHandler.removeCallbacks(it) }
        keepAliveJobs.clear()
    }

    fun closeOverlay(session: org.mozilla.geckoview.GeckoSession? = null): Boolean {
        if (shellPorts.isEmpty()) return false
        lastOverlayHandled = null
        return postToShell(org.json.JSONObject().put("action", "back"), session)
    }

    fun resumePlayback(session: org.mozilla.geckoview.GeckoSession? = null) {
        if (shuttingDown) return
        userPaused = false
        holdPlayback = true
        mediaSession?.play()
        postToShell(org.json.JSONObject().put("action", "play"), session)
        mediaPlaying = true
    }

    fun pausePlayback(session: org.mozilla.geckoview.GeckoSession? = null) {
        userPaused = true
        holdPlayback = false
        mediaSession?.pause()
        postToShell(org.json.JSONObject().put("action", "pause"), session)
        mediaPlaying = false
    }

    fun updateMediaPlaying(playing: Boolean) {
        mediaPlaying = playing
        if (playing) {
            userPaused = false
            holdPlayback = true
            if (!appInForeground) setKeepAlive(true)
        }
    }

    fun releaseHoldIfIdle() {
        if (!mediaPlaying) holdPlayback = false
    }

    fun markUserPaused() {
        userPaused = true
        holdPlayback = false
        mediaPlaying = false
    }

    fun shouldResumeAfterSystemPause(): Boolean {
        if (shuttingDown || userPaused) return false
        return holdPlayback || mediaPlaying || inPlaybackTransition()
    }

    private fun postToShell(
        payload: org.json.JSONObject,
        session: org.mozilla.geckoview.GeckoSession? = null,
    ): Boolean {
        val ports = synchronized(shellPorts) { shellPorts.toList() }
        if (ports.isEmpty()) return false
        var sent = false
        ports.forEach { port ->
            val owner = port.sender.session
            if (session != null && owner != null && owner !== session) return@forEach
            try {
                port.postMessage(payload)
                sent = true
                if (payload.optString("action") == "mini") {
                    Log.i(TAG, "Posted mini=${payload.optBoolean("enabled")} to shell session")
                }
            } catch (error: Exception) {
                Log.e(TAG, "Could not talk to the YouTube shell", error)
            }
        }
        return sent
    }

    private val shellMessages = object : WebExtension.MessageDelegate {
        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any>? {
            val signedInValue = readSignedIn(message)
            if (signedInValue != null) {
                Handler(Looper.getMainLooper()).post { updateSignedIn(signedInValue) }
                return null
            }
            val overlayValue = readOverlay(message)
            if (overlayValue != null) {
                overlayOpen = overlayValue
            }
            val pausedValue = readUserPaused(message)
            if (pausedValue != null) {
                Handler(Looper.getMainLooper()).post {
                    if (pausedValue) markUserPaused() else {
                        userPaused = false
                        holdPlayback = true
                    }
                }
            }
            return null
        }

        override fun onConnect(port: WebExtension.Port) {
            synchronized(shellPorts) { shellPorts.add(port) }
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    val handled = when (message) {
                        is org.json.JSONObject -> if (message.has("handled")) message.optBoolean("handled") else null
                        is Map<*, *> -> message["handled"] as? Boolean
                        else -> null
                    }
                    val type = when (message) {
                        is org.json.JSONObject -> message.optString("type")
                        is Map<*, *> -> message["type"] as? String
                        else -> null
                    }
                    if (type == "back-result") {
                        lastOverlayHandled = handled
                    } else if (handled == true) {
                        lastNavigateHandled = true
                    } else if (handled == false && lastNavigateHandled != true) {
                        lastNavigateHandled = false
                    }
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    synchronized(shellPorts) { shellPorts.remove(port) }
                }
            })
        }
    }

    private fun readSignedIn(message: Any): Boolean? {
        return when (message) {
            is org.json.JSONObject -> if (message.has("signedIn")) message.optBoolean("signedIn") else null
            is Map<*, *> -> message["signedIn"] as? Boolean
            else -> null
        }
    }

    private fun readOverlay(message: Any): Boolean? {
        return when (message) {
            is org.json.JSONObject -> if (message.has("open")) message.optBoolean("open") else null
            is Map<*, *> -> message["open"] as? Boolean
            else -> null
        }
    }

    private fun readUserPaused(message: Any): Boolean? {
        return when (message) {
            is org.json.JSONObject -> if (message.has("userPaused")) message.optBoolean("userPaused") else null
            is Map<*, *> -> message["userPaused"] as? Boolean
            else -> null
        }
    }

    companion object {
        private const val TAG = "YTF"
        private const val PREFS = "ytf"
        private const val PREF_SIGNED_IN = "signed_in"
        const val ADBLOCK_ID = "adblockultimate@adblockultimate.net"
        const val ADBLOCK_LOCATION = "resource://android/assets/addons/adblocker-ultimate/"
        const val SHELL_ID = "shell@ytf.app"
        const val SHELL_LOCATION = "resource://android/assets/addons/ytf-shell/"
        const val SHELL_VERSION = "1.2.14"

        lateinit var instance: YtfApplication
            private set
    }
}
