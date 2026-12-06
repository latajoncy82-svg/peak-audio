package com.peakaudio.mobile.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.MediaSourceInfo
import com.peakaudio.mobile.model.ResolvedTrackMeta
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.nativecore.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

object TikTokAudioDownloader {
  private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  private data class ResolvedMediaBundle(
    val meta: ResolvedTrackMeta,
    val headers: Map<String, String>,
  )

  private data class YouTubeClientProfile(
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val androidSdkVersion: Int? = null,
  )

  private val YOUTUBE_CLIENTS = listOf(
    YouTubeClientProfile(
      clientName = "ANDROID",
      clientVersion = "20.10.38",
      userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
      androidSdkVersion = 34,
    ),
    YouTubeClientProfile(
      clientName = "IOS",
      clientVersion = "20.10.4",
      userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
      deviceModel = "iPhone16,2",
    ),
    YouTubeClientProfile(
      clientName = "ANDROID_VR",
      clientVersion = "1.61.48",
      userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
      deviceMake = "Oculus",
      deviceModel = "Quest 3",
      androidSdkVersion = 32,
    ),
  )

  data class DownloadProgress(
    val fraction: Float,
    val stageLabel: String,
  )

  suspend fun downloadMedia(
    context: Context,
    dbPath: String,
    rawInput: String,
    mode: DownloadMode,
    saveEditVideo: Boolean,
    customTitle: String?,
    targetPlaylistId: String?,
    onProgress: (DownloadProgress) -> Unit,
  ): Result<Track> = withContext(Dispatchers.IO) {
    runCatching {
      onProgress(DownloadProgress(0.05f, "Analizuję link w rdzeniu Rust…"))
      val source = RustCoreBridge.extractMediaSourceResult(rawInput).getOrElse {
        throw IllegalArgumentException(
          "Wklej prawidłowy link z TikToka, Instagrama (Reels) lub YouTube Shorts."
        )
      }

      val platformLabel = when (source.platform) {
        "instagram" -> "Instagram"
        "youtube" -> "YouTube Shorts"
        else -> "TikTok"
      }

      onProgress(DownloadProgress(0.14f, "Łączę ze źródłem ($platformLabel)…"))
      val bundle = resolveMetadata(context, source) { stage ->
        onProgress(DownloadProgress(0.18f, stage))
      }.getOrElse { err ->
        val detail = err.message?.takeIf { it.isNotBlank() }
          ?: "Źródło nie udostępniło publicznego pliku."
        throw IllegalStateException("Nie udało się pobrać z $platformLabel: $detail")
      }
      val meta = bundle.meta
      val streamHeaders = bundle.headers

      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
      val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
      val trackId = "tr_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"

      val audioOnlyFormats = setOf("mp3", "aac", "ogg", "wav", "flac")
      var savedVideoFile: File? = null
      var finalAudioFile: File? = null
      var finalFormat = "mp3"

      // 1) If we want low-quality edit video OR VIDEO_AUDIO mode and videoUrl is a combined MP4,
      //    download the lightweight video once so we can both keep the edit video and demux audio cleanly.
      val canReuseCombinedVideo =
        meta.videoUrl != null &&
          meta.videoHasAudio &&
          (saveEditVideo || mode == DownloadMode.VIDEO_AUDIO || meta.musicUrl == null)

      if (canReuseCombinedVideo && meta.videoUrl != null) {
        val rawVideoFile = File(videosDir, "${trackId}.mp4")
        val dlVideoRes = runCatching {
          downloadFileWithProgress(meta.videoUrl, rawVideoFile, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.22f + pct * 0.42f,
                "Pobieram edit wideo (${(pct * 100).toInt()}%)…",
              )
            )
          }
          val fmt = RustCoreBridge.sniffAudioFile(rawVideoFile.absolutePath)
          if (fmt in audioOnlyFormats) {
            val (f, ext) = materializeAudioFile(rawVideoFile, audioDir, trackId, fmt)
            finalAudioFile = f
            finalFormat = ext
            "audio_only"
          } else if (fmt != "mp4" && fmt != "m4a" && fmt != "webm") {
            error("Niepoprawny plik wideo ($fmt)")
          } else {
            fmt
          }
        }
        val kind = dlVideoRes.getOrNull()
        if (dlVideoRes.isSuccess && kind != "audio_only") {
          savedVideoFile = rawVideoFile
        } else if (dlVideoRes.isFailure) {
          rawVideoFile.delete()
        }
      }

