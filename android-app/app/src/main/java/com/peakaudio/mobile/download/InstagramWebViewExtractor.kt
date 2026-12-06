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

data class WebExtractedMedia(
  val meta: ResolvedTrackMeta,
  val cookieHeader: String?,
  val referer: String,
)

object InstagramWebViewExtractor {
  private const val CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  private const val POLL_SCRIPT = """
    (function() {
      try {
        if (window.location && window.location.pathname && window.location.pathname.indexOf('/accounts/login') === 0) {
          if (window.PeakIgBridge && window.PeakIgBridge.onLoginWall) {
            window.PeakIgBridge.onLoginWall();
          }
          return 'LOGIN_WALL';
        }
      } catch (e) {}

      if (!window.__peakConsentClicked) {
        var btns = document.querySelectorAll('button, [role="button"]');
        for (var b = 0; b < btns.length; b++) {
          var txt = (btns[b].innerText || btns[b].textContent || '').trim().toLowerCase();
          if (
            txt.indexOf('allow all cookies') !== -1 ||
            txt.indexOf('zezwól na wszystkie') !== -1 ||
            txt.indexOf('accept all') !== -1 ||
            txt.indexOf('zaakceptuj wszystkie') !== -1 ||
            txt.indexOf('decline optional') !== -1 ||
            txt.indexOf('odrzuć opcjonalne') !== -1
          ) {
            window.__peakConsentClicked = true;
            try { btns[b].click(); } catch (e) {}
            break;
          }
        }
      }

      window.__peakSentScripts = window.__peakSentScripts || {};
      var scripts = document.querySelectorAll('script[type="application/json"]');
      for (var i = 0; i < scripts.length; i++) {
        if (window.__peakSentScripts[i]) continue;
        var t = scripts[i].textContent || '';
        if (
          t.indexOf('video_versions') !== -1 ||
          t.indexOf('xig_polaris_media') !== -1 ||
          t.indexOf('xdt_shortcode_media') !== -1 ||
          t.indexOf('video_dash_manifest') !== -1 ||
          t.indexOf('carousel_media') !== -1 ||
          t.indexOf('progressive_download_url') !== -1 ||
          t.indexOf('music_asset_info') !== -1 ||
          t.indexOf('music_metadata') !== -1
        ) {
          window.__peakSentScripts[i] = true;
          if (window.PeakIgBridge && window.PeakIgBridge.onScriptJson) {
            window.PeakIgBridge.onScriptJson(t);
          }
        }
      }

      var videos = document.querySelectorAll('video, video source');
      for (var v = 0; v < videos.length; v++) {
        var src = videos[v].currentSrc || videos[v].src || videos[v].getAttribute('src') || '';
        if (src && src.indexOf('http') === 0 && src.indexOf('blob:') !== 0) {
          if (window.PeakIgBridge && window.PeakIgBridge.onVideoSrc) {
            window.PeakIgBridge.onVideoSrc(src);
          }
        }
      }

      var audios = document.querySelectorAll('audio, audio source');
      for (var a = 0; a < audios.length; a++) {
        var asrc = audios[a].currentSrc || audios[a].src || audios[a].getAttribute('src') || '';
        if (asrc && asrc.indexOf('http') === 0 && asrc.indexOf('blob:') !== 0) {
          if (window.PeakIgBridge && window.PeakIgBridge.onAudioSrc) {
            window.PeakIgBridge.onAudioSrc(asrc);
          }
        }
      }

      var title = document.title || '';
      var ogImg = '';
      var m = document.querySelector('meta[property="og:image"]');
      if (m) ogImg = m.getAttribute('content') || '';
      if (window.PeakIgBridge && window.PeakIgBridge.onMeta) {
        window.PeakIgBridge.onMeta(title, ogImg);
      }
      return 'POLLED';
    })();
  """

