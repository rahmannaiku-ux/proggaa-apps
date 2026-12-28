package com.prooggaa.nativeapp

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * The lesson video. YouTube only allows playback through its own embedded player, so this one box
 * is a web view holding that player and nothing else; everything around it is native.
 *
 * Progress is counted like the website's player: only seconds actually played, never jumps.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VideoView(api: Api, youtubeId: String, lessonId: String, resume: Int) {
    if (!youtubeId.matches(Regex("[A-Za-z0-9_-]{6,20}"))) return
    val owner = LocalLifecycleOwner.current
    var view by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) view?.onPause()
            if (event == Lifecycle.Event.ON_RESUME) view?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        factory = { context ->
            // Outlives the screen, so the last report still goes out when the student leaves.
            val scope = MainScope()
            WebView(context).apply {
                setBackgroundColor(Color.BLACK)
                settings.javaScriptEnabled = true
                settings.mediaPlaybackRequiresUserGesture = true
                webChromeClient = WebChromeClient()
                if (lessonId.isNotEmpty()) {
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun progress(played: Int, position: Int, duration: Int) {
                                val args = JSONArray().put(lessonId).put(played).put(position).put(false).put(duration)
                                scope.launch { runCatching { api.action("updateLessonProgress", args) } }
                            }
                        },
                        "Proggaa",
                    )
                }
                loadDataWithBaseURL("https://prooggaa.com", page(youtubeId, resume), "text/html", "utf-8", null)
                view = this
            }
        },
        onRelease = {
            it.evaluateJavascript("window.report && report()") { _ -> it.destroy() }
            view = null
        },
    )
}

private fun page(id: String, resume: Int) = """
<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000}</style><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var player, last = null, played = 0;
function report() {
  if (!window.Proggaa || !player || !player.getCurrentTime) return;
  var whole = Math.floor(played); played -= whole;
  Proggaa.progress(whole, Math.floor(player.getCurrentTime()), Math.floor(player.getDuration()));
}
function onYouTubeIframeAPIReady() {
  player = new YT.Player('p', { videoId: '$id', width: '100%', height: '100%',
    playerVars: { start: $resume, playsinline: 1, rel: 0 },
    events: { onStateChange: function (e) { if (e.data !== 1) { last = null; if (e.data === 2 || e.data === 0) report(); } } } });
  setInterval(function () {
    if (!player.getPlayerState || player.getPlayerState() !== 1) { last = null; return; }
    var now = player.getCurrentTime(), rate = player.getPlaybackRate();
    if (last !== null && now > last && now - last < 1.5 * rate) played += now - last;
    last = now;
  }, 500);
  setInterval(function () { if (played >= 1) report(); }, 15000);
}
</script>
""".trimIndent()