      // 2) Obtain clean audio file (preferring dedicated MP3/M4A stream in MUSIC mode when available,
      //    otherwise demuxing directly from the downloaded combined MP4)
      val shouldDownloadDedicatedAudio =
        meta.musicUrl != null &&
          finalAudioFile == null &&
          (mode == DownloadMode.MUSIC || savedVideoFile == null)

      if (shouldDownloadDedicatedAudio && meta.musicUrl != null && (savedVideoFile == null || meta.musicUrl != meta.videoUrl)) {
        val tempAudio = File(audioDir, "$trackId.tmp")
        val audioRes = runCatching {
          downloadFileWithProgress(meta.musicUrl, tempAudio, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.55f + pct * 0.22f,
                "Pobieram ścieżkę audio (${(pct * 100).toInt()}%)…",
              )
            )
          }
          val sniffed = RustCoreBridge.sniffAudioFile(tempAudio.absolutePath)
          if (sniffed == "invalid") error("Nieprawidłowy strumień audio")
          materializeAudioFile(tempAudio, audioDir, trackId, sniffed)
        }
        if (audioRes.isSuccess) {
          val (f, ext) = audioRes.getOrThrow()
          finalAudioFile = f
          finalFormat = ext
        } else {
          tempAudio.delete()
        }
      }

      if (finalAudioFile == null && savedVideoFile != null && meta.videoHasAudio) {
        onProgress(DownloadProgress(0.76f, "Wyciągam czyste audio M4A…"))
        val m4aDest = File(audioDir, "$trackId.m4a")
        if (MediaExtractorAudioConverter.demuxMp4AudioToM4a(savedVideoFile, m4aDest)) {
          finalAudioFile = m4aDest
          finalFormat = "m4a"
        } else {
          val mp4AudioCopy = File(audioDir, "$trackId.mp4")
          savedVideoFile.copyTo(mp4AudioCopy, overwrite = true)
          finalAudioFile = mp4AudioCopy
          finalFormat = "mp4"
        }
      }

      // 2b) Safety net: if dedicated music stream failed (e.g. expired CDN token) when saveEditVideo=false,
      //     fetch the combined video stream into a temp file, extract audio cleanly, and discard temp video.
      if (finalAudioFile == null && savedVideoFile == null && meta.videoUrl != null && meta.videoHasAudio) {
        val fallbackVideo = File(videosDir, "${trackId}_audiofallback.mp4")
        val dlFallback = runCatching {
          downloadFileWithProgress(meta.videoUrl, fallbackVideo, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.76f + pct * 0.12f,
                "Pobieram awaryjnie audio (${(pct * 100).toInt()}%)…",
              )
            )
          }
          val fmt = RustCoreBridge.sniffAudioFile(fallbackVideo.absolutePath)
          if (fmt in audioOnlyFormats) {
            val (f, ext) = materializeAudioFile(fallbackVideo, audioDir, trackId, fmt)
            finalAudioFile = f
            finalFormat = ext
            "audio_only"
          } else if (fmt != "mp4" && fmt != "m4a" && fmt != "webm") {
            error("Niepoprawny plik wideo ($fmt)")
          } else {
            fmt
          }
        }
        if (dlFallback.isSuccess && dlFallback.getOrNull() != "audio_only") {
          val m4aDest = File(audioDir, "$trackId.m4a")
          if (MediaExtractorAudioConverter.demuxMp4AudioToM4a(fallbackVideo, m4aDest)) {
            finalAudioFile = m4aDest
            finalFormat = "m4a"
          } else {
            val mp4AudioCopy = File(audioDir, "$trackId.mp4")
            fallbackVideo.copyTo(mp4AudioCopy, overwrite = true)
            finalAudioFile = mp4AudioCopy
            finalFormat = "mp4"
          }
          if (saveEditVideo) {
            val editDest = File(videosDir, "$trackId.mp4")
            if (fallbackVideo.renameTo(editDest)) {
              savedVideoFile = editDest
            }
          } else {
            fallbackVideo.delete()
          }
        } else if (dlFallback.isFailure) {
          fallbackVideo.delete()
        }
      }

      val resolvedAudio = finalAudioFile
        ?: throw IllegalStateException("Strumień audio jest niedostępny lub wygasł — spróbuj ponownie.")

      // 3) If user wants edit video AND we don't have a combined MP4 yet (e.g. YouTube/Instagram adaptive streams),
      //    download low-res adaptive video and mux it with resolvedAudio so the edit ALWAYS has sound.
      if (saveEditVideo && savedVideoFile == null && meta.videoUrl != null) {
        onProgress(DownloadProgress(0.84f, "Pobieram edit wideo (niska jakość z dźwiękiem)…"))
        val rawAdaptiveVideo = File(videosDir, "${trackId}_raw.mp4")
        val finalEditMp4 = File(videosDir, "$trackId.mp4")
        val vRes = runCatching {
          downloadFileWithProgress(meta.videoUrl, rawAdaptiveVideo, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.84f + pct * 0.08f,
                "Pobieram wideo editu (${(pct * 100).toInt()}%)…",
              )
            )
          }
          if (meta.videoHasAudio) {
            check(rawAdaptiveVideo.renameTo(finalEditMp4))
          } else {
            val muxed = MediaExtractorAudioConverter.muxVideoAndAudioToMp4(
              rawAdaptiveVideo,
              resolvedAudio,
              finalEditMp4,
            )
            rawAdaptiveVideo.delete()
            check(muxed)
          }
          finalEditMp4
        }
        if (vRes.isSuccess) {
          savedVideoFile = vRes.getOrThrow()
        } else {
          rawAdaptiveVideo.delete()
          finalEditMp4.delete()
        }
      } else if (!saveEditVideo && savedVideoFile != null) {
        savedVideoFile.delete()
        savedVideoFile = null
      }

      onProgress(DownloadProgress(0.93f, "Przygotowuję okładkę i falę dźwiękową…"))
      val durationMs = readDurationMs(resolvedAudio, meta.durationSec * 1000L)
      var coverPath = meta.coverUrl?.let { coverUrl ->
        val coverDest = File(coversDir, "$trackId.jpg")
        if (runCatching { downloadSimple(coverUrl, coverDest, streamHeaders) }.isSuccess && coverDest.length() > 512L) {
          coverDest.absolutePath
        } else {
          coverDest.delete()
          null
        }
      }

      var coverFrameMs: Long? = null
      if (coverPath == null && savedVideoFile != null) {
        val coverDest = File(coversDir, "$trackId.jpg")
        val frameAt = (durationMs / 5L).coerceAtLeast(300L)
        if (MediaExtractorAudioConverter.extractFrameToJpeg(savedVideoFile, frameAt, coverDest)) {
          coverPath = coverDest.absolutePath
          coverFrameMs = frameAt
        }
      }

      val waveform = RustCoreBridge.computeWaveformList(resolvedAudio.absolutePath, 64)
      val cleanTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: meta.title
      val cleanAuthor = if (mode == DownloadMode.MUSIC && meta.musicAuthor.isNotBlank()) {
        meta.musicAuthor
      } else {
        meta.author
      }

      val track = Track(
        id = trackId,
        tiktokId = meta.id,
        platform = source.platform,
        title = cleanTitle,
        author = cleanAuthor,
        sourceUrl = source.url,
        audioPath = resolvedAudio.absolutePath,
        videoPath = savedVideoFile?.absolutePath,
        coverPath = coverPath,
        coverFrameMs = coverFrameMs,
        format = finalFormat,
        durationMs = durationMs,
        fileSizeBytes = resolvedAudio.length(),
        addedAtMs = System.currentTimeMillis(),
        waveform = waveform,
      )

      onProgress(DownloadProgress(0.98f, "Zapisuję w bibliotece offline…"))
      RustCoreBridge.upsertTrack(dbPath, track, targetPlaylistId).getOrThrow()
      onProgress(DownloadProgress(1f, "Gotowe!"))
      track
    }
  }

  private fun materializeAudioFile(
    tempFile: File,
    audioDir: File,
    trackId: String,
    sniffed: String,
  ): Pair<File, String> {
    if (sniffed == "mp4") {
      val m4aFile = File(audioDir, "$trackId.m4a")
      if (MediaExtractorAudioConverter.demuxMp4AudioToM4a(tempFile, m4aFile)) {
        tempFile.delete()
        return m4aFile to "m4a"
      }
      val mp4Dest = File(audioDir, "$trackId.mp4")
      if (mp4Dest.exists()) mp4Dest.delete()
      check(tempFile.renameTo(mp4Dest)) { "Błąd zapisu pliku MP4" }
      return mp4Dest to "mp4"
    }
    val ext = when (sniffed) {
      "m4a", "aac" -> "m4a"
      "ogg" -> "ogg"
      "wav" -> "wav"
      "flac" -> "flac"
      "webm" -> "webm"
      else -> "mp3"
    }
    val dest = File(audioDir, "$trackId.$ext")
    if (dest.exists()) dest.delete()
    check(tempFile.renameTo(dest)) { "Nie udało się zapisać pliku audio." }
    return dest to ext
  }

  suspend fun importLocalAudio(
    context: Context,
    dbPath: String,
    uri: Uri,
    targetPlaylistId: String? = null,
  ): Result<Track> = withContext(Dispatchers.IO) {
    runCatching {
      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
      val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
      val trackId = "loc_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
      val displayName = queryDisplayName(context, uri) ?: "Utwór lokalny"
      val tempFile = File(audioDir, "$trackId.tmp")

      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(tempFile).use { output ->
          input.copyTo(output)
        }
      } ?: error("Nie można odczytać wybranego pliku.")

      val sniffed = RustCoreBridge.sniffAudioFile(tempFile.absolutePath)
      var videoPath: String? = null
      var coverPath: String? = null
      val savedFile: File
      val savedExt: String

      if (sniffed == "mp4") {
        val m4aFile = File(audioDir, "$trackId.m4a")
        val keptVideo = File(videosDir, "$trackId.mp4")
        tempFile.copyTo(keptVideo, overwrite = true)
        if (MediaExtractorAudioConverter.demuxMp4AudioToM4a(tempFile, m4aFile)) {
          tempFile.delete()
          savedFile = m4aFile
          savedExt = "m4a"
          videoPath = keptVideo.absolutePath
          val cDest = File(coversDir, "$trackId.jpg")
          if (MediaExtractorAudioConverter.extractFrameToJpeg(keptVideo, 500L, cDest)) {
            coverPath = cDest.absolutePath
          }
        } else {
          keptVideo.delete()
          val mp4Dest = File(audioDir, "$trackId.mp4")
          check(tempFile.renameTo(mp4Dest))
          savedFile = mp4Dest
          savedExt = "mp4"
        }
      } else {
        val ext = when (sniffed) {
          "m4a", "aac" -> "m4a"
          "ogg" -> "ogg"
          "wav" -> "wav"
          "flac" -> "flac"
          "webm" -> "webm"
          "mp3" -> "mp3"
          else -> displayName.substringAfterLast('.', "mp3").lowercase().take(5)
        }
        val dest = File(audioDir, "$trackId.$ext")
        check(tempFile.renameTo(dest)) { "Nie udało się zapisać zaimportowanego pliku." }
        savedFile = dest
        savedExt = ext
      }

      val durationMs = readDurationMs(savedFile, 0L)
      val waveform = RustCoreBridge.computeWaveformList(savedFile.absolutePath, 64)
      val titleClean = displayName.substringBeforeLast('.').ifBlank { "Lokalne audio" }

      val track = Track(
        id = trackId,
        tiktokId = "",
        platform = "local",
        title = titleClean,
        author = "Plik lokalny",
        sourceUrl = "",
        audioPath = savedFile.absolutePath,
        videoPath = videoPath,
        coverPath = coverPath,
        format = savedExt,
        durationMs = durationMs,
        fileSizeBytes = savedFile.length(),
        addedAtMs = System.currentTimeMillis(),
        waveform = waveform,
      )
      RustCoreBridge.upsertTrack(dbPath, track, targetPlaylistId).getOrThrow()
      track
    }
  }

  private suspend fun resolveMetadata(
    context: Context,
    source: MediaSourceInfo,
    onStageUpdate: (String) -> Unit,
  ): Result<ResolvedMediaBundle> {
    return when (source.platform) {
      "youtube" -> resolveYouTube(source.itemId, onStageUpdate)
      "instagram" -> resolveInstagram(context, source, onStageUpdate)
      else -> resolveTikTok(context, source.url, onStageUpdate)
    }
  }

  private suspend fun resolveTikTok(
    context: Context,
    tiktokUrl: String,
    onStageUpdate: (String) -> Unit,
  ): Result<ResolvedMediaBundle> {
    val tikwmHeaders = mapOf(
      "User-Agent" to DESKTOP_UA,
      "Referer" to "https://www.tikwm.com/",
    )

    // 1. Primary: TikWM API (with rate-limit POST retry)
    val encoded = URLEncoder.encode(tiktokUrl, "UTF-8")
    val tikwmGet = runCatching {
      val body = httpGetText("https://www.tikwm.com/api/?url=$encoded&hd=1", referer = "https://www.tikwm.com/")
      val meta = RustCoreBridge.parseTikWmResult(body).getOrThrow()
      val testUrl = meta.musicUrl ?: meta.videoUrl ?: error("Brak strumienia TikWM")
      check(probeStreamReachable(testUrl, tikwmHeaders)) { "Strumień TikWM niedostępny" }
      ResolvedMediaBundle(meta, tikwmHeaders)
    }
    if (tikwmGet.isSuccess) return tikwmGet

    val firstErr = tikwmGet.exceptionOrNull()?.message.orEmpty().lowercase()
    if (firstErr.contains("limit") || firstErr.contains("second") || firstErr.contains("429") || firstErr.contains("fast")) {
      delay(1350L)
      val tikwmRetry = runCatching {
        val body = httpPostFormWithCookies(
          "https://www.tikwm.com/api/",
          "url=$encoded&hd=1",
          linkedMapOf(),
          mapOf("Referer" to "https://www.tikwm.com/", "Origin" to "https://www.tikwm.com"),
        )
        val meta = RustCoreBridge.parseTikWmResult(body).getOrThrow()
        val testUrl = meta.musicUrl ?: meta.videoUrl ?: error("Brak strumienia TikWM")
        check(probeStreamReachable(testUrl, tikwmHeaders)) { "Strumień TikWM niedostępny" }
        ResolvedMediaBundle(meta, tikwmHeaders)
      }
      if (tikwmRetry.isSuccess) return tikwmRetry
    }

    // 2. Fallback: Follow vm.tiktok.com / vt.tiktok.com redirect & parse TikTok HTML with session cookies
    onStageUpdate("Próbuję alternatywne źródło TikTok (HTML)…")
    val resolvedUrl = runCatching { resolveFinalRedirectUrl(tiktokUrl) }.getOrDefault(tiktokUrl)
    val htmlRes = runCatching {
      val cookies = linkedMapOf<String, String>()
      val html = httpGetWithCookies(resolvedUrl, cookies, "https://www.tiktok.com/")
      val meta = RustCoreBridge.parseTikTokHtmlResult(html).getOrThrow()
      val headers = buildMap {
        put("User-Agent", DESKTOP_UA)
        put("Referer", "https://www.tiktok.com/")
        if (cookies.isNotEmpty()) {
          put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
      }
      val testUrl = meta.musicUrl ?: meta.videoUrl ?: error("Brak strumienia TikTok HTML")
      check(probeStreamReachable(testUrl, headers)) { "Strumień TikTok odrzucił połączenie" }
      ResolvedMediaBundle(meta, headers)
    }
    if (htmlRes.isSuccess) return htmlRes

    // 3. Final fallback: Chromium WebView extractor
    onStageUpdate("Próbuję alternatywne źródło TikTok (WebView)…")
    return TikTokWebViewExtractor.extract(context, resolvedUrl).map { web ->
      val headers = buildMap {
        put("User-Agent", DESKTOP_UA)
        put("Referer", web.referer)
        if (!web.cookieHeader.isNullOrBlank()) {
          put("Cookie", web.cookieHeader)
        }
      }
      ResolvedMediaBundle(web.meta, headers)
    }
  }

  private fun resolveYouTube(
    videoId: String,
    onStageUpdate: (String) -> Unit,
  ): Result<ResolvedMediaBundle> = runCatching {
    var lastError: String? = null
    for ((idx, client) in YOUTUBE_CLIENTS.withIndex()) {
      if (idx > 0) {
        onStageUpdate("Próbuję alternatywny klient YouTube (${client.clientName})…")
      }
      val attempt = runCatching {
        val clientJson = JSONObject()
          .put("clientName", client.clientName)
          .put("clientVersion", client.clientVersion)
          .put("hl", "en")
          .put("gl", "US")
          .apply {
            client.deviceMake?.let { put("deviceMake", it) }
            client.deviceModel?.let { put("deviceModel", it) }
            client.androidSdkVersion?.let { put("androidSdkVersion", it) }
          }
        val payload = JSONObject()
          .put("videoId", videoId)
          .put("context", JSONObject().put("client", clientJson))
          .toString()

        val conn = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
          requestMethod = "POST"
          doOutput = true
          connectTimeout = 12_000
          readTimeout = 15_000
          setRequestProperty("Content-Type", "application/json")
          setRequestProperty("User-Agent", client.userAgent)
        }
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val respText = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) error("YouTube API HTTP $code")

        val meta = RustCoreBridge.parseYouTubePlayerResult(respText).getOrThrow()
        val headers = mapOf("User-Agent" to client.userAgent)
        val probeTarget = meta.musicUrl ?: meta.videoUrl
          ?: error("Brak bezpośredniego strumienia audio/wideo")
        check(probeStreamReachable(probeTarget, headers)) {
          "Strumień YouTube zwrócił HTTP 403/brak dostępu"
        }
        ResolvedMediaBundle(meta, headers)
      }
      if (attempt.isSuccess) return@runCatching attempt.getOrThrow()
      lastError = attempt.exceptionOrNull()?.message
    }
    error(lastError ?: "YouTube nie udostępnił strumienia dla tego filmu (może być prywatny lub z ograniczeniem wiekowym).")
  }

  private suspend fun resolveInstagram(
    context: Context,
    source: MediaSourceInfo,
    onStageUpdate: (String) -> Unit,
  ): Result<ResolvedMediaBundle> {
    val resolvedUrl = if (source.itemId == "share" || source.itemId.isBlank()) {
      runCatching { resolveFinalRedirectUrl(source.url) }.getOrDefault(source.url)
    } else {
      source.url
    }
    val resolvedSource = RustCoreBridge.extractMediaSourceResult(resolvedUrl).getOrNull() ?: source
    val shortcode = resolvedSource.itemId.takeIf { it.isNotBlank() && it != "share" }
    val igKind = if (resolvedUrl.contains("/p/", ignoreCase = true)) "p" else "reel"
    val canonicalUrl = if (shortcode != null) {
      "https://www.instagram.com/$igKind/$shortcode/"
    } else {
      resolvedUrl
    }

    // 1. Primary: real Chromium WebView loads Instagram Relay/Polaris payload & network .mp4/DASH/audio URLs
    val webViewResult = InstagramWebViewExtractor.extract(context, canonicalUrl, timeoutMs = 11_000L)
    if (webViewResult.isSuccess) {
      val web = webViewResult.getOrThrow()
      return Result.success(ResolvedMediaBundle(web.meta, buildIgHeaders(web.cookieHeader, web.referer)))
    }

    // 2. Embed WebView fallback (often bypasses login wall on public Reels/Posts)
    if (shortcode != null) {
      onStageUpdate("Próbuję alternatywny tryb Instagram (Embed)…")
      val embedUrl = "https://www.instagram.com/$igKind/$shortcode/embed/captioned/"
      val embedWeb = InstagramWebViewExtractor.extract(context, embedUrl, timeoutMs = 9_000L)
      if (embedWeb.isSuccess) {
        val web = embedWeb.getOrThrow()
        val fixedMeta = if (web.meta.id == "ig_reel" || web.meta.id == "ig_audio") web.meta.copy(id = shortcode) else web.meta
        return Result.success(ResolvedMediaBundle(fixedMeta, buildIgHeaders(web.cookieHeader, web.referer)))
      }
    }

    // 3. Lightweight HTTP HTML + GraphQL + /embed/captioned/ HTML fallbacks
    return runCatching {
      val resolvedShortcode = shortcode
        ?: error("Nie udało się odczytać identyfikatora posta/rolki Instagrama (link może być prywatny).")

      onStageUpdate("Próbuję zapasowe API Instagrama…")
      val cookies = linkedMapOf<String, String>()
      val pageHtml = runCatching {
        httpGetWithCookies("https://www.instagram.com/$igKind/$resolvedShortcode/", cookies, "https://www.instagram.com/")
      }.getOrNull()
      if (!pageHtml.isNullOrBlank()) {
        val fromHtml = RustCoreBridge.parseInstagramHtmlResult(pageHtml)
        if (fromHtml.isSuccess) {
          val meta = fromHtml.getOrThrow().copy(id = resolvedShortcode)
          return@runCatching ResolvedMediaBundle(meta, buildIgHeadersFromMap(cookies, "https://www.instagram.com/"))
        }
      }

      if (cookies["csrftoken"].isNullOrBlank()) {
        runCatching { httpGetWithCookies("https://www.instagram.com/", cookies, "https://www.instagram.com/") }
      }
      val csrf = cookies["csrftoken"].orEmpty()
      for (docId in listOf("27130156389949648", "10015901848480474", "8845758582119845")) {
        val gqlRes = runCatching {
          val vars = URLEncoder.encode("""{"shortcode":"$resolvedShortcode"}""", "UTF-8")
          val body = "variables=$vars&doc_id=$docId&lsd=AVqbxe3J_YA"
          val json = httpPostFormWithCookies(
            "https://www.instagram.com/api/graphql",
            body,
            cookies,
            mapOf(
              "X-IG-App-ID" to "936619743392459",
              "X-FB-LSD" to "AVqbxe3J_YA",
              "X-CSRFToken" to csrf,
              "Sec-Fetch-Site" to "same-origin",
              "Referer" to "https://www.instagram.com/$igKind/$resolvedShortcode/",
            ),
          )
          RustCoreBridge.parseInstagramJsonResult(json).getOrThrow()
        }
        if (gqlRes.isSuccess) {
          return@runCatching ResolvedMediaBundle(gqlRes.getOrThrow(), buildIgHeadersFromMap(cookies, "https://www.instagram.com/"))
        }
      }

      val embedHtml = runCatching {
        httpGetWithCookies(
          "https://www.instagram.com/$igKind/$resolvedShortcode/embed/captioned/",
          cookies,
          "https://www.instagram.com/",
        )
      }.getOrNull()
      if (!embedHtml.isNullOrBlank()) {
        val fromEmbed = RustCoreBridge.parseInstagramHtmlResult(embedHtml)
        if (fromEmbed.isSuccess) {
          val meta = fromEmbed.getOrThrow().copy(id = resolvedShortcode)
          return@runCatching ResolvedMediaBundle(meta, buildIgHeadersFromMap(cookies, "https://www.instagram.com/"))
        }
      }

      throw IllegalStateException(
        webViewResult.exceptionOrNull()?.message
          ?: "Instagram nie udostępnił publicznego strumienia dla tego linku (konto może być prywatne)."
      )
    }
  }

  private fun buildIgHeaders(cookieHeader: String?, referer: String): Map<String, String> = buildMap {
    put("User-Agent", DESKTOP_UA)
    put("Referer", referer)
    if (!cookieHeader.isNullOrBlank()) {
      put("Cookie", cookieHeader)
    }
  }

  private fun buildIgHeadersFromMap(cookies: Map<String, String>, referer: String): Map<String, String> = buildMap {
    put("User-Agent", DESKTOP_UA)
    put("Referer", referer)
    if (cookies.isNotEmpty()) {
      put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }
  }

  private fun probeStreamReachable(urlStr: String, headers: Map<String, String>): Boolean {
    return runCatching {
      var currentUrl = urlStr
      var redirects = 0
      while (redirects < 5) {
        val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          instanceFollowRedirects = false
          connectTimeout = 8_000
          readTimeout = 8_000
          headers.forEach { (k, v) -> setRequestProperty(k, v) }
          setRequestProperty("Range", "bytes=0-63")
        }
        val code = conn.responseCode
        if (code in 300..399) {
          val loc = conn.getHeaderField("Location")
          conn.disconnect()
          if (loc.isNullOrBlank()) return@runCatching false
          currentUrl = URL(URL(currentUrl), loc).toString()
          redirects++
          continue
        }
        conn.disconnect()
        return@runCatching code in 200..299
      }
      false
    }.getOrDefault(false)
  }

  private fun resolveFinalRedirectUrl(urlStr: String): String {
    var cur = urlStr
    var hops = 0
    while (hops < 6) {
      val conn = (URL(cur).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", DESKTOP_UA)
      }
      val code = conn.responseCode
      val loc = conn.getHeaderField("Location")
      conn.disconnect()
      if (code in 300..399 && !loc.isNullOrBlank()) {
        cur = URL(URL(cur), loc).toString()
        hops++
      } else {
        break
      }
    }
    return cur
  }

  private fun httpGetWithCookies(
    urlStr: String,
    cookies: MutableMap<String, String>,
    referer: String,
  ): String {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      instanceFollowRedirects = true
      connectTimeout = 12_000
      readTimeout = 15_000
      setRequestProperty("User-Agent", DESKTOP_UA)
      setRequestProperty("Accept", "text/html,application/json,*/*")
      setRequestProperty("Referer", referer)
      if (cookies.isNotEmpty()) {
        setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
      }
    }
    collectCookies(conn, cookies)
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) error("HTTP $code")
    return text
  }

  private fun httpPostFormWithCookies(
    urlStr: String,
    formBody: String,
    cookies: MutableMap<String, String>,
    extraHeaders: Map<String, String>,
  ): String {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      doOutput = true
      connectTimeout = 12_000
      readTimeout = 15_000
      setRequestProperty("User-Agent", DESKTOP_UA)
      setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
      extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
      if (cookies.isNotEmpty()) {
        setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
      }
    }
    conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
    collectCookies(conn, cookies)
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) error("HTTP $code")
    return text
  }

  private fun collectCookies(conn: HttpURLConnection, cookies: MutableMap<String, String>) {
    val setCookies = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"] ?: return
    for (header in setCookies) {
      val kv = header.substringBefore(';').trim()
      val eq = kv.indexOf('=')
      if (eq > 0) {
        cookies[kv.substring(0, eq).trim()] = kv.substring(eq + 1).trim()
      }
    }
  }

  private fun httpGetText(urlStr: String, referer: String): String {
    var currentUrl = urlStr
    var redirects = 0
    while (redirects < 6) {
      val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        instanceFollowRedirects = false
        connectTimeout = 12_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", DESKTOP_UA)
        setRequestProperty("Accept", "application/json,text/html,application/xhtml+xml,*/*")
        setRequestProperty("Referer", referer)
      }
      val code = conn.responseCode
      if (code in 300..399) {
        val loc = conn.getHeaderField("Location")
        conn.disconnect()
        if (loc.isNullOrBlank()) break
        currentUrl = URL(URL(currentUrl), loc).toString()
        redirects++
        continue
      }
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
      conn.disconnect()
      if (code !in 200..299) error("HTTP $code")
      return text
    }
    error("Zbyt wiele przekierowań HTTP")
  }

  private suspend fun downloadFileWithProgress(
    urlStr: String,
    dest: File,
    headers: Map<String, String>,
    onProgress: (Float) -> Unit,
  ) {
    var lastErr: Exception? = null
    repeat(2) { attempt ->
      try {
        downloadFileOnce(urlStr, dest, headers, onProgress)
        return
      } catch (e: IOException) {
        lastErr = e
        runCatching { dest.delete() }
        if (attempt == 0) delay(650L)
      }
    }
    throw (lastErr ?: IOException("Nie udało się pobrać pliku"))
  }

  private fun downloadFileOnce(
    urlStr: String,
    dest: File,
    headers: Map<String, String>,
    onProgress: (Float) -> Unit,
  ) {
    var currentUrl = urlStr
    var redirects = 0
    while (redirects < 6) {
      val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        instanceFollowRedirects = false
        connectTimeout = 15_000
        readTimeout = 30_000
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
      }
      val code = conn.responseCode
      if (code in 300..399) {
        val loc = conn.getHeaderField("Location")
        conn.disconnect()
        if (loc.isNullOrBlank()) break
        currentUrl = URL(URL(currentUrl), loc).toString()
        redirects++
        continue
      }
      if (code !in 200..299) {
        conn.disconnect()
        throw IOException("HTTP $code przy pobieraniu")
      }
      val total = conn.contentLengthLong
      dest.parentFile?.mkdirs()
      conn.inputStream.use { input ->
        FileOutputStream(dest).use { output ->
          val buf = ByteArray(16 * 1024)
          var downloaded = 0L
          while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            output.write(buf, 0, read)
            downloaded += read
            if (total > 0) {
              onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
            }
          }
        }
      }
      conn.disconnect()
      return
    }
    throw IOException("Zbyt wiele przekierowań podczas pobierania")
  }

  private fun downloadSimple(urlStr: String, dest: File, headers: Map<String, String>) {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      instanceFollowRedirects = true
      connectTimeout = 10_000
      readTimeout = 12_000
      setRequestProperty("User-Agent", headers["User-Agent"] ?: DESKTOP_UA)
      headers["Referer"]?.let { setRequestProperty("Referer", it) }
    }
    if (conn.responseCode !in 200..299) {
      conn.disconnect()
      error("HTTP ${conn.responseCode}")
    }
    conn.inputStream.use { input ->
      FileOutputStream(dest).use { output ->
        input.copyTo(output)
      }
    }
    conn.disconnect()
  }

  private fun readDurationMs(file: File, fallbackMs: Long): Long {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(file.absolutePath)
      val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
      raw?.toLongOrNull()?.takeIf { it > 0L } ?: fallbackMs
    } catch (_: Exception) {
      fallbackMs
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
          if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
  }
}
