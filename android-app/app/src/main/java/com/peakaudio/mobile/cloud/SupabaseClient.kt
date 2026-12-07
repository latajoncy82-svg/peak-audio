package com.peakaudio.mobile.cloud

import android.content.Context
import android.net.Uri
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.nativecore.RustCoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class CloudSession(
  val accessToken: String,
  val refreshToken: String,
  val userId: String,
  val email: String,
  val expiresAtMs: Long,
)

sealed class SignUpOutcome {
  data class SignedIn(val session: CloudSession) : SignUpOutcome()
  data class NeedsEmailConfirmation(val email: String) : SignUpOutcome()
}

data class SyncSummary(
  val uploaded: Int,
  val downloaded: Int,
  val playlistsSynced: Int,
)

object SupabaseClient {
  private const val PREFS_NAME = "peak_audio_cloud_auth"
  private const val KEY_ACCESS = "access_token"
  private const val KEY_REFRESH = "refresh_token"
  private const val KEY_USER_ID = "user_id"
  private const val KEY_EMAIL = "email"
  private const val KEY_EXPIRES_AT = "expires_at_ms"

  fun loadSession(context: Context): CloudSession? {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val access = prefs.getString(KEY_ACCESS, null)?.takeIf { it.isNotBlank() } ?: return null
    val refresh = prefs.getString(KEY_REFRESH, null)?.takeIf { it.isNotBlank() } ?: return null
    val userId = prefs.getString(KEY_USER_ID, null)?.takeIf { it.isNotBlank() } ?: return null
    val email = prefs.getString(KEY_EMAIL, null)?.takeIf { it.isNotBlank() } ?: ""
    val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
    return CloudSession(access, refresh, userId, email, expiresAt)
  }

