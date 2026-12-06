package com.peakaudio.mobile.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackUiState(
  val currentTrackId: String? = null,
  val queueTrackIds: List<String> = emptyList(),
  val isPlaying: Boolean = false,
  val positionMs: Long = 0L,
  val durationMs: Long = 0L,
  val repeatMode: RepeatUiMode = RepeatUiMode.ONE,
  val shuffleEnabled: Boolean = false,
  val playbackSpeed: Float = 1.0f,
  val sleepTimerRemainingSec: Int? = null,
)

class PlayerController(context: Context) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val _uiState = MutableStateFlow(PlaybackUiState())
  val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

  private var controllerFuture: ListenableFuture<MediaController>? = null
  private var controller: MediaController? = null
  private var pendingAction: ((MediaController) -> Unit)? = null
  private var positionTickerJob: Job? = null
  private var sleepTimerJob: Job? = null

  private val listener = object : Player.Listener {
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      syncFromPlayer()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
      syncFromPlayer()
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
      syncFromPlayer()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
      syncFromPlayer()
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
      syncFromPlayer()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
      syncFromPlayer()
    }
  }

  init {
    connect()
  }

  private fun connect() {
    val sessionToken = SessionToken(
      appContext,
      ComponentName(appContext, PeakAudioPlaybackService::class.java),
    )
    val future = MediaController.Builder(appContext, sessionToken).buildAsync()
    controllerFuture = future
    future.addListener(
      {
        runCatching {
          val mc = future.get()
          controller = mc
          mc.addListener(listener)
          syncFromPlayer()
          pendingAction?.invoke(mc)
          pendingAction = null
          startPositionTicker()
        }
      },
      ContextCompat.getMainExecutor(appContext),
    )
  }

  private fun withController(action: (MediaController) -> Unit) {
    val mc = controller
    if (mc != null && mc.isConnected) {
      action(mc)
    } else {
      pendingAction = action
      if (controllerFuture == null) connect()
    }
  }

  private fun startPositionTicker() {
    positionTickerJob?.cancel()
    positionTickerJob = scope.launch {
      while (true) {
        val mc = controller
        if (mc != null && mc.isConnected) {
          val pos = mc.currentPosition.coerceAtLeast(0L)
          val dur = mc.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
          if (pos != _uiState.value.positionMs || dur != _uiState.value.durationMs) {
            _uiState.update { it.copy(positionMs = pos, durationMs = dur) }
          }
        }
        delay(250L)
      }
    }
  }

  private fun syncFromPlayer() {
    val mc = controller ?: return
    val currentId = mc.currentMediaItem?.mediaId
    val queueIds = (0 until mc.mediaItemCount).map { mc.getMediaItemAt(it).mediaId }
    val repeatUi = when (mc.repeatMode) {
      Player.REPEAT_MODE_ONE -> RepeatUiMode.ONE
      Player.REPEAT_MODE_ALL -> RepeatUiMode.ALL
      else -> RepeatUiMode.OFF
    }
    val dur = mc.duration.takeIf { it > 0L } ?: _uiState.value.durationMs
    _uiState.update {
      it.copy(
        currentTrackId = currentId,
        queueTrackIds = queueIds,
        isPlaying = mc.isPlaying,
        positionMs = mc.currentPosition.coerceAtLeast(0L),
        durationMs = dur,
        repeatMode = repeatUi,
        shuffleEnabled = mc.shuffleModeEnabled,
        playbackSpeed = mc.playbackParameters.speed,
      )
    }
  }

  private fun trackToMediaItem(track: Track): MediaItem {
    val audioFile = File(track.audioPath)
    val metaBuilder = MediaMetadata.Builder()
      .setTitle(track.title)
      .setArtist(track.author)
      .setAlbumTitle("Peak Audio · Offline")

    track.coverPath?.let { cPath ->
      val coverFile = File(cPath)
      if (coverFile.exists()) {
        runCatching {
          val bytes = coverFile.readBytes()
          if (bytes.isNotEmpty()) {
            metaBuilder.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
          }
        }
      }
    }

    return MediaItem.Builder()
      .setMediaId(track.id)
      .setUri(Uri.fromFile(audioFile))
      .setMediaMetadata(metaBuilder.build())
      .build()
  }

  fun playQueue(
    tracks: List<Track>,
    startTrackId: String,
    repeatMode: RepeatUiMode? = null,
    speed: Float? = null,
  ) {
    val validTracks = tracks.filter { File(it.audioPath).exists() }
    if (validTracks.isEmpty()) return
    val startIdx = validTracks.indexOfFirst { it.id == startTrackId }.coerceAtLeast(0)
    val items = validTracks.map(::trackToMediaItem)

    withController { mc ->
      mc.setMediaItems(items, startIdx, 0L)
      if (repeatMode != null) {
        mc.repeatMode = toMedia3Repeat(repeatMode)
      }
      if (speed != null) {
        mc.setPlaybackSpeed(speed)
      }
      mc.prepare()
      mc.play()
      syncFromPlayer()
    }
  }

  fun togglePlayPause() {
    withController { mc ->
      if (mc.isPlaying) {
        mc.pause()
      } else {
        if (mc.playbackState == Player.STATE_ENDED) {
          mc.seekTo(0L)
        }
        mc.play()
      }
      syncFromPlayer()
    }
  }

  fun seekTo(positionMs: Long) {
    withController { mc ->
      mc.seekTo(positionMs.coerceAtLeast(0L))
      syncFromPlayer()
    }
  }

  fun skipNext() {
    withController { mc ->
      if (mc.hasNextMediaItem()) {
        mc.seekToNextMediaItem()
        mc.play()
      } else if (mc.mediaItemCount > 0) {
        mc.seekTo(0, 0L)
        mc.play()
      }
      syncFromPlayer()
    }
  }

  fun skipPrevious() {
    withController { mc ->
      if (mc.currentPosition > 3_500L) {
        mc.seekTo(0L)
      } else if (mc.hasPreviousMediaItem()) {
        mc.seekToPreviousMediaItem()
        mc.play()
      } else {
        mc.seekTo(0L)
      }
      syncFromPlayer()
    }
  }

  fun jumpToQueueIndex(index: Int) {
    withController { mc ->
      if (index in 0 until mc.mediaItemCount) {
        mc.seekTo(index, 0L)
        mc.play()
        syncFromPlayer()
      }
    }
  }

  fun setRepeatMode(mode: RepeatUiMode) {
    withController { mc ->
      mc.repeatMode = toMedia3Repeat(mode)
      syncFromPlayer()
    }
  }

  fun refreshTrackArtwork(track: Track) {
    withController { mc ->
      val idx = (0 until mc.mediaItemCount).firstOrNull {
        mc.getMediaItemAt(it).mediaId == track.id
      } ?: return@withController
      val updatedItem = trackToMediaItem(track)
      val wasPlaying = mc.isPlaying
      val pos = mc.currentPosition
      mc.replaceMediaItem(idx, updatedItem)
      if (idx == mc.currentMediaItemIndex) {
        mc.seekTo(idx, pos)
        if (wasPlaying) mc.play()
      }
      syncFromPlayer()
    }
  }

  fun cycleRepeatMode(): RepeatUiMode {
    val next = when (_uiState.value.repeatMode) {
      RepeatUiMode.ONE -> RepeatUiMode.ALL
      RepeatUiMode.ALL -> RepeatUiMode.OFF
      RepeatUiMode.OFF -> RepeatUiMode.ONE
    }
    setRepeatMode(next)
    return next
  }

  fun toggleShuffle() {
    withController { mc ->
      mc.shuffleModeEnabled = !mc.shuffleModeEnabled
      syncFromPlayer()
    }
  }

  fun setPlaybackSpeed(speed: Float) {
    withController { mc ->
      mc.setPlaybackSpeed(speed)
      syncFromPlayer()
    }
  }

  fun setSleepTimer(minutes: Int?) {
    sleepTimerJob?.cancel()
    if (minutes == null || minutes <= 0) {
      _uiState.update { it.copy(sleepTimerRemainingSec = null) }
      return
    }
    var remaining = minutes * 60
    _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
    sleepTimerJob = scope.launch {
      while (remaining > 0) {
        delay(1000L)
        remaining--
        _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
      }
      withController { mc -> mc.pause() }
      _uiState.update { it.copy(sleepTimerRemainingSec = null) }
    }
  }

  private fun toMedia3Repeat(mode: RepeatUiMode): Int = when (mode) {
    RepeatUiMode.ONE -> Player.REPEAT_MODE_ONE
    RepeatUiMode.ALL -> Player.REPEAT_MODE_ALL
    RepeatUiMode.OFF -> Player.REPEAT_MODE_OFF
  }

  fun release() {
    positionTickerJob?.cancel()
    sleepTimerJob?.cancel()
    controller?.removeListener(listener)
    controllerFuture?.let { MediaController.releaseFuture(it) }
    controller = null
    controllerFuture = null
  }
}
