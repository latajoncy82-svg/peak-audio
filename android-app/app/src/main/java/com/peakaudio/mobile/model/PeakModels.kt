package com.peakaudio.mobile.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Track(
  val id: String,
  @SerialName("tiktok_id") val tiktokId: String = "",
  val title: String,
  val author: String,
  @SerialName("source_url") val sourceUrl: String = "",
  @SerialName("audio_path") val audioPath: String,
  @SerialName("cover_path") val coverPath: String? = null,
  val format: String = "mp3",
  @SerialName("duration_ms") val durationMs: Long = 0L,
  @SerialName("file_size_bytes") val fileSizeBytes: Long = 0L,
  @SerialName("added_at_ms") val addedAtMs: Long = 0L,
  val waveform: List<Float> = emptyList(),
)

@Serializable
data class Playlist(
  val id: String,
  val name: String,
  @SerialName("accent_hex") val accentHex: String = "#38BDF8",
  @SerialName("track_ids") val trackIds: List<String> = emptyList(),
  @SerialName("created_at_ms") val createdAtMs: Long = 0L,
)

@Serializable
data class AppSettings(
  @SerialName("default_repeat_mode") val defaultRepeatMode: String = "ONE",
  @SerialName("default_download_mode") val defaultDownloadMode: String = "MUSIC",
  @SerialName("playback_speed") val playbackSpeed: Float = 1.0f,
)

@Serializable
data class LibraryState(
  val tracks: List<Track> = emptyList(),
  val playlists: List<Playlist> = emptyList(),
  val settings: AppSettings = AppSettings(),
)

@Serializable
data class ResolvedTrackMeta(
  val id: String,
  val title: String,
  val author: String,
  @SerialName("music_title") val musicTitle: String = "",
  @SerialName("music_author") val musicAuthor: String = "",
  @SerialName("duration_sec") val durationSec: Long = 0L,
  @SerialName("music_url") val musicUrl: String? = null,
  @SerialName("video_url") val videoUrl: String? = null,
  @SerialName("cover_url") val coverUrl: String? = null,
)

enum class DownloadMode(val key: String, val label: String) {
  MUSIC("MUSIC", "Muzyka (MP3)"),
  VIDEO_AUDIO("VIDEO_AUDIO", "Dźwięk z wideo (M4A)"),
}

enum class RepeatUiMode(val key: String, val label: String) {
  ONE("ONE", "W kółko: 1 utwór"),
  ALL("ALL", "W kółko: Lista"),
  OFF("OFF", "Powtarzanie wył."),
}
