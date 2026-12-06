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
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

object TikTokAudioDownloader {
  private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
  private const val YT_IOS_UA =
    "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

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
          "Wklej link z TikToka, Instagrama (Reels) lub YouTube Shorts."
        )
      }

      val platformLabel = when (source.platform) {
        "instagram" -> "Instagram"
        "youtube" -> "YouTube Shorts"
        else -> "TikTok"
      }

      onProgress(DownloadProgress(0.14f, "Pobieram metadane ($platformLabel)…"))
      val meta = resolveMetadata(source).getOrElse { err ->
        throw IllegalStateException("Nie udało się pobrać danych z $platformLabel: ${err.message}")
      }

      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
      val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
      val trackId = "tr_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"

      val streamHeaders = if (source.platform == "youtube") {
        mapOf("User-Agent" to YT_IOS_UA)
      } else {
        mapOf("User-Agent" to DESKTOP_UA, "Referer" to "https://www.${source.platform}.com/")
      }

      var savedVideoFile: File? = null
      var finalAudioFile: File? = null
      var finalFormat = "mp3"

      // 1) If we want low-quality edit video OR VIDEO_AUDIO mode and videoUrl is a combined MP4 (TikTok/Instagram/YT prog),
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
                0.20f + pct * 0.45f,
                "Pobieram edit wideo (${(pct * 100).toInt()}%)…",
              )
            )
          }
          val fmt = RustCoreBridge.sniffAudioFile(rawVideoFile.absolutePath)
          if (fmt != "mp4" && fmt != "m4a" && fmt != "webm") {
            error("Niepoprawny plik wideo ($fmt)")
          }
        }
        if (dlVideoRes.isSuccess) {
          savedVideoFile = rawVideoFile
        } else {
          rawVideoFile.delete()
        }
      }

      // 2) Obtain clean audio file (preferring dedicated MP3/M4A stream in MUSIC mode when available,
      //    otherwise demuxing directly from the downloaded combined MP4)
      val shouldDownloadDedicatedAudio =
        meta.musicUrl != null &&
          (mode == DownloadMode.MUSIC || savedVideoFile == null)

      if (shouldDownloadDedicatedAudio && meta.musicUrl != null && meta.musicUrl != meta.videoUrl) {
        val tempAudio = File(audioDir, "$trackId.tmp")
        val audioRes = runCatching {
          downloadFileWithProgress(meta.musicUrl, tempAudio, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.55f + pct * 0.24f,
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
        onProgress(DownloadProgress(0.75f, "Wyciągam czyste audio M4A…"))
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

      val resolvedAudio = finalAudioFile
        ?: throw IllegalStateException("Nie udało się zapisać audio z podanego źródła.")

      // 3) If user wants edit video AND we don't have a combined MP4 yet (e.g. YouTube Shorts adaptive 240p/360p),
      //    download low-res adaptive video and mux it with resolvedAudio so the edit ALWAYS has sound!
      if (saveEditVideo && savedVideoFile == null && meta.videoUrl != null) {
        onProgress(DownloadProgress(0.80f, "Pobieram edit wideo (niska jakość z dźwiękiem)…"))
        val rawAdaptiveVideo = File(videosDir, "${trackId}_raw.mp4")
        val finalEditMp4 = File(videosDir, "$trackId.mp4")
        val vRes = runCatching {
          downloadFileWithProgress(meta.videoUrl, rawAdaptiveVideo, streamHeaders) { pct ->
            onProgress(
              DownloadProgress(
                0.80f + pct * 0.10f,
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

      onProgress(DownloadProgress(0.92f, "Przygotowuję okładkę i falę dźwiękową…"))
      val durationMs = readDurationMs(resolvedAudio, meta.durationSec * 1000L)
      var coverPath = meta.coverUrl?.let { coverUrl ->
        val coverDest = File(coversDir, "$trackId.jpg")
        if (runCatching { downloadSimple(coverUrl, coverDest) }.isSuccess && coverDest.length() > 512L) {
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

  private fun resolveMetadata(source: MediaSourceInfo): Result<ResolvedTrackMeta> {
    return when (source.platform) {
      "youtube" -> resolveYouTube(source.itemId)
      "instagram" -> resolveInstagram(source)
      else -> resolveTikTok(source.url)
    }
  }

  private fun resolveTikTok(tiktokUrl: String): Result<ResolvedTrackMeta> {
    val tikwmResult = runCatching {
      val encoded = URLEncoder.encode(tiktokUrl, "UTF-8")
      val apiUrl = "https://www.tikwm.com/api/?url=$encoded&hd=1"
      val body = httpGetText(apiUrl, referer = "https://www.tikwm.com/")
      RustCoreBridge.parseTikWmResult(body).getOrThrow()
    }
    if (tikwmResult.isSuccess) return tikwmResult

    return runCatching {
      val html = httpGetText(tiktokUrl, referer = "https://www.tiktok.com/")
      RustCoreBridge.parseTikTokHtmlResult(html).getOrThrow()
    }
  }

  private fun resolveYouTube(videoId: String): Result<ResolvedTrackMeta> = runCatching {
    val payload = JSONObject().apply {
      put("videoId", videoId)
      put(
        "context",
        JSONObject().put(
          "client",
          JSONObject()
            .put("clientName", "IOS")
            .put("clientVersion", "20.10.4")
            .put("deviceModel", "iPhone16,2")
            .put("hl", "en")
            .put("gl", "US"),
        ),
      )
    }.toString()

    val conn = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      doOutput = true
      connectTimeout = 12_000
      readTimeout = 15_000
      setRequestProperty("Content-Type", "application/json")
      setRequestProperty("User-Agent", YT_IOS_UA)
    }
    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val respText = stream?.bufferedReader()?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) error("YouTube API HTTP $code")
    RustCoreBridge.parseYouTubePlayerResult(respText).getOrThrow()
  }

  private fun resolveInstagram(source: MediaSourceInfo): Result<ResolvedTrackMeta> = runCatching {
    // 1. Follow redirects if it's a /share/reel/... link
    val finalUrl = if (source.itemId == "share" || source.itemId.isBlank()) {
      resolveFinalRedirectUrl(source.url)
    } else {
      source.url
    }
    val resolvedSource = RustCoreBridge.extractMediaSourceResult(finalUrl).getOrNull() ?: source
    val shortcode = resolvedSource.itemId.takeIf { it.isNotBlank() && it != "share" }
      ?: error("Nie udało się odczytać identyfikatora rolki Instagrama.")

    // 2. Fetch page + cookies (CSRF) and try HTML extraction first
    val cookies = linkedMapOf<String, String>()
    val pageHtml = runCatching {
      httpGetWithCookies("https://www.instagram.com/reel/$shortcode/", cookies, "https://www.instagram.com/")
    }.getOrNull()
    if (!pageHtml.isNullOrBlank()) {
      val fromHtml = RustCoreBridge.parseInstagramHtmlResult(pageHtml)
      if (fromHtml.isSuccess) return@runCatching fromHtml.getOrThrow().copy(id = shortcode)
    }

    // 3. Try Instagram GraphQL API with CSRF cookie
    if (cookies["csrftoken"].isNullOrBlank()) {
      runCatching { httpGetWithCookies("https://www.instagram.com/", cookies, "https://www.instagram.com/") }
    }
    val csrf = cookies["csrftoken"].orEmpty()
    for (docId in listOf("10015901848480474", "8845758582119845")) {
      val gqlRes = runCatching {
        val vars = URLEncoder.encode("""{"shortcode":"$shortcode"}""", "UTF-8")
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
            "Referer" to "https://www.instagram.com/reel/$shortcode/",
          ),
        )
        RustCoreBridge.parseInstagramJsonResult(json).getOrThrow()
      }
      if (gqlRes.isSuccess) return@runCatching gqlRes.getOrThrow()
    }

    // 4. Fallback: captioned embed HTML
    val embedHtml = runCatching {
      httpGetWithCookies(
        "https://www.instagram.com/reel/$shortcode/embed/captioned/",
        cookies,
        "https://www.instagram.com/",
      )
    }.getOrNull()
    if (!embedHtml.isNullOrBlank()) {
      val fromEmbed = RustCoreBridge.parseInstagramHtmlResult(embedHtml)
      if (fromEmbed.isSuccess) return@runCatching fromEmbed.getOrThrow().copy(id = shortcode)
    }

    // 5. Fallback: ?__a=1&__d=dis JSON endpoint
    val jsonFallback = runCatching {
      val raw = httpGetWithCookies(
        "https://www.instagram.com/reel/$shortcode/?__a=1&__d=dis",
        cookies,
        "https://www.instagram.com/",
      )
      RustCoreBridge.parseInstagramJsonResult(raw).getOrThrow()
    }
    if (jsonFallback.isSuccess) return@runCatching jsonFallback.getOrThrow()

    throw IllegalStateException(
      "Instagram zablokował dostęp anonimowy lub rolka jest prywatna. Spróbuj ponownie za chwilę."
    )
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

  private fun downloadFileWithProgress(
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
        error("HTTP $code przy pobieraniu")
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
    error("Nie udało się pobrać pliku")
  }

  private fun downloadSimple(urlStr: String, dest: File) {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      instanceFollowRedirects = true
      connectTimeout = 10_000
      readTimeout = 12_000
      setRequestProperty("User-Agent", DESKTOP_UA)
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
