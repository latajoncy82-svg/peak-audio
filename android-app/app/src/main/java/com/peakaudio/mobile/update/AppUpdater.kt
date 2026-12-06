package com.peakaudio.mobile.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.peakaudio.mobile.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {
  private const val GITHUB_LATEST_URL =
    "https://api.github.com/repos/latajoncy82-svg/peak-audio/releases/latest"
  private const val PEAK_LABS_API_URL =
    "https://peaklabstudio.vercel.app/api/releases"

  fun getInstalledVersionName(context: Context): String {
    return runCatching {
      val info = context.packageManager.getPackageInfo(context.packageName, 0)
      info.versionName ?: "1.3.0"
    }.getOrElse { "1.3.0" }
  }

  fun compareSemVer(remoteTag: String, localVersion: String): Int {
    val rParts = parseParts(remoteTag)
    val lParts = parseParts(localVersion)
    for (i in 0 until 3) {
      val diff = rParts[i].compareTo(lParts[i])
      if (diff != 0) return diff
    }
    return 0
  }

  private fun parseParts(raw: String): IntArray {
    val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
    val nums = cleaned.split('.').mapNotNull { it.toIntOrNull() }
    return intArrayOf(
      nums.getOrElse(0) { 0 },
      nums.getOrElse(1) { 0 },
      nums.getOrElse(2) { 0 },
    )
  }

  suspend fun checkForUpdate(currentVersion: String): Result<AppUpdateInfo?> =
    withContext(Dispatchers.IO) {
      runCatching {
        val ghResult = runCatching { fetchFromGitHub(currentVersion) }
        if (ghResult.isSuccess) return@runCatching ghResult.getOrNull()

        fetchFromPeakLabs(currentVersion)
      }
    }

  private fun fetchFromGitHub(currentVersion: String): AppUpdateInfo? {
    val body = httpGetJson(GITHUB_LATEST_URL)
    val root = JSONObject(body)
    val tag = root.optString("tag_name").trim()
    if (tag.isBlank() || compareSemVer(tag, currentVersion) <= 0) return null

    val assets = root.optJSONArray("assets") ?: JSONArray()
    var apkUrl = ""
    var apkSize = 0L
    for (i in 0 until assets.length()) {
      val asset = assets.optJSONObject(i) ?: continue
      val name = asset.optString("name")
      if (name.endsWith(".apk", ignoreCase = true)) {
        apkUrl = asset.optString("browser_download_url")
        apkSize = asset.optLong("size", 0L)
        break
      }
    }
    if (apkUrl.isBlank()) return null

    return AppUpdateInfo(
      tag = tag,
      versionName = tag.removePrefix("v").removePrefix("V"),
      title = root.optString("name", "Peak Audio $tag"),
      changelog = root.optString("body", ""),
      apkUrl = apkUrl,
      apkSizeBytes = apkSize,
    )
  }

  private fun fetchFromPeakLabs(currentVersion: String): AppUpdateInfo? {
    val body = httpGetJson(PEAK_LABS_API_URL)
    val root = JSONObject(body)
    val releases = root.optJSONObject("products")
      ?.optJSONObject("audio")
      ?.optJSONArray("releases") ?: return null
    val latest = releases.optJSONObject(0) ?: return null
    val tag = latest.optString("tag").trim()
    if (tag.isBlank() || compareSemVer(tag, currentVersion) <= 0) return null

    val apk = latest.optJSONObject("assets")?.optJSONObject("apk") ?: return null
    val apkUrl = apk.optString("downloadUrl")
    if (apkUrl.isBlank()) return null

    return AppUpdateInfo(
      tag = tag,
      versionName = tag.removePrefix("v").removePrefix("V"),
      title = latest.optString("name", "Peak Audio $tag"),
      changelog = latest.optString("body", ""),
      apkUrl = apkUrl,
      apkSizeBytes = apk.optLong("size", 0L),
    )
  }

  suspend fun downloadUpdateApk(
    context: Context,
    update: AppUpdateInfo,
    onProgress: (Float) -> Unit,
  ): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
      val dest = File(updatesDir, "Peak-Audio-${update.tag}.apk")
      val tmp = File(updatesDir, "Peak-Audio-${update.tag}.apk.tmp")

      var currentUrl = update.apkUrl
      var redirects = 0
      while (redirects < 6) {
        val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          instanceFollowRedirects = false
          connectTimeout = 15_000
          readTimeout = 45_000
          setRequestProperty("User-Agent", "PeakAudio-Android")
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
          error("HTTP $code podczas pobierania aktualizacji")
        }
        val total = conn.contentLengthLong.takeIf { it > 0L } ?: update.apkSizeBytes
        conn.inputStream.use { input ->
          FileOutputStream(tmp).use { output ->
            val buf = ByteArray(32 * 1024)
            var downloaded = 0L
            while (true) {
              val read = input.read(buf)
              if (read <= 0) break
              output.write(buf, 0, read)
              downloaded += read
              if (total > 0L) {
                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
              }
            }
          }
        }
        conn.disconnect()
        break
      }

      // Verify ZIP/APK header ('PK')
      val header = ByteArray(2)
      FileInputStream(tmp).use { it.read(header) }
      if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
        tmp.delete()
        error("Pobrany plik nie jest prawidłowym pakietem APK")
      }

      if (dest.exists()) dest.delete()
      check(tmp.renameTo(dest)) { "Nie udało się zapisać pliku APK" }
      dest
    }
  }

  fun cleanupOldApks(context: Context) {
    runCatching {
      val dir = File(context.cacheDir, "updates")
      if (dir.exists()) {
        dir.listFiles()?.forEach { it.delete() }
      }
    }
  }

  fun launchApkInstall(context: Context, apkFile: File): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
      !context.packageManager.canRequestPackageInstalls()
    ) {
      val permIntent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
      ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(permIntent)
      return false
    }

    val uri = FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      apkFile,
    )
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(installIntent)
    return true
  }

  private fun httpGetJson(urlStr: String): String {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      instanceFollowRedirects = true
      connectTimeout = 10_000
      readTimeout = 12_000
      setRequestProperty("Accept", "application/json")
      setRequestProperty("User-Agent", "PeakAudio-Android")
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) error("HTTP $code")
    return text
  }
}
