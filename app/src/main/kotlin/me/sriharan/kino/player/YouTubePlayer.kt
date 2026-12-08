package me.sriharan.kino.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import me.sriharan.kino.core.Diag
import me.sriharan.kino.core.media.YouTube
import me.sriharan.kino.core.media.YouTubeClock
import me.sriharan.kino.core.sync.Playback
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.min

/**
 * YouTube items (wiki Reference-Playlist-and-Media §14): the official IFrame player in a WebView, on Kino's player page
 * `https://kino.sriharan.me/yt` (embeds need a real https origin), driven by the sync engine like libmpv.
 *
 * The page talks to its host through `window.chrome.webview` (Windows' WebView2). Here a document-start script gives it
 * that object on top of a WebMessageListener (`kinoBridge`), both for Kino's origin only, so the page is the same for
 * both apps. Messages and commands are those of §14.4. The WebView never takes touches or focus unless YouTube's own
 * controls are on, so taps stay Kino's.
 *
 * Everything that touches the WebView runs on the main thread; the engine's calls ([Playback]) only post to it and read
 * [clock], which is thread-safe.
 */
class YouTubePlayer(private val context: Context) : Playback {
    private val main = Handler(Looper.getMainLooper())
    val clock = YouTubeClock { SystemClock.elapsedRealtimeNanos() / 1e6 }

    /** Null until the first YouTube item, and after the renderer went away. */
    private var view: WebView?
        get() = _view.value
        set(v) { _view.value = v }
    private val _view = MutableStateFlow<WebView?>(null)

    /** The WebView to show in the video area while a YouTube item is current. */
    val viewFlow: StateFlow<WebView?> = _view.asStateFlow()
    private var reply: JavaScriptReplyProxy? = null
    private var pageReady = false
    private var pendingLoad: Pair<String, Double>? = null
    private var current: String? = null
    private var controls = false

    // After a load, `time` reports may still describe the old video until the player reports a state for the new one.
    private var awaitingState = false
    private var volume = 100.0
    private var muted = false

    private val _position = MutableStateFlow<Double?>(null)
    private val _duration = MutableStateFlow<Double?>(null)
    private val _paused = MutableStateFlow(true)
    private val _error = MutableStateFlow<String?>(null)
    private val _ready = MutableStateFlow<String?>(null)
    private val _ended = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val positionFlow: StateFlow<Double?> = _position.asStateFlow()
    val durationFlow: StateFlow<Double?> = _duration.asStateFlow()
    val pausedFlow: StateFlow<Boolean> = _paused.asStateFlow()

    /** Why the current video can't play here (§14.3's texts), or null. */
    val errorFlow: StateFlow<String?> = _error.asStateFlow()

    /** The video id the player has cued, played or paused (so the item counts as loaded), or null. */
    val readyFlow: StateFlow<String?> = _ready.asStateFlow()

    /** The video id that reached its end (`ENDED`), once per load. */
    val endedFlow: SharedFlow<String> = _ended.asSharedFlow()

    private var endedReported: String? = null

    val controlsOn: Boolean get() = controls

    // ---- Playback (the sync engine, any thread) -----------------------------------------------

    override val position: Double? get() = clock.position
    override val mediaDuration: Double? get() = clock.mediaDuration
    override val isPaused: Boolean get() = clock.isPaused
    override val isBuffering: Boolean get() = clock.isBuffering

    override fun setPaused(paused: Boolean) {
        clock.wantPlay = !paused
        onMain { command(if (paused) "pause" else "play") }
    }

    override fun seek(seconds: Double) {
        clock.seeked(seconds)
        onMain { command("seek", "t" to seconds) }
    }

    /** No rate correction for YouTube (§14.3): the IFrame API only has coarse speeds. */
    override fun setSpeed(speed: Double) = Unit

    // ---- The app (main thread) ------------------------------------------------------------------

