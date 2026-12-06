package com.peakaudio.mobile.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.peakaudio.mobile.MainActivity
import com.peakaudio.mobile.nativecore.RustCoreBridge
import com.peakaudio.mobile.widget.PeakWidgetActions
import com.peakaudio.mobile.widget.PeakWidgetUpdater
import java.io.File

class PeakAudioPlaybackService : MediaSessionService() {
  private var mediaSession: MediaSession? = null

  private val widgetSyncListener = object : Player.Listener {
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      pushWidgetSnapshot()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
      pushWidgetSnapshot()
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
      pushWidgetSnapshot()
    }
  }

  override fun onCreate() {
    super.onCreate()
    val audioAttributes = AudioAttributes.Builder()
      .setUsage(C.USAGE_MEDIA)
      .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
      .build()

    val player = ExoPlayer.Builder(this)
      .setAudioAttributes(audioAttributes, true)
      .setHandleAudioBecomingNoisy(true)
      .setWakeMode(C.WAKE_MODE_LOCAL)
      .build()
      .apply {
        repeatMode = Player.REPEAT_MODE_ONE
        addListener(widgetSyncListener)
      }

    val openAppIntent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val sessionActivityPendingIntent = PendingIntent.getActivity(
      this,
      0,
      openAppIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    mediaSession = MediaSession.Builder(this, player)
      .setSessionActivity(sessionActivityPendingIntent)
      .build()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val action = intent?.action
    val player = mediaSession?.player
    if (player != null && action != null) {
      when (action) {
        PeakWidgetActions.ACTION_PLAY_PAUSE -> {
          if (player.mediaItemCount == 0) {
            loadOfflineQueueIntoPlayer(player)
          }
          if (player.mediaItemCount > 0) {
            if (player.isPlaying) {
              player.pause()
            } else {
              if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
              player.prepare()
              player.play()
            }
          }
          pushWidgetSnapshot()
        }

        PeakWidgetActions.ACTION_NEXT -> {
          if (player.mediaItemCount == 0) loadOfflineQueueIntoPlayer(player)
          if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
          } else if (player.mediaItemCount > 0) {
            player.seekTo(0, 0L)
            player.play()
          }
          pushWidgetSnapshot()
        }

        PeakWidgetActions.ACTION_PREV -> {
          if (player.mediaItemCount == 0) loadOfflineQueueIntoPlayer(player)
          if (player.currentPosition > 3500L) {
            player.seekTo(0L)
          } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.play()
          } else if (player.mediaItemCount > 0) {
            player.seekTo(0L)
          }
          pushWidgetSnapshot()
        }

        PeakWidgetActions.ACTION_CYCLE_REPEAT -> {
          player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ONE
          }
          pushWidgetSnapshot()
        }
      }
    }
    return super.onStartCommand(intent, flags, startId)
  }

  private fun loadOfflineQueueIntoPlayer(player: Player) {
    val dbFile = File(filesDir, "peak_audio_db.json")
    if (!dbFile.exists()) return
    val state = runCatching { RustCoreBridge.loadState(dbFile.absolutePath) }.getOrNull() ?: return
    val valid = state.tracks.filter { File(it.audioPath).exists() }
    if (valid.isEmpty()) return

    val items = valid.map { track ->
      val meta = MediaMetadata.Builder()
        .setTitle(track.title)
        .setArtist(track.author)
        .setAlbumTitle("Peak Audio · Offline")
      track.coverPath?.let { cPath ->
        val f = File(cPath)
        if (f.exists()) {
          runCatching {
            val bytes = f.readBytes()
            if (bytes.isNotEmpty()) meta.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
          }
        }
      }
      MediaItem.Builder()
        .setMediaId(track.id)
        .setUri(Uri.fromFile(File(track.audioPath)))
        .setMediaMetadata(meta.build())
        .build()
    }
    val preferredId = getSharedPreferences("peak_widget_state", MODE_PRIVATE).getString("track_id", null)
    val startIdx = valid.indexOfFirst { it.id == preferredId }.coerceAtLeast(0)
    player.setMediaItems(items, startIdx, 0L)
    player.repeatMode = when (state.settings.defaultRepeatMode) {
      "ALL" -> Player.REPEAT_MODE_ALL
      "OFF" -> Player.REPEAT_MODE_OFF
      else -> Player.REPEAT_MODE_ONE
    }
    player.prepare()
  }

  private fun pushWidgetSnapshot() {
    val player = mediaSession?.player ?: return
    val currentId = player.currentMediaItem?.mediaId
    val dbFile = File(filesDir, "peak_audio_db.json")
    val track = if (currentId != null && dbFile.exists()) {
      runCatching {
        RustCoreBridge.loadState(dbFile.absolutePath).tracks.firstOrNull { it.id == currentId }
      }.getOrNull()
    } else null

    val repeatKey = when (player.repeatMode) {
      Player.REPEAT_MODE_ALL -> "ALL"
      Player.REPEAT_MODE_OFF -> "OFF"
      else -> "ONE"
    }

    val title = track?.title
      ?: player.currentMediaItem?.mediaMetadata?.title?.toString()
      ?: "Peak Audio Offline"
    val author = track?.author
      ?: player.currentMediaItem?.mediaMetadata?.artist?.toString()
      ?: "Odtwarzanie w tle"

    PeakWidgetUpdater.saveAndUpdateAll(
      context = this,
      trackId = currentId,
      title = title,
      author = author,
      coverPath = track?.coverPath,
      isPlaying = player.isPlaying,
      repeatMode = repeatKey,
      platform = track?.platform ?: "tiktok",
    )
  }

  override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
    return mediaSession
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    val player = mediaSession?.player
    if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
      stopSelf()
    }
  }

  override fun onDestroy() {
    mediaSession?.run {
      player.removeListener(widgetSyncListener)
      player.release()
      release()
      mediaSession = null
    }
    super.onDestroy()
  }
}
