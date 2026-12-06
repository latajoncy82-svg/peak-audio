package com.peakaudio.mobile.download

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.peakaudio.mobile.model.ResolvedTrackMeta
import com.peakaudio.mobile.nativecore.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

object TikTokWebViewExtractor {
  private const val CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  private const val POLL_SCRIPT = """
    (function() {
      var u = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
      if (u && u.textContent && u.textContent.length > 50 && !window.__peakTtSentU) {
        window.__peakTtSentU = true;
        if (window.PeakTtBridge && window.PeakTtBridge.onScriptPayload) {
          window.PeakTtBridge.onScriptPayload('__UNIVERSAL_DATA_FOR_REHYDRATION__', u.textContent);
        }
      }
      var s = document.getElementById('SIGI_STATE');
      if (s && s.textContent && s.textContent.length > 50 && !window.__peakTtSentS) {
        window.__peakTtSentS = true;
        if (window.PeakTtBridge && window.PeakTtBridge.onScriptPayload) {
          window.PeakTtBridge.onScriptPayload('SIGI_STATE', s.textContent);
        }
      }
      var videos = document.querySelectorAll('video, video source');
      for (var i = 0; i < videos.length; i++) {
        var src = videos[i].currentSrc || videos[i].src || videos[i].getAttribute('src') || '';
        if (src && src.indexOf('http') === 0 && src.indexOf('blob:') !== 0) {
          if (window.PeakTtBridge && window.PeakTtBridge.onMediaUrl) {
            window.PeakTtBridge.onMediaUrl(src, 'video');
          }
        }
      }
      var audios = document.querySelectorAll('audio, audio source');
      for (var j = 0; j < audios.length; j++) {
        var asrc = audios[j].currentSrc || audios[j].src || audios[j].getAttribute('src') || '';
        if (asrc && asrc.indexOf('http') === 0 && asrc.indexOf('blob:') !== 0) {
          if (window.PeakTtBridge && window.PeakTtBridge.onMediaUrl) {
            window.PeakTtBridge.onMediaUrl(asrc, 'audio');
          }
        }
      }
      var title = document.title || '';
      var ogImg = '';
      var m = document.querySelector('meta[property="og:image"]');
      if (m) ogImg = m.getAttribute('content') || '';
      if (window.PeakTtBridge && window.PeakTtBridge.onMeta) {
        window.PeakTtBridge.onMeta(title, ogImg);
      }
      return 'OK';
    })();
  """

  @SuppressLint("SetJavaScriptEnabled")
  suspend fun extract(
    context: Context,
    tiktokUrl: String,
    timeoutMs: Long = 12_000L,
  ): Result<WebExtractedMedia> =
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        val startedAtMs = System.currentTimeMillis()
        var webView: WebView? = null
        var capturedVideoUrl: String? = null
        var capturedAudioUrl: String? = null
        var capturedTitle = "TikTok Audio"
        var capturedCover: String? = null
        var pollRunnable: Runnable? = null
        var timeoutRunnable: Runnable? = null

        fun currentCookies(): String? = runCatching {
          CookieManager.getInstance().getCookie("https://www.tiktok.com")
            ?.takeIf { it.isNotBlank() }
        }.getOrNull()

        fun finishWith(result: Result<WebExtractedMedia>) {
          if (!finished.compareAndSet(false, true)) return
          mainHandler.post {
            pollRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            runCatching {
              webView?.stopLoading()
              webView?.removeJavascriptInterface("PeakTtBridge")
              webView?.destroy()
              webView = null
            }
          }
          if (cont.isActive) cont.resume(result)
        }