    /** Cues [videoId] at [at] (paused): the engine seeks and starts it. Creates the WebView the first time. */
    fun load(videoId: String, at: Double = 0.0) {
        _error.value = null
        _ready.value = null
        endedReported = null
        current = videoId
        clock.load(videoId)
        publish()
        if (view == null && !create()) return
        if (pageReady) send("load", videoId, at) else pendingLoad = videoId to at
    }

    /** The item's link has no valid video id: nothing to load; say so (§14.3). The screen reports it as ended. */
    fun cantPlay(text: String) {
        stop()
        _error.value = text
    }

    /** Leaves YouTube: stops the video (the WebView stays for the next YouTube item). */
    fun stop() {
        current = null
        pendingLoad = null
        _ready.value = null
        _error.value = null
        clock.reset()
        publish()
        command("stop")
    }

    /** Kino's volume, capped at 100 (no boost), and Kino's mute (§14.3). */
    fun setSound(volumePercent: Double, mute: Boolean) {
        volume = volumePercent
        muted = mute
        command("volume", "v" to min(100.0, volumePercent).coerceAtLeast(0.0))
        command("mute", "on" to mute)
    }

    /** YouTube's own controls on this device (its gear sets quality and captions); the player is rebuilt at the same
     *  video and time. With them on, the WebView takes touches. */
    fun setControls(on: Boolean) {
        controls = on
        view?.let { applyTouch(it) }
        val id = current ?: return
        command("controls", "on" to on, "id" to id, "at" to (clock.position ?: 0.0), "playing" to clock.wantPlay)
        pageReady = false // the page posts `ready` again once rebuilt
        awaitingState = true // then cues or loads the video itself: no seek or play until it says so
    }

    fun destroy() {
        view?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        view = null
        reply = null
        pageReady = false
    }

