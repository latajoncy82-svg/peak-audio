package com.peakaudio.mobile.nativecore

import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.LibraryState
import com.peakaudio.mobile.model.MediaSourceInfo
import com.peakaudio.mobile.model.ResolvedTrackMeta
import com.peakaudio.mobile.model.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

object RustCoreBridge {
  init {
    System.loadLibrary("peak_audio_core")
  }

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  external fun nativeCoreVersion(): String
  external fun extractTikTokUrl(rawInput: String): String
  external fun extractMediaSource(rawInput: String): String
  external fun parseTikWmJson(jsonInput: String): String
  external fun parseTikTokHtml(htmlInput: String): String
  external fun parseYouTubePlayerJson(jsonInput: String): String
  external fun parseInstagramJson(jsonInput: String): String
  external fun parseInstagramHtml(htmlInput: String): String
  external fun sniffAudioFile(pathInput: String): String
  external fun computeWaveform(pathInput: String, bars: Int): String
  external fun storeCommand(dbPath: String, commandJson: String): String

  fun extractMediaSourceResult(rawInput: String): Result<MediaSourceInfo> {
    return decodeEnvelope(extractMediaSource(rawInput))
  }

  fun parseTikWmResult(rawJson: String): Result<ResolvedTrackMeta> {
    return decodeEnvelope(parseTikWmJson(rawJson))
  }

  fun parseTikTokHtmlResult(rawHtml: String): Result<ResolvedTrackMeta> {
    return decodeEnvelope(parseTikTokHtml(rawHtml))
  }

  fun parseYouTubePlayerResult(rawJson: String): Result<ResolvedTrackMeta> {
    return decodeEnvelope(parseYouTubePlayerJson(rawJson))
  }

  fun parseInstagramJsonResult(rawJson: String): Result<ResolvedTrackMeta> {
    return decodeEnvelope(parseInstagramJson(rawJson))
  }

  fun parseInstagramHtmlResult(rawHtml: String): Result<ResolvedTrackMeta> {
    return decodeEnvelope(parseInstagramHtml(rawHtml))
  }

  fun computeWaveformList(path: String, bars: Int = 64): List<Float> {
    return runCatching {
      json.decodeFromString<List<Float>>(computeWaveform(path, bars))
    }.getOrElse { List(bars) { 0.35f } }
  }

  fun loadState(dbPath: String): LibraryState {
    val cmd = buildJsonObject { put("op", "load_state") }.toString()
    return decodeEnvelope<LibraryState>(storeCommand(dbPath, cmd)).getOrElse { LibraryState() }
  }

  fun upsertTrack(dbPath: String, track: Track, playlistId: String? = null): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "upsert_track")
      put("track", json.encodeToJsonElement(track))
      if (!playlistId.isNullOrBlank()) {
        put("playlist_id", playlistId)
      }
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun renameTrack(dbPath: String, trackId: String, title: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "rename_track")
      put("track_id", trackId)
      put("title", title)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun updateTrackCover(
    dbPath: String,
    trackId: String,
    coverPath: String,
    coverFrameMs: Long?,
  ): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "update_track_cover")
      put("track_id", trackId)
      put("cover_path", coverPath)
      if (coverFrameMs != null) {
        put("cover_frame_ms", coverFrameMs)
      }
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun clearTrackVideo(dbPath: String, trackId: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "clear_track_video")
      put("track_id", trackId)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun deleteTrack(dbPath: String, trackId: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "delete_track")
      put("track_id", trackId)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun createPlaylist(
    dbPath: String,
    id: String,
    name: String,
    accentHex: String,
    createdAtMs: Long,
  ): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "create_playlist")
      put("id", id)
      put("name", name)
      put("accent_hex", accentHex)
      put("created_at_ms", createdAtMs)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun renamePlaylist(dbPath: String, playlistId: String, name: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "rename_playlist")
      put("playlist_id", playlistId)
      put("name", name)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun deletePlaylist(dbPath: String, playlistId: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "delete_playlist")
      put("playlist_id", playlistId)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun addTrackToPlaylist(dbPath: String, playlistId: String, trackId: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "add_track_to_playlist")
      put("playlist_id", playlistId)
      put("track_id", trackId)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun removeTrackFromPlaylist(dbPath: String, playlistId: String, trackId: String): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "remove_track_from_playlist")
      put("playlist_id", playlistId)
      put("track_id", trackId)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun moveTrackInPlaylist(
    dbPath: String,
    playlistId: String,
    fromIndex: Int,
    toIndex: Int,
  ): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "move_track_in_playlist")
      put("playlist_id", playlistId)
      put("from_index", fromIndex)
      put("to_index", toIndex)
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  fun searchTracks(dbPath: String, query: String): List<Track> {
    val cmd = buildJsonObject {
      put("op", "search_tracks")
      put("query", query)
    }.toString()
    return decodeEnvelope<List<Track>>(storeCommand(dbPath, cmd)).getOrElse { emptyList() }
  }

  fun updateSettings(dbPath: String, settings: AppSettings): Result<LibraryState> {
    val cmd = buildJsonObject {
      put("op", "update_settings")
      put("settings", json.encodeToJsonElement(settings))
    }.toString()
    return decodeEnvelope(storeCommand(dbPath, cmd))
  }

  private inline fun <reified T> decodeEnvelope(envelopeJson: String): Result<T> {
    return runCatching {
      val root = json.parseToJsonElement(envelopeJson) as? JsonObject
        ?: error("Invalid envelope")
      val ok = root["ok"]?.jsonPrimitive?.booleanOrNull == true
      if (!ok) {
        val err = root["error"]?.jsonPrimitive?.content ?: "Unknown native core error"
        error(err)
      }
      val data: JsonElement = root["data"] ?: JsonArray(emptyList())
      json.decodeFromJsonElement<T>(data)
    }
  }
}
