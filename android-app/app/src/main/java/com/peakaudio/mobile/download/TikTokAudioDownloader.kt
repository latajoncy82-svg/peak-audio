package com.peakaudio.mobile.download

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.ResolvedTrackMeta
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.nativecore.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

object TikTokAudioDownloader {
  private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  data class DownloadProgress(
    val fraction: Float,
    val stageLabel: String,
  )

  suspend fun downloadFromTikTok(
    context: Context,
    dbPath: String,
    rawInput: String,
    mode: DownloadMode,
    customTitle: String?,
    targetPlaylistId: String?,
    onProgress: (DownloadProgress) -> Unit,
  ): Result<Track> = withContext(Dispatchers.IO) {
    runCatching {
      onProgress(DownloadProgress(0.06f, "Analizuję link TikTok (Rust Core)…"))
      val extractedUrl = RustCoreBridge.extractTikTokUrl(rawInput)
      require(extractedUrl.isNotBlank()) {
        "Wklej prawidłowy link z TikToka (np. tiktok.com/… lub vm.tiktok.com/…)."
      }

      onProgress(DownloadProgress(0.18f, "Pobieram metadane audio…"))
      val meta = resolveMetadata(extractedUrl).getOrElse { err ->
        throw IllegalStateException("Nie udało się pobrać informacji o audio z TikToka: ${err.message}")
      }

      val candidates = when (mode) {
        DownloadMode.MUSIC -> listOfNotNull(meta.musicUrl, meta.videoUrl)
        DownloadMode.VIDEO_AUDIO -> listOfNotNull(meta.videoUrl, meta.musicUrl)
      }
      require(candidates.isNotEmpty()) { "Brak dostępnego strumienia audio dla tego filmu." }

      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
      val trackId = "tr_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
      val tempDownload = File(audioDir, "${trackId}.tmp")

      var sniffedFormat = "invalid"
      var lastDownloadErr: Throwable? = null

      for ((index, mediaUrl) in candidates.withIndex()) {
        onProgress(
          DownloadProgress(
            0.28f,
            if (index == 0) "Pobieram strumień audio…" else "Próbuję alternatywny strumień…"
          )
        )
        val dlResult = runCatching {
          downloadFileWithProgress(mediaUrl, tempDownload) { pct ->
            onProgress(DownloadProgress(0.28f + pct * 0.52f, "Pobieranie offline (${(pct * 100).toInt()}%)…"))
          }
          val fmt = RustCoreBridge.sniffAudioFile(tempDownload.absolutePath)
          if (fmt == "invalid") {
            error("Pobrany plik nie zawiera poprawnego audio (format=$fmt)")
          }
          fmt
        }
        if (dlResult.isSuccess) {
          sniffedFormat = dlResult.getOrThrow()
          break
        } else {
          lastDownloadErr = dlResult.exceptionOrNull()
          tempDownload.delete()
        }
      }

      if (sniffedFormat == "invalid") {
        throw IllegalStateException(
          lastDownloadErr?.message ?: "Nie udało się pobrać poprawnego strumienia audio."
        )
      }

      onProgress(DownloadProgress(0.84f, "Optymalizuję plik do trybu offline…"))
      val finalFile: File
      val finalFormat: String
      if (sniffedFormat == "mp4") {
        val m4aFile = File(audioDir, "$trackId.m4a")
        if (MediaExtractorAudioConverter.demuxMp4AudioToM4a(tempDownload, m4aFile)) {
          tempDownload.delete()
          finalFile = m4aFile
          finalFormat = "m4a"
        } else {
          val mp4Fallback = File(audioDir, "$trackId.mp4")
          tempDownload.renameTo(mp4Fallback)
          finalFile = mp4Fallback
          finalFormat = "mp4"
        }
      } else {
        val ext = when (sniffedFormat) {
          "m4a", "aac" -> "m4a"
          "ogg" -> "ogg"
          "wav" -> "wav"
          "flac" -> "flac"
          "webm" -> "webm"
          else -> "mp3"
        }
        val dest = File(audioDir, "$trackId.$ext")
        if (dest.exists()) dest.delete()
        check(tempDownload.renameTo(dest)) { "Nie udało się zapisać pliku audio." }
        finalFile = dest
        finalFormat = ext
      }

      onProgress(DownloadProgress(0.91f, "Pobieram okładkę i analizuję falę dźwiękową…"))
      val coverPath = meta.coverUrl?.let { coverUrl ->
        val coverDest = File(coversDir, "$trackId.jpg")
        if (runCatching { downloadSimple(coverUrl, coverDest) }.isSuccess && coverDest.length() > 512L) {
          coverDest.absolutePath
        } else {
          coverDest.delete()
          null
        }
      }

      val durationMs = readDurationMs(finalFile, meta.durationSec * 1000L)
      val waveform = RustCoreBridge.computeWaveformList(finalFile.absolutePath, 64)
      val cleanTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: meta.title
      val cleanAuthor = if (mode == DownloadMode.MUSIC && meta.musicAuthor.isNotBlank()) {
        meta.musicAuthor
      } else {
        meta.author
      }

      val track = Track(
        id = trackId,
        tiktokId = meta.id,
        title = cleanTitle,
        author = cleanAuthor,
        sourceUrl = extractedUrl,
        audioPath = finalFile.absolutePath,
        coverPath = coverPath,
        format = finalFormat,
        durationMs = durationMs,
        fileSizeBytes = finalFile.length(),
        addedAtMs = System.currentTimeMillis(),
        waveform = waveform,
      )

      onProgress(DownloadProgress(0.97f, "Zapisuję w bazie offline…"))
      RustCoreBridge.upsertTrack(dbPath, track, targetPlaylistId).getOrThrow()
      onProgress(DownloadProgress(1f, "Gotowe!"))
      track
    }
  }