    // ---- The WebView ---------------------------------------------------------------------------

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            fail(NEEDS_NEWER_WEBVIEW)
            return false
        }
        val web = try {
            WebView(context)
        } catch (e: Exception) {
            // No WebView on this device, or it failed to start.
            fail("YouTube couldn't start on this phone (${e.message ?: e.javaClass.simpleName}). Your own files still play.")
            return false
        }
        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false // the engine starts the video (as Windows' autoplay policy)
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            // YouTube refuses embeds it sees as an app's WebView ("The owner ... doesn't allow it to be played in other
            // apps", error 150, for videos that play in any browser; CI's device test and the owner's phone, 2026-12-08).
            // A WebView says so twice: "; wv" in its user agent, and an X-Requested-With header with the app's package.
            // Windows' WebView2 sends neither, and plays them. So: a browser's user agent, and no such header.
            userAgentString = browserUserAgent(userAgentString)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
        }
        web.webViewClient = object : WebViewClient() {
            // Only Kino's page may be shown at the top; YouTube's frame inside it is a subframe (§14.4).
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && !request.url.toString().startsWith("${YouTube.PLAYER_ORIGIN}/")

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fail(PAGE_FAILED)
            }

            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Don't take Kino down with it: drop this WebView; the next YouTube item makes a new one.
                Diag.add("youtube", "renderer gone (crash=${detail.didCrash()})")
                if (view === v) {
                    view = null
                    reply = null
                    pageReady = false
                    (v.parent as? ViewGroup)?.removeView(v)
                    v.destroy()
                    if (current != null) fail("YouTube stopped working here. Open the item again. Your own files still play.")
                }
                return true
            }
        }
        val origins = setOf(YouTube.PLAYER_ORIGIN)
        WebViewCompat.addWebMessageListener(web, BRIDGE, origins) { _, message, sourceOrigin, isMainFrame, replyProxy ->
            if (isMainFrame && sourceOrigin.toString().trimEnd('/') == YouTube.PLAYER_ORIGIN) onMessage(message, replyProxy)
        }
        WebViewCompat.addDocumentStartJavaScript(web, SHIM, origins)
        controls = false // a new page starts without YouTube's controls
        applyTouch(web)
        view = web
        web.loadUrl(YouTube.PLAYER_PAGE)
        return true
    }

    private fun applyTouch(web: WebView) {
        web.isFocusable = controls
        web.isFocusableInTouchMode = controls
        web.importantForAccessibility =
            if (controls) android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private fun onMessage(message: WebMessageCompat, proxy: JavaScriptReplyProxy) {
        reply = proxy
        val m = try {
            JSONObject(message.data ?: return)
        } catch (_: JSONException) {
            return
        }
        when (m.optString("type")) {
            "ready" -> {
                pageReady = true
                setSound(volume, muted)
                val next = pendingLoad ?: current?.let { if (clock.loadedId == null) it to 0.0 else null }
                pendingLoad = null
                if (next != null) send("load", next.first, next.second)
            }
            "time" -> if (!awaitingState) {
                clock.report(m.optDouble("t", Double.NaN), m.optDouble("d", 0.0), m.optInt("s", YouTubeClock.UNSTARTED))
                onState(m.optInt("s", YouTubeClock.UNSTARTED))
            }
            "state" -> {
                awaitingState = false
                val s = m.optInt("state", YouTubeClock.UNSTARTED)
                clock.onState(s)
                onState(s)
            }
            "error" -> {
                val code = m.optInt("code", -1)
                Diag.add("youtube", "player error $code")
                fail(YouTube.errorText(code))
            }
        }
    }

    private fun onState(s: Int) {
        _ready.value = clock.loadedId
        val id = current
        if (s == YouTubeClock.ENDED && id != null && endedReported != id) {
            endedReported = id
            _ended.tryEmit(id)
        }
        publish()
    }

    /** The item can't play here: say why; the screen reports it as ended so nobody is held up (§10.2). */
    private fun fail(text: String) {
        _error.value = text
        val id = current
        if (id != null && endedReported != id) {
            endedReported = id
            _ended.tryEmit(id)
        }
    }

    private fun publish() {
        _position.value = clock.position
        _duration.value = clock.mediaDuration
        _paused.value = clock.isPaused
    }

    private fun send(cmd: String, id: String, at: Double) {
        awaitingState = true
        command(cmd, "id" to id, "at" to at)
    }

    private fun command(cmd: String, vararg fields: Pair<String, Any>) {
        val r = reply ?: return
        if (!pageReady && cmd != "controls") return // the page ignores commands until its player is ready
        // Until the player reports a state for the video just loaded (or rebuilt with YouTube's controls), a seek or
        // play reaches a player with no video: YouTube answers error 2 (the web's bug, fixed there in e60c4de). The
        // engine asks again on its next step.
        if (awaitingState && (cmd == "seek" || cmd == "play" || cmd == "pause")) return
        val o = JSONObject().put("cmd", cmd)
        for ((k, v) in fields) o.put(k, v)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) r.postMessage(o.toString())
    }

    private inline fun onMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    companion object {
        private const val BRIDGE = "kinoBridge"

        /** The WebView's user agent without what marks it as an app's WebView: "; wv" and "Version/4.0 ". */
        fun browserUserAgent(ua: String): String = ua.replace("; wv)", ")").replace("Version/4.0 ", "")

        const val NEEDS_NEWER_WEBVIEW =
            "YouTube items need a newer Android System WebView. Update it and open the item again. Your own files still play."
        const val PAGE_FAILED = "The YouTube player couldn't be loaded (blocked on this network?)."

        /** `window.chrome.webview` for Kino's player page (the WebView2 API it was written for), over [BRIDGE]. */
        private val SHIM = """
            (function () {
              var b = window.$BRIDGE;
              if (!b || (window.chrome && window.chrome.webview)) return;
              var listeners = [];
              b.onmessage = function (e) {
                var d;
                try { d = JSON.parse(e.data); } catch (_) { return; }
                listeners.forEach(function (f) { f({ data: d }); });
              };
              window.chrome = window.chrome || {};
              window.chrome.webview = {
                postMessage: function (m) { b.postMessage(JSON.stringify(m)); },
                addEventListener: function (t, f) { if (t === "message") listeners.push(f); }
              };
              b.postMessage(JSON.stringify({ type: "hello" }));
            })();
        """.trimIndent()
    }
}