  internal fun stripByteRangeParams(url: String): String {
    val hashIdx = url.indexOf('#')
    val baseAndQuery = if (hashIdx >= 0) url.substring(0, hashIdx) else url
    val fragment = if (hashIdx >= 0) url.substring(hashIdx) else ""
    val qIdx = baseAndQuery.indexOf('?')
    if (qIdx < 0) return url
    val base = baseAndQuery.substring(0, qIdx)
    val query = baseAndQuery.substring(qIdx + 1)
    val kept = query.split('&').filter { param ->
      param.isNotEmpty() &&
        !param.startsWith("bytestart=", ignoreCase = true) &&
        !param.startsWith("byteend=", ignoreCase = true)
    }
    return if (kept.isEmpty()) {
      base + fragment
    } else {
      "$base?${kept.joinToString("&")}$fragment"
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  suspend fun extract(
    context: Context,
    reelUrl: String,
    timeoutMs: Long = 11_000L,
  ): Result<WebExtractedMedia> =
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        val startedAtMs = System.currentTimeMillis()
        var webView: WebView? = null
        var capturedProgressiveMp4: String? = null
        var capturedDashAudio: String? = null
        var capturedDashVideo: String? = null
        var capturedTitle = "Instagram Reel"
        var capturedCover: String? = null
        var pollRunnable: Runnable? = null
        var timeoutRunnable: Runnable? = null

        fun currentCookies(): String? = runCatching {
          CookieManager.getInstance().getCookie("https://www.instagram.com")
            ?.takeIf { it.isNotBlank() }
        }.getOrNull()

        fun finishWith(result: Result<WebExtractedMedia>) {
          if (!finished.compareAndSet(false, true)) return
          mainHandler.post {
            pollRunnable?.let { mainHandler.removeCallbacks(it) }
            timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            runCatching {
              webView?.stopLoading()
              webView?.removeJavascriptInterface("PeakIgBridge")
              webView?.destroy()
              webView = null
            }
          }
          if (cont.isActive) cont.resume(result)
        }

        fun buildCapturedFallbackMeta(): ResolvedTrackMeta? {
          val prog = capturedProgressiveMp4
          if (prog != null) {
            return ResolvedTrackMeta(
              id = "ig_reel",
              platform = "instagram",
              title = capturedTitle,
              author = "Instagram",
              musicTitle = "Instagram Audio",
              musicAuthor = "Instagram",
              durationSec = 0L,
              musicUrl = prog,
              videoUrl = prog,
              videoHasAudio = true,
              coverUrl = capturedCover,
            )
          }
          val dAudio = capturedDashAudio
          val dVideo = capturedDashVideo
          if (dAudio != null) {
            return ResolvedTrackMeta(
              id = "ig_reel",
              platform = "instagram",
              title = capturedTitle,
              author = "Instagram",
              musicTitle = "Instagram Audio",
              musicAuthor = "Instagram",
              durationSec = 0L,
              musicUrl = dAudio,
              videoUrl = dVideo,
              videoHasAudio = false,
              coverUrl = capturedCover,
            )
          }
          if (dVideo != null) {
            return ResolvedTrackMeta(
              id = "ig_reel",
              platform = "instagram",
              title = capturedTitle,
              author = "Instagram",
              musicTitle = "Instagram Audio",
              musicAuthor = "Instagram",
              durationSec = 0L,
              musicUrl = dVideo,
              videoUrl = dVideo,
              videoHasAudio = true,
              coverUrl = capturedCover,
            )
          }
          return null
        }

        val bridge = object {
          @JavascriptInterface
          fun onScriptJson(rawJson: String) {
            if (finished.get()) return
            val parsed = RustCoreBridge.parseInstagramJsonResult(rawJson)
            if (parsed.isSuccess) {
              val meta = parsed.getOrThrow()
              finishWith(
                Result.success(
                  WebExtractedMedia(
                    meta = meta,
                    cookieHeader = currentCookies(),
                    referer = reelUrl,
                  )
                )
              )
            }
          }

          @JavascriptInterface
          fun onVideoSrc(src: String?) {
            val u = src?.trim() ?: return
            if (u.startsWith("http") && !u.startsWith("blob:")) {
              val clean = stripByteRangeParams(u)
              if (capturedProgressiveMp4 == null) {
                capturedProgressiveMp4 = clean
              }
            }
          }

          @JavascriptInterface
          fun onAudioSrc(src: String?) {
            val u = src?.trim() ?: return
            if (u.startsWith("http") && !u.startsWith("blob:")) {
              val clean = stripByteRangeParams(u)
              if (capturedDashAudio == null) {
                capturedDashAudio = clean
              }
            }
          }

          @JavascriptInterface
          fun onMeta(title: String?, ogImg: String?) {
            if (!title.isNullOrBlank() && title != "Instagram") {
              capturedTitle = title.trim()
            }
            if (!ogImg.isNullOrBlank()) {
              capturedCover = ogImg.trim()
            }
          }

          @JavascriptInterface
          fun onLoginWall() {
            if (finished.get()) return
            val fallback = buildCapturedFallbackMeta()
            if (fallback != null) {
              finishWith(
                Result.success(
                  WebExtractedMedia(
                    meta = fallback,
                    cookieHeader = currentCookies(),
                    referer = reelUrl,
                  )
                )
              )
            } else {
              finishWith(Result.failure(IllegalStateException("Wymagane logowanie na tej stronie Instagrama")))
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

          wv.addJavascriptInterface(bridge, "PeakIgBridge")
          wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
              view: WebView?,
              request: WebResourceRequest?,
            ): WebResourceResponse? {
              val u = request?.url?.toString() ?: return null
              val lower = u.lowercase()
              val isIgCdn = lower.contains("fbcdn.net") || lower.contains("cdninstagram.com")
              val isMedia = lower.contains(".mp4") ||
                lower.contains(".m4a") ||
                lower.contains(".mp3") ||
                lower.contains(".aac") ||
                lower.contains("mime_type=video") ||
                lower.contains("mime_type=audio")
              if (isIgCdn && isMedia) {
                val clean = stripByteRangeParams(u)
                val looksAudioOnly = lower.contains("dash_heaac") ||
                  lower.contains("audio_channel") ||
                  lower.contains("mime_type=audio") ||
                  lower.contains(".m4a") ||
                  lower.contains(".mp3") ||
                  lower.contains(".aac") ||
                  lower.contains("mp4a")
                val hasByteRange = lower.contains("bytestart=")
                if (!hasByteRange && !looksAudioOnly) {
                  capturedProgressiveMp4 = clean
                } else if (looksAudioOnly) {
                  if (capturedDashAudio == null) capturedDashAudio = clean
                } else {
                  if (capturedDashVideo == null) capturedDashVideo = clean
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
              if (elapsed >= 3_800L && capturedProgressiveMp4 != null) {
                buildCapturedFallbackMeta()?.let { meta ->
                  finishWith(
                    Result.success(
                      WebExtractedMedia(
                        meta = meta,
                        cookieHeader = currentCookies(),
                        referer = reelUrl,
                      )
                    )
                  )
                  return
                }
              }
              if ((elapsed >= 4_500L && capturedDashAudio != null && capturedDashVideo != null) ||
                (elapsed >= 5_000L && capturedDashAudio != null)
              ) {
                buildCapturedFallbackMeta()?.let { meta ->
                  finishWith(
                    Result.success(
                      WebExtractedMedia(
                        meta = meta,
                        cookieHeader = currentCookies(),
                        referer = reelUrl,
                      )
                    )
                  )
                  return
                }
              }
              webView?.evaluateJavascript(POLL_SCRIPT, null)
              mainHandler.postDelayed(this, 360L)
            }
          }

          timeoutRunnable = Runnable {
            val fallback = buildCapturedFallbackMeta()
            if (fallback != null) {
              finishWith(
                Result.success(
                  WebExtractedMedia(
                    meta = fallback,
                    cookieHeader = currentCookies(),
                    referer = reelUrl,
                  )
                )
              )
            } else {
              finishWith(Result.failure(IllegalStateException("Przekroczono czas ładowania strony Instagram")))
            }
          }

          wv.loadUrl(reelUrl)
          mainHandler.postDelayed(pollRunnable!!, 420L)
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