  private fun saveSession(context: Context, session: CloudSession) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
      .putString(KEY_ACCESS, session.accessToken)
      .putString(KEY_REFRESH, session.refreshToken)
      .putString(KEY_USER_ID, session.userId)
      .putString(KEY_EMAIL, session.email)
      .putLong(KEY_EXPIRES_AT, session.expiresAtMs)
      .apply()
  }

  fun clearSession(context: Context) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
  }

  fun buildGoogleOAuthUrl(): String {
    val redirect = URLEncoder.encode(SupabaseConfig.REDIRECT_URI, "UTF-8")
    return "${SupabaseConfig.URL}/auth/v1/authorize?provider=google&redirect_to=$redirect"
  }

  suspend fun signInWithPassword(
    context: Context,
    email: String,
    password: String,
  ): Result<CloudSession> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanEmail = email.trim().lowercase()
      require(cleanEmail.contains("@")) { "Podaj prawidłowy adres Gmail." }
      require(password.length >= 6) { "Hasło musi mieć co najmniej 6 znaków." }

      val body = JSONObject()
        .put("email", cleanEmail)
        .put("password", password)
        .toString()
      val resp = httpJson(
        method = "POST",
        urlStr = "${SupabaseConfig.URL}/auth/v1/token?grant_type=password",
        jsonBody = body,
      )
      val session = parseAuthSession(resp, cleanEmail)
      saveSession(context, session)
      session
    }
  }

  suspend fun signUpWithEmail(
    context: Context,
    email: String,
    password: String,
  ): Result<SignUpOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanEmail = email.trim().lowercase()
      require(cleanEmail.contains("@")) { "Podaj prawidłowy adres Gmail." }
      require(password.length >= 6) { "Hasło musi mieć co najmniej 6 znaków." }

      val body = JSONObject()
        .put("email", cleanEmail)
        .put("password", password)
        .toString()
      val redirect = URLEncoder.encode("https://peaklabstudio.vercel.app/audio/", "UTF-8")
      val resp = httpJson(
        method = "POST",
        urlStr = "${SupabaseConfig.URL}/auth/v1/signup?redirect_to=$redirect",
        jsonBody = body,
      )
      val obj = JSONObject(resp)
      val access = obj.optString("access_token")
      if (access.isNotBlank()) {
        val session = parseAuthSession(resp, cleanEmail)
        saveSession(context, session)
        SignUpOutcome.SignedIn(session)
      } else {
        SignUpOutcome.NeedsEmailConfirmation(cleanEmail)
      }
    }
  }

  suspend fun sendEmailOtp(email: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanEmail = email.trim().lowercase()
      require(cleanEmail.contains("@")) { "Podaj prawidłowy adres Gmail." }
      val body = JSONObject()
        .put("email", cleanEmail)
        .put("create_user", true)
        .toString()
      httpJson(
        method = "POST",
        urlStr = "${SupabaseConfig.URL}/auth/v1/otp",
        jsonBody = body,
      )
      Unit
    }
  }

  suspend fun verifyEmailOtp(
    context: Context,
    email: String,
    code: String,
  ): Result<CloudSession> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanEmail = email.trim().lowercase()
      val cleanCode = code.trim()
      require(cleanEmail.contains("@")) { "Podaj adres Gmail." }
      require(cleanCode.isNotBlank()) { "Wpisz kod z maila." }

      val body = JSONObject()
        .put("email", cleanEmail)
        .put("token", cleanCode)
        .put("type", "email")
        .toString()
      val resp = httpJson(
        method = "POST",
        urlStr = "${SupabaseConfig.URL}/auth/v1/verify",
        jsonBody = body,
      )
      val session = parseAuthSession(resp, cleanEmail)
      saveSession(context, session)
      session
    }
  }

  suspend fun handleOAuthCallback(context: Context, uri: Uri): Result<CloudSession> =
    withContext(Dispatchers.IO) {
      runCatching {
        val fragment = uri.fragment.orEmpty()
        val params = linkedMapOf<String, String>()
        for (part in fragment.split('&')) {
          val eq = part.indexOf('=')
          if (eq > 0) {
            params[part.substring(0, eq)] = Uri.decode(part.substring(eq + 1))
          }
        }
        uri.queryParameterNames.forEach { key ->
          uri.getQueryParameter(key)?.let { params[key] = it }
        }

        val errDesc = params["error_description"] ?: params["error"]
        if (!errDesc.isNullOrBlank()) {
          error(errDesc)
        }

        val accessToken = params["access_token"]?.takeIf { it.isNotBlank() }
          ?: error("Brak tokenu sesji w odpowiedzi Google OAuth.")
        val refreshToken = params["refresh_token"].orEmpty()
        val expiresIn = params["expires_in"]?.toLongOrNull() ?: 3600L

        val userResp = httpJson(
          method = "GET",
          urlStr = "${SupabaseConfig.URL}/auth/v1/user",
          accessToken = accessToken,
        )
        val userObj = JSONObject(userResp)
        val userId = userObj.optString("id").takeIf { it.isNotBlank() }
          ?: error("Nie udało się pobrać ID użytkownika.")
        val email = userObj.optString("email", "")
        val session = CloudSession(
          accessToken = accessToken,
          refreshToken = refreshToken,
          userId = userId,
          email = email,
          expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
        )
        saveSession(context, session)
        session
      }
    }

  suspend fun signOut(context: Context) = withContext(Dispatchers.IO) {
    val current = loadSession(context)
    if (current != null) {
      runCatching {
        httpJson(
          method = "POST",
          urlStr = "${SupabaseConfig.URL}/auth/v1/logout",
          jsonBody = "{}",
          accessToken = current.accessToken,
        )
      }
    }
    clearSession(context)
  }

  private suspend fun ensureFreshSession(context: Context): CloudSession {
    val current = loadSession(context) ?: error("Nie jesteś zalogowany.")
    if (System.currentTimeMillis() + 60_000L < current.expiresAtMs || current.refreshToken.isBlank()) {
      return current
    }
    val body = JSONObject().put("refresh_token", current.refreshToken).toString()
    val refreshed = runCatching {
      val resp = httpJson(
        method = "POST",
        urlStr = "${SupabaseConfig.URL}/auth/v1/token?grant_type=refresh_token",
        jsonBody = body,
      )
      val next = parseAuthSession(resp, current.email)
      saveSession(context, next)
      next
    }
    return refreshed.getOrElse {
      clearSession(context)
      error("Sesja wygasła — zaloguj się ponownie.")
    }
  }

  suspend fun syncAll(
    context: Context,
    dbPath: String,
    onStage: (String) -> Unit,
  ): Result<SyncSummary> = withContext(Dispatchers.IO) {
    runCatching {
      val session = ensureFreshSession(context)
      val uid = session.userId

      onStage("Pobieram listę utworów z chmury…")
      val localState = RustCoreBridge.loadState(dbPath)
      val remoteTracksArr = JSONArray(
        httpJson(
          method = "GET",
          urlStr = "${SupabaseConfig.URL}/rest/v1/tracks?select=*&order=added_at_ms.desc",
          accessToken = session.accessToken,
        ),
      )
      val remotePlaylistsArr = JSONArray(
        httpJson(
          method = "GET",
          urlStr = "${SupabaseConfig.URL}/rest/v1/playlists?select=*",
          accessToken = session.accessToken,
        ),
      )

      val remoteTracksById = linkedMapOf<String, JSONObject>()
      for (i in 0 until remoteTracksArr.length()) {
        val row = remoteTracksArr.optJSONObject(i) ?: continue
        val id = row.optString("id")
        if (id.isNotBlank()) remoteTracksById[id] = row
      }

      var uploadedCount = 0
      var downloadedCount = 0

      // 1) Upload local tracks that are missing on remote (or missing storage object)
      val toUpload = localState.tracks.filter { t ->
        val remote = remoteTracksById[t.id]
        remote == null || remote.optString("audio_storage_path").isNullOrBlank()
      }
      for ((idx, track) in toUpload.withIndex()) {
        val audioFile = File(track.audioPath)
        if (!audioFile.exists()) continue
        onStage("Wysyłam do chmury (${idx + 1}/${toUpload.size}): ${track.title.take(26)}…")

        val ext = track.format.ifBlank { "mp3" }.lowercase()
        val audioObjectPath = "$uid/audio/${track.id}.$ext"
        uploadStorageFile(
          session = session,
          objectPath = audioObjectPath,
          file = audioFile,
          contentType = mimeForFormat(ext),
        )

        var coverObjectPath: String? = null
        val coverFile = track.coverPath?.let(::File)?.takeIf { it.exists() }
        if (coverFile != null) {
          val cPath = "$uid/covers/${track.id}.jpg"
          if (runCatching { uploadStorageFile(session, cPath, coverFile, "image/jpeg") }.isSuccess) {
            coverObjectPath = cPath
          }
        }

        val rowJson = JSONObject()
          .put("id", track.id)
          .put("user_id", uid)
          .put("tiktok_id", track.tiktokId)
          .put("platform", track.platform)
          .put("title", track.title)
          .put("author", track.author)
          .put("source_url", track.sourceUrl)
          .put("format", ext)
          .put("duration_ms", track.durationMs)
          .put("file_size_bytes", audioFile.length())
          .put("added_at_ms", track.addedAtMs)
          .put("waveform", JSONArray(track.waveform.map { it.toDouble() }))
          .put("audio_storage_path", audioObjectPath)
          .put("cover_storage_path", coverObjectPath ?: JSONObject.NULL)
          .toString()

        httpJson(
          method = "POST",
          urlStr = "${SupabaseConfig.URL}/rest/v1/tracks?on_conflict=user_id,id",
          jsonBody = rowJson,
          accessToken = session.accessToken,
          extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
        )
        uploadedCount++
      }

      // 2) Download remote tracks missing locally (e.g. uploaded from PC)
      val localById = localState.tracks.associateBy { it.id }
      val audioDir = File(context.filesDir, "audio").apply { mkdirs() }
      val coversDir = File(context.filesDir, "covers").apply { mkdirs() }

      val remoteMissing = remoteTracksById.values.filter { row ->
        val id = row.optString("id")
        val existing = localById[id]
        val storagePath = row.optString("audio_storage_path")
        storagePath.isNotBlank() && (existing == null || !File(existing.audioPath).exists())
      }

      for ((idx, row) in remoteMissing.withIndex()) {
        val id = row.optString("id")
        val title = row.optString("title", "Peak Audio Track")
        onStage("Pobieram z chmury (${idx + 1}/${remoteMissing.size}): ${title.take(26)}…")

        val format = row.optString("format", "mp3").ifBlank { "mp3" }.lowercase()
        val audioStoragePath = row.optString("audio_storage_path")
        val audioDest = File(audioDir, "$id.$format")
        downloadStorageFile(session, audioStoragePath, audioDest)

        var localCoverPath: String? = null
        val coverStoragePath = row.optString("cover_storage_path").takeIf { it.isNotBlank() && it != "null" }
        if (coverStoragePath != null) {
          val coverDest = File(coversDir, "$id.jpg")
          if (runCatching { downloadStorageFile(session, coverStoragePath, coverDest) }.isSuccess &&
            coverDest.length() > 256L
          ) {
            localCoverPath = coverDest.absolutePath
          } else {
            coverDest.delete()
          }
        }

        val remoteWave = mutableListOf<Float>()
        val wArr = row.optJSONArray("waveform")
        if (wArr != null) {
          for (wi in 0 until wArr.length()) {
            remoteWave.add(wArr.optDouble(wi, 0.35).toFloat())
          }
        }
        val waveform = if (remoteWave.isEmpty()) {
          RustCoreBridge.computeWaveformList(audioDest.absolutePath, 64)
        } else {
          remoteWave
        }

        val track = Track(
          id = id,
          tiktokId = row.optString("tiktok_id", ""),
          platform = row.optString("platform", "tiktok"),
          title = title,
          author = row.optString("author", ""),
          sourceUrl = row.optString("source_url", ""),
          audioPath = audioDest.absolutePath,
          videoPath = null,
          coverPath = localCoverPath,
          format = format,
          durationMs = row.optLong("duration_ms", 0L),
          fileSizeBytes = audioDest.length(),
          addedAtMs = row.optLong("added_at_ms", System.currentTimeMillis()),
          waveform = waveform,
        )
        RustCoreBridge.upsertTrack(dbPath, track, null).getOrThrow()
        downloadedCount++
      }

      // 3) Sync playlists bidirectionally
      onStage("Synchronizuję playlisty…")
      val updatedLocal = RustCoreBridge.loadState(dbPath)
      val remotePlaylistsById = linkedMapOf<String, JSONObject>()
      for (i in 0 until remotePlaylistsArr.length()) {
        val pl = remotePlaylistsArr.optJSONObject(i) ?: continue
        val pid = pl.optString("id")
        if (pid.isNotBlank()) remotePlaylistsById[pid] = pl
      }
      val localPlaylistsById = updatedLocal.playlists.associateBy { it.id }

      var playlistsSynced = 0
      // Pull remote playlists & union track IDs locally
      for ((pid, rPl) in remotePlaylistsById) {
        val lPl = localPlaylistsById[pid]
        val rIds = mutableListOf<String>()
        val arr = rPl.optJSONArray("track_ids")
        if (arr != null) {
          for (ti in 0 until arr.length()) {
            val tid = arr.optString(ti)
            if (tid.isNotBlank()) rIds.add(tid)
          }
        }
        if (lPl == null) {
          RustCoreBridge.createPlaylist(
            dbPath = dbPath,
            id = pid,
            name = rPl.optString("name", "Playlista"),
            accentHex = rPl.optString("accent_hex", "#38BDF8"),
            createdAtMs = rPl.optLong("created_at_ms", System.currentTimeMillis()),
          )
          for (tid in rIds) {
            RustCoreBridge.addTrackToPlaylist(dbPath, pid, tid)
          }
          playlistsSynced++
        } else {
          for (tid in rIds) {
            if (!lPl.trackIds.contains(tid)) {
              RustCoreBridge.addTrackToPlaylist(dbPath, pid, tid)
              playlistsSynced++
            }
          }
        }
      }

      // Push merged local playlists back to Supabase
      val finalLocal = RustCoreBridge.loadState(dbPath)
      for (lPl in finalLocal.playlists) {
        val plJson = JSONObject()
          .put("id", lPl.id)
          .put("user_id", uid)
          .put("name", lPl.name)
          .put("accent_hex", lPl.accentHex)
          .put("track_ids", JSONArray(lPl.trackIds))
          .put("created_at_ms", lPl.createdAtMs)
          .toString()
        httpJson(
          method = "POST",
          urlStr = "${SupabaseConfig.URL}/rest/v1/playlists?on_conflict=user_id,id",
          jsonBody = plJson,
          accessToken = session.accessToken,
          extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
        )
        playlistsSynced++
      }

      SyncSummary(uploadedCount, downloadedCount, playlistsSynced)
    }
  }

  suspend fun deleteTrackFromCloud(context: Context, trackId: String, format: String) =
    withContext(Dispatchers.IO) {
      val session = runCatching { ensureFreshSession(context) }.getOrNull() ?: return@withContext
      val uid = session.userId
      runCatching {
        val encId = URLEncoder.encode(trackId, "UTF-8")
        httpJson(
          method = "DELETE",
          urlStr = "${SupabaseConfig.URL}/rest/v1/tracks?id=eq.$encId",
          accessToken = session.accessToken,
        )
      }
      runCatching { deleteStorageObject(session, "$uid/audio/$trackId.${format.ifBlank { "mp3" }}") }
      runCatching { deleteStorageObject(session, "$uid/covers/$trackId.jpg") }
    }

  suspend fun deletePlaylistFromCloud(context: Context, playlistId: String) =
    withContext(Dispatchers.IO) {
      val session = runCatching { ensureFreshSession(context) }.getOrNull() ?: return@withContext
      runCatching {
        val encId = URLEncoder.encode(playlistId, "UTF-8")
        httpJson(
          method = "DELETE",
          urlStr = "${SupabaseConfig.URL}/rest/v1/playlists?id=eq.$encId",
          accessToken = session.accessToken,
        )
      }
    }

  private fun parseAuthSession(respJson: String, fallbackEmail: String): CloudSession {
    val obj = JSONObject(respJson)
    val access = obj.optString("access_token").takeIf { it.isNotBlank() }
      ?: error("Brak access_token w odpowiedzi Supabase.")
    val refresh = obj.optString("refresh_token")
    val expiresIn = obj.optLong("expires_in", 3600L)
    val userObj = obj.optJSONObject("user")
    val userId = userObj?.optString("id")?.takeIf { it.isNotBlank() }
      ?: error("Brak user.id w odpowiedzi Supabase.")
    val email = userObj.optString("email", fallbackEmail).ifBlank { fallbackEmail }
    return CloudSession(
      accessToken = access,
      refreshToken = refresh,
      userId = userId,
      email = email,
      expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
    )
  }

  private fun mimeForFormat(ext: String): String = when (ext.lowercase()) {
    "m4a", "aac" -> "audio/mp4"
    "ogg" -> "audio/ogg"
    "wav" -> "audio/wav"
    "flac" -> "audio/flac"
    "webm" -> "audio/webm"
    "mp4" -> "video/mp4"
    else -> "audio/mpeg"
  }

  private fun uploadStorageFile(
    session: CloudSession,
    objectPath: String,
    file: File,
    contentType: String,
  ) {
    val urlStr = "${SupabaseConfig.URL}/storage/v1/object/${SupabaseConfig.BUCKET}/$objectPath"
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "POST"
      doOutput = true
      connectTimeout = 15_000
      readTimeout = 60_000
      setRequestProperty("apikey", SupabaseConfig.PUBLISHABLE_KEY)
      setRequestProperty("Authorization", "Bearer ${session.accessToken}")
      setRequestProperty("Content-Type", contentType)
      setRequestProperty("x-upsert", "true")
    }
    FileInputStream(file).use { input ->
      conn.outputStream.use { output ->
        input.copyTo(output, bufferSize = 32 * 1024)
      }
    }
    val code = conn.responseCode
    val err = if (code !in 200..299) conn.errorStream?.bufferedReader()?.use { it.readText() } else null
    conn.disconnect()
    if (code !in 200..299) {
      error(parseSupabaseError(err, "Błąd wysyłania pliku ($code)"))
    }
  }

  private fun downloadStorageFile(
    session: CloudSession,
    objectPath: String,
    dest: File,
  ) {
    val urlStr = "${SupabaseConfig.URL}/storage/v1/object/authenticated/${SupabaseConfig.BUCKET}/$objectPath"
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 15_000
      readTimeout = 60_000
      setRequestProperty("apikey", SupabaseConfig.PUBLISHABLE_KEY)
      setRequestProperty("Authorization", "Bearer ${session.accessToken}")
    }
    val code = conn.responseCode
    if (code !in 200..299) {
      val err = conn.errorStream?.bufferedReader()?.use { it.readText() }
      conn.disconnect()
      error(parseSupabaseError(err, "Błąd pobierania z chmury ($code)"))
    }
    dest.parentFile?.mkdirs()
    val tmp = File(dest.parentFile, "${dest.name}.tmp")
    conn.inputStream.use { input ->
      FileOutputStream(tmp).use { output ->
        input.copyTo(output, bufferSize = 32 * 1024)
      }
    }
    conn.disconnect()
    if (dest.exists()) dest.delete()
    check(tmp.renameTo(dest)) { "Nie udało się zapisać pobranego pliku." }
  }

  private fun deleteStorageObject(session: CloudSession, objectPath: String) {
    val urlStr = "${SupabaseConfig.URL}/storage/v1/object/${SupabaseConfig.BUCKET}/$objectPath"
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = "DELETE"
      connectTimeout = 10_000
      readTimeout = 15_000
      setRequestProperty("apikey", SupabaseConfig.PUBLISHABLE_KEY)
      setRequestProperty("Authorization", "Bearer ${session.accessToken}")
    }
    conn.responseCode
    conn.disconnect()
  }

  private fun httpJson(
    method: String,
    urlStr: String,
    jsonBody: String? = null,
    accessToken: String? = null,
    extraHeaders: Map<String, String> = emptyMap(),
  ): String {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      requestMethod = method
      connectTimeout = 12_000
      readTimeout = 20_000
      setRequestProperty("apikey", SupabaseConfig.PUBLISHABLE_KEY)
      setRequestProperty("Content-Type", "application/json")
      setRequestProperty("Accept", "application/json")
      if (!accessToken.isNullOrBlank()) {
        setRequestProperty("Authorization", "Bearer $accessToken")
      }
      extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
      if (jsonBody != null) {
        doOutput = true
      }
    }
    if (jsonBody != null) {
      conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
    conn.disconnect()
    if (code !in 200..299) {
      error(parseSupabaseError(text, "HTTP $code"))
    }
    return text
  }

  private fun parseSupabaseError(raw: String?, fallback: String): String {
    if (raw.isNullOrBlank()) return fallback
    val extracted = runCatching {
      val obj = JSONObject(raw)
      obj.optString("msg")
        .ifBlank { obj.optString("error_description") }
        .ifBlank { obj.optString("message") }
        .ifBlank { obj.optString("error") }
        .ifBlank { fallback }
    }.getOrElse { fallback }
    val lower = extracted.lowercase()
    return when {
      lower.contains("invalid login credentials") ->
        "Nieprawidłowy adres Gmail lub hasło. Możesz też użyć jednorazowego kodu OTP na Gmail."
      lower.contains("email not confirmed") ->
        "Konto Gmail wymaga potwierdzenia — kliknij link z wiadomości na Gmailu (sprawdź też Spam) albo zaloguj się kodem OTP."
      lower.contains("user already registered") ->
        "Ten adres Gmail ma już konto w Peak Audio — kliknij „Zaloguj się” lub użyj kodu OTP."
      lower.contains("password should be at least") ->
        "Hasło musi mieć co najmniej 6 znaków."
      lower.contains("rate limit") || lower.contains("too many requests") || lower.contains("security purposes") ->
        "Zbyt wiele prób z rzędu. Odczekaj minutę i spróbuj ponownie (sprawdź też folder Spam)."
      else -> extracted
    }
  }
}