        val bridge = object {
          @JavascriptInterface
          fun onScriptPayload(scriptId: String, jsonBody: String) {
            if (finished.get()) return
            val wrappedHtml = """<html><body><script id="$scriptId" type="application/json">$jsonBody</script></body></html>"""
            val parsed = RustCoreBridge.parseTikTokHtmlResult(wrappedHtml)
            if (parsed.isSuccess) {
              finishWith(
                Result.success(
                  WebExtractedMedia(
                    meta = parsed.getOrThrow(),
                    cookieHeader = currentCookies(),
                    referer = "https://www.tiktok.com/",
                  )
                )
              )
            }
          }

          @JavascriptInterface
          fun onMediaUrl(url: String?, kind: String?) {
            val clean = url?.trim()?.takeIf { it.startsWith("http") && !it.startsWith("blob:") } ?: return
            if (kind == "audio") {
              if (capturedAudioUrl == null) capturedAudioUrl = clean
            } else {
              if (capturedVideoUrl == null) capturedVideoUrl = clean
            }
          }

          @JavascriptInterface
          fun onMeta(title: String?, ogImg: String?) {
            if (!title.isNullOrBlank() && title != "TikTok") {
              capturedTitle = title.trim().removeSuffix(" | TikTok").trim().ifBlank { "TikTok Audio" }
            }
            if (!ogImg.isNullOrBlank()) {
              capturedCover = ogImg.trim()
            }
          }
        }

        try {
          val wv = WebView(context.applicationContext)
          webView = wv
          CookieManager.getInstance().setAcceptCookie(true)
          CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

          wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = false
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = CHROME_UA
          }

          wv.addJavascriptInterface(bridge, "PeakTtBridge")
          wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView?,
              request: WebResourceRequest?,
            ): WebResourceResponse? {
              val u = request?.url?.toString() ?: return null
              val lower = u.lowercase()
              if (lower.contains("tiktokcdn") || lower.contains("musical.ly") || lower.contains("tiktokv.com")) {
                if (lower.contains(".mp3") || lower.contains(".m4a") || lower.contains("mime_type=audio") || lower.contains("ies-music")) {
                  if (capturedAudioUrl == null) capturedAudioUrl = u
                } else if (lower.contains(".mp4") || lower.contains("mime_type=video_mp4")) {
                  if (capturedVideoUrl == null) capturedVideoUrl = u
                }
              }
              return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
              if (!finished.get()) {
                view?.evaluateJavascript(POLL_SCRIPT, null)
              }
            }
          }

          pollRunnable = object : Runnable {
            override fun run() {
              if (finished.get()) return
              val elapsed = System.currentTimeMillis() - startedAtMs
              if (elapsed >= 4_500L && (capturedVideoUrl != null || capturedAudioUrl != null)) {
                val meta = ResolvedTrackMeta(
                  id = "tt_web",
                  platform = "tiktok",
                  title = capturedTitle,
                  author = "TikTok Creator",
                  musicTitle = capturedTitle,
                  musicAuthor = "TikTok Creator",
                  durationSec = 0L,
                  musicUrl = capturedAudioUrl,
                  videoUrl = capturedVideoUrl,
                  videoHasAudio = capturedVideoUrl != null,
                  coverUrl = capturedCover,
                )
                finishWith(
                  Result.success(
                    WebExtractedMedia(
                      meta = meta,
                      cookieHeader = currentCookies(),
                      referer = "https://www.tiktok.com/",
                    )
                  )
                )
                return
              }
              webView?.evaluateJavascript(POLL_SCRIPT, null)
              mainHandler.postDelayed(this, 400L)
            }
          }

          timeoutRunnable = Runnable {
            if (capturedVideoUrl != null || capturedAudioUrl != null) {
              val meta = ResolvedTrackMeta(
                id = "tt_web",
                platform = "tiktok",
                title = capturedTitle,
                author = "TikTok Creator",
                musicTitle = capturedTitle,
                musicAuthor = "TikTok Creator",
                durationSec = 0L,
                musicUrl = capturedAudioUrl,
                videoUrl = capturedVideoUrl,
                videoHasAudio = capturedVideoUrl != null,
                coverUrl = capturedCover,
              )
              finishWith(
                Result.success(
                  WebExtractedMedia(
                    meta = meta,
                    cookieHeader = currentCookies(),
                    referer = "https://www.tiktok.com/",
                  )
                )
              )
            } else {
              finishWith(Result.failure(IllegalStateException("Przekroczono czas ładowania strony TikTok")))
            }
          }

          wv.loadUrl(tiktokUrl)
          mainHandler.postDelayed(pollRunnable!!, 500L)
          mainHandler.postDelayed(timeoutRunnable!!, timeoutMs)

          cont.invokeOnCancellation {
            finishWith(Result.failure(IllegalStateException("Anulowano")))
          }
        } catch (t: Throwable) {
          finishWith(Result.failure(t))
        }
      }
    }
}