  suspend fun importLocalAudio(
    context: Context,
    dbPath: String,
    uri: Uri,
    targetPlaylistId: String? = null,
  ): Result<Track> = withContext(Dispatchers.IO) {
    runCatching {
      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val trackId = "loc_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
      val displayName = queryDisplayName(context, uri) ?: "Utwór lokalny"
      val tempFile = File(audioDir, "$trackId.tmp")

      context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(tempFile).use { output ->
          input.copyTo(output)
        }
      } ?: error("Nie można odczytać wybranego pliku.")

      val sniffed = RustCoreBridge.sniffAudioFile(tempFile.absolutePath)
      val ext = when (sniffed) {
        "m4a", "aac" -> "m4a"
        "mp4" -> "mp4"
        "ogg" -> "ogg"
        "wav" -> "wav"
        "flac" -> "flac"
        "webm" -> "webm"
        "mp3" -> "mp3"
        else -> displayName.substringAfterLast('.', "mp3").lowercase().take(5)
      }
      val finalFile = File(audioDir, "$trackId.$ext")
      if (sniffed == "mp4" && MediaExtractorAudioConverter.demuxMp4AudioToM4a(tempFile, File(audioDir, "$trackId.m4a"))) {
        tempFile.delete()
      } else {
        check(tempFile.renameTo(finalFile)) { "Nie udało się zapisać zaimportowanego pliku." }
      }
      val savedFile = if (File(audioDir, "$trackId.m4a").exists() && sniffed == "mp4") {
        File(audioDir, "$trackId.m4a")
      } else {
        finalFile
      }
      val savedExt = savedFile.extension.ifBlank { "mp3" }
      val durationMs = readDurationMs(savedFile, 0L)
      val waveform = RustCoreBridge.computeWaveformList(savedFile.absolutePath, 64)
      val titleClean = displayName.substringBeforeLast('.').ifBlank { "Lokalne audio" }

      val track = Track(
        id = trackId,
        tiktokId = "",
        title = titleClean,
        author = "Plik lokalny",
        sourceUrl = "",
        audioPath = savedFile.absolutePath,
        coverPath = null,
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

  private fun resolveMetadata(tiktokUrl: String): Result<ResolvedTrackMeta> {
    val tikwmResult = runCatching {
      val encoded = URLEncoder.encode(tiktokUrl, "UTF-8")
      val apiUrl = "https://www.tikwm.com/api/?url=$encoded&hd=1"
      val body = httpGetText(apiUrl, referer = "https://www.tikwm.com/")
      RustCoreBridge.parseTikWmResult(body).getOrThrow()
    }
    if (tikwmResult.isSuccess) {
      return tikwmResult
    }

    // Fallback: direct TikTok HTML rehydration parser in Rust
    return runCatching {
      val html = httpGetText(tiktokUrl, referer = "https://www.tiktok.com/")
      RustCoreBridge.parseTikTokHtmlResult(html).getOrThrow()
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
      if (code !in 200..299) {
        error("HTTP $code")
      }
      return text
    }
    error("Zbyt wiele przekierowań HTTP")
  }

  private fun downloadFileWithProgress(
    urlStr: String,
    dest: File,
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
        setRequestProperty("User-Agent", DESKTOP_UA)
        setRequestProperty("Referer", "https://www.tiktok.com/")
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
        error("HTTP $code przy pobieraniu audio")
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
    error("Nie udało się pobrać pliku audio")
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
