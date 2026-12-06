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

object InstagramWebViewExtractor {
  private const val CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  private const val POLL_SCRIPT = """
    (function() {
      var scripts = document.querySelectorAll('script[type="application/json"]');
      for (var i = 0; i < scripts.length; i++) {
        var t = scripts[i].textContent || '';
        if (t.indexOf('video_versions') !== -1 || t.indexOf('xig_polaris_media') !== -1 || t.indexOf('xdt_shortcode_media') !== -1) {
          if (window.PeakIgBridge && window.PeakIgBridge.onScriptJson) {
            window.PeakIgBridge.onScriptJson(t);
            return 'SENT';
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
      return 'PENDING';
    })();
  """

  @SuppressLint("SetJavaScriptEnabled")
  suspend fun extract(context: Context, reelUrl: String): Result<ResolvedTrackMeta> =
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        var webView: WebView? = null
        var capturedMp4Url: String? = null
        var capturedTitle: String = "Instagram Reel"
        var capturedCover: String? = null
        var pollRunnable: Runnable? = null
        var timeoutRunnable: Runnable? = null

        fun finishWith(result: Result<ResolvedTrackMeta>) {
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

        val bridge = object {
          @JavascriptInterface
          fun onScriptJson(rawJson: String) {
            if (finished.get()) return
            val parsed = RustCoreBridge.parseInstagramJsonResult(rawJson)
            if (parsed.isSuccess) {
              finishWith(parsed)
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
              if ((u.contains("fbcdn.net") || u.contains("cdninstagram.com")) &&
                u.contains(".mp4")
              ) {
                val isProgressive = !u.contains("bytestart=")
                if (capturedMp4Url == null || isProgressive) {
                  capturedMp4Url = u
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
              webView?.evaluateJavascript(POLL_SCRIPT, null)
              mainHandler.postDelayed(this, 380L)
            }
          }

          timeoutRunnable = Runnable {
            val mp4 = capturedMp4Url
            if (mp4 != null) {
              finishWith(
                Result.success(
                  ResolvedTrackMeta(
                    id = "ig_reel",
                    platform = "instagram",
                    title = capturedTitle,
                    author = "Instagram",
                    musicTitle = "Instagram Audio",
                    musicAuthor = "Instagram",
                    durationSec = 0L,
                    musicUrl = mp4,
                    videoUrl = mp4,
                    videoHasAudio = true,
                    coverUrl = capturedCover,
                  )
                )
              )
            } else {
              finishWith(Result.failure(IllegalStateException("Przekroczono czas ładowania strony Instagram")))
            }
          }

          wv.loadUrl(reelUrl)
          mainHandler.postDelayed(pollRunnable!!, 500L)
          mainHandler.postDelayed(timeoutRunnable!!, 14_000L)

          cont.invokeOnCancellation {
            finishWith(Result.failure(IllegalStateException("Anulowano")))
          }
        } catch (t: Throwable) {
          finishWith(Result.failure(t))
        }
      }
    }
}
