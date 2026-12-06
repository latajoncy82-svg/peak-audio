package com.peakaudio.mobile.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.player.PlaybackUiState
import com.peakaudio.mobile.ui.components.AnimatedEqualizerIcon
import com.peakaudio.mobile.ui.components.CoverFramePickerDialog
import com.peakaudio.mobile.ui.components.PlatformBadge
import com.peakaudio.mobile.ui.components.TrackCoverArt
import com.peakaudio.mobile.ui.components.WaveformSeekBar
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.ui.theme.PeakColors
import java.io.File
import kotlin.math.abs

@Composable
fun MiniPlayerBar(
  track: Track,
  playback: PlaybackUiState,
  onExpand: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onCycleRepeat: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val totalMs = playback.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(1L)
  val progressFrac = (playback.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

  Surface(
    shape = RoundedCornerShape(18.dp),
    color = PeakColors.ElevatedGlass,
    border = BorderStroke(1.dp, PeakColors.AlpineCyan.copy(alpha = 0.55f)),
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp)
      .clickable(onClick = onExpand),
  ) {
    Column {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TrackCoverArt(coverPath = track.coverPath, size = 44.dp, cornerRadius = 10.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (playback.isPlaying) {
              AnimatedEqualizerIcon(isPlaying = true)
            }
            Text(
              text = track.title,
              color = PeakColors.TextPrimary,
              fontWeight = FontWeight.SemiBold,
              fontSize = 14.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = "${track.author} · ${playback.repeatMode.label}",
            color = PeakColors.AlpineCyan,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = onCycleRepeat) {
          Icon(
            imageVector = if (playback.repeatMode == RepeatUiMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            contentDescription = "Zmień tryb zapętlania",
            tint = if (playback.repeatMode == RepeatUiMode.OFF) PeakColors.TextMuted else PeakColors.AlpineCyan,
          )
        }
        IconButton(
          onClick = onTogglePlayPause,
          modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(PeakColors.AlpineCyan),
        ) {
          Icon(
            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = "Odtwarzaj / Pauza",
            tint = PeakColors.Obsidian,
          )
        }
      }
      LinearProgressIndicator(
        progress = { progressFrac },
        color = PeakColors.AlpineCyan,
        trackColor = PeakColors.SummitGlass,
        modifier = Modifier
          .fillMaxWidth()
          .height(2.5.dp),
      )
    }
  }
}

@Composable
fun NowPlayingSheet(
  track: Track,
  playback: PlaybackUiState,
  allTracks: List<Track>,
  playlists: List<Playlist>,
  visualMode: PlayerVisualMode,
  onSelectVisualMode: (PlayerVisualMode) -> Unit,
  onUpdateCoverFromFrame: (Track, Long) -> Unit,
  onClose: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onSeekTo: (Long) -> Unit,
  onNext: () -> Unit,
  onPrevious: () -> Unit,
  onCycleRepeat: () -> Unit,
  onToggleShuffle: () -> Unit,
  onSelectSpeed: (Float) -> Unit,
  onSetSleepTimer: (Int?) -> Unit,
  onAddToPlaylist: (String, String) -> Unit,
  onJumpToQueueIndex: (Int) -> Unit,
) {
  var showSleepDialog by remember { mutableStateOf(false) }
  var showQueueDialog by remember { mutableStateOf(false) }
  var showPlaylistDialog by remember { mutableStateOf(false) }
  var showCoverPicker by remember { mutableStateOf(false) }

  val hasEditVideo = remember(track.id, track.videoPath) {
    track.videoPath?.let { File(it).exists() } == true
  }
  val showFullEdit = hasEditVideo && visualMode == PlayerVisualMode.FULL_EDIT

  val totalMs = playback.durationMs.takeIf { it > 0L } ?: track.durationMs.coerceAtLeast(1L)
  val progressFrac = (playback.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(PeakColors.DeepSlate, PeakColors.Obsidian),
        ),
      )
      .statusBarsPadding()
      .verticalScroll(rememberScrollState())
      .padding(horizontal = 22.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      IconButton(onClick = onClose) {
        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Zwiń", tint = PeakColors.TextPrimary)
      }
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PlatformBadge(track.platform)
          Text("ODTWARZANIE OFFLINE", color = PeakColors.AlpineCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text("Tło i wygaszony ekran aktywne", color = PeakColors.TextSecondary, fontSize = 11.sp)
      }
      IconButton(onClick = { showQueueDialog = true }) {
        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Kolejka", tint = PeakColors.TextPrimary)
      }
    }

    if (hasEditVideo) {
      Spacer(Modifier.height(6.dp))
      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = visualMode == PlayerVisualMode.FULL_EDIT,
          onClick = { onSelectVisualMode(PlayerVisualMode.FULL_EDIT) },
          leadingIcon = { Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(15.dp)) },
          label = { Text("Cały edit", fontSize = 11.sp) },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.22f),
            selectedLabelColor = PeakColors.AlpineCyan,
            containerColor = PeakColors.SummitGlass,
            labelColor = PeakColors.TextSecondary,
          ),
        )
        FilterChip(
          selected = visualMode == PlayerVisualMode.COVER_ONLY,
          onClick = { onSelectVisualMode(PlayerVisualMode.COVER_ONLY) },
          leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(15.dp)) },
          label = { Text("Okładka", fontSize = 11.sp) },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.22f),
            selectedLabelColor = PeakColors.AlpineCyan,
            containerColor = PeakColors.SummitGlass,
            labelColor = PeakColors.TextSecondary,
          ),
        )
        FilterChip(
          selected = false,
          onClick = { showCoverPicker = true },
          label = { Text("Klatka okładki", fontSize = 11.sp) },
          colors = FilterChipDefaults.filterChipColors(
            containerColor = PeakColors.SummitGlass,
            labelColor = PeakColors.EmeraldOffline,
          ),
        )
      }
    }

    Spacer(Modifier.height(12.dp))
    Box(contentAlignment = Alignment.Center) {
      Box(
        modifier = Modifier
          .size(278.dp)
          .background(
            Brush.radialGradient(
              colors = listOf(
                PeakColors.AlpineCyan.copy(alpha = if (playback.isPlaying) 0.22f else 0.12f),
                PeakColors.SummitIndigo.copy(alpha = 0.08f),
                Color.Transparent,
              ),
            ),
          ),
      )
      if (showFullEdit && track.videoPath != null) {
        MutedEditVideoStage(
          videoPath = track.videoPath,
          isPlaying = playback.isPlaying,
          playbackSpeed = playback.playbackSpeed,
          audioPositionMs = playback.positionMs,
          modifier = Modifier.size(250.dp),
        )
      } else {
        TrackCoverArt(coverPath = track.coverPath, size = 236.dp, cornerRadius = 26.dp)
      }
    }
    Spacer(Modifier.height(18.dp))

    Text(
      text = track.title,
      color = PeakColors.TextPrimary,
      fontSize = 20.sp,
      fontWeight = FontWeight.ExtraBold,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(4.dp))
    Text(
      text = track.author,
      color = PeakColors.TextSecondary,
      fontSize = 13.sp,
      maxLines = 1,
    )

    Spacer(Modifier.height(16.dp))
    WaveformSeekBar(
      peaks = track.waveform,
      progressFraction = progressFrac,
      onSeekFraction = { frac -> onSeekTo((totalMs * frac).toLong()) },
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(formatDuration(playback.positionMs), color = PeakColors.TextSecondary, fontSize = 12.sp)
      Text(formatDuration(totalMs), color = PeakColors.TextSecondary, fontSize = 12.sp)
    }

    Spacer(Modifier.height(12.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onToggleShuffle) {
        Icon(
          Icons.Rounded.Shuffle,
          contentDescription = "Losowo",
          tint = if (playback.shuffleEnabled) PeakColors.AlpineCyan else PeakColors.TextMuted,
        )
      }
      IconButton(onClick = onPrevious) {
        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Poprzedni", tint = PeakColors.TextPrimary, modifier = Modifier.size(34.dp))
      }
      IconButton(
        onClick = onTogglePlayPause,
        modifier = Modifier
          .size(68.dp)
          .border(2.dp, PeakColors.AlpineCyan.copy(alpha = 0.35f), CircleShape)
          .padding(3.dp)
          .clip(CircleShape)
          .background(PeakColors.AlpineCyan),
      ) {
        Icon(
          imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
          contentDescription = "Odtwarzaj / Pauza",
          tint = PeakColors.Obsidian,
          modifier = Modifier.size(36.dp),
        )
      }
      IconButton(onClick = onNext) {
        Icon(Icons.Rounded.SkipNext, contentDescription = "Następny", tint = PeakColors.TextPrimary, modifier = Modifier.size(34.dp))
      }
      IconButton(onClick = onCycleRepeat) {
        Icon(
          imageVector = if (playback.repeatMode == RepeatUiMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
          contentDescription = "Zapętlanie",
          tint = if (playback.repeatMode == RepeatUiMode.OFF) PeakColors.TextMuted else PeakColors.AlpineCyan,
        )
      }
    }

    Spacer(Modifier.height(10.dp))
    Surface(
      shape = RoundedCornerShape(14.dp),
      color = PeakColors.SummitGlass,
      border = BorderStroke(1.dp, PeakColors.HairlineBorder),
      modifier = Modifier.clickable(onClick = onCycleRepeat),
    ) {
      Text(
        text = playback.repeatMode.label,
        color = PeakColors.AlpineCyan,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
      )
    }

    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(0.8f, 1.0f, 1.15f, 1.25f).forEach { spd ->
        FilterChip(
          selected = abs(playback.playbackSpeed - spd) < 0.03f,
          onClick = { onSelectSpeed(spd) },
          label = { Text("${spd}x", fontSize = 11.sp) },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
            selectedLabelColor = PeakColors.AlpineCyan,
            containerColor = PeakColors.DeepSlate,
            labelColor = PeakColors.TextSecondary,
          ),
        )
      }
    }

    Spacer(Modifier.height(14.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      TextButton(onClick = { showSleepDialog = true }) {
        Icon(Icons.Rounded.Timer, contentDescription = null, tint = PeakColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        val sleepText = playback.sleepTimerRemainingSec?.let { "${it / 60}m ${it % 60}s" } ?: "Timer"
        Text(sleepText, color = PeakColors.TextSecondary)
      }
      TextButton(onClick = { showPlaylistDialog = true }) {
        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = PeakColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Do playlisty", color = PeakColors.TextSecondary)
      }
    }
  }

  if (showCoverPicker) {
    CoverFramePickerDialog(
      track = track,
      onDismiss = { showCoverPicker = false },
      onSelectFrameMs = { frameMs ->
        onUpdateCoverFromFrame(track, frameMs)
        showCoverPicker = false
      },
    )
  }

  if (showSleepDialog) {
    AlertDialog(
      onDismissRequest = { showSleepDialog = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Wyłącznik czasowy", color = PeakColors.TextPrimary) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(10, 20, 30, 60).forEach { mins ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = PeakColors.SummitGlass,
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  onSetSleepTimer(mins)
                  showSleepDialog = false
                },
            ) {
              Text("$mins minut", color = PeakColors.TextPrimary, modifier = Modifier.padding(12.dp))
            }
          }
          if (playback.sleepTimerRemainingSec != null) {
            TextButton(
              onClick = {
                onSetSleepTimer(null)
                showSleepDialog = false
              },
            ) {
              Text("Wyłącz timer", color = PeakColors.RoseDanger)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSleepDialog = false }) {
          Text("Zamknij", color = PeakColors.AlpineCyan)
        }
      },
    )
  }

  if (showQueueDialog) {
    val trackMap = allTracks.associateBy { it.id }
    val queueTracks = playback.queueTrackIds.mapNotNull { trackMap[it] }
    AlertDialog(
      onDismissRequest = { showQueueDialog = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Kolejka (${queueTracks.size})", color = PeakColors.TextPrimary) },
      text = {
        LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          itemsIndexed(queueTracks, key = { idx, t -> "${t.id}_$idx" }) { idx, item ->
            val active = item.id == track.id
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = if (active) PeakColors.ElevatedGlass else PeakColors.SummitGlass,
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  onJumpToQueueIndex(idx)
                  showQueueDialog = false
                },
            ) {
              Text(
                text = "${idx + 1}. ${item.title}",
                color = if (active) PeakColors.AlpineCyan else PeakColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(10.dp),
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showQueueDialog = false }) {
          Text("Zamknij", color = PeakColors.AlpineCyan)
        }
      },
    )
  }

  if (showPlaylistDialog) {
    AlertDialog(
      onDismissRequest = { showPlaylistDialog = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Dodaj do playlisty", color = PeakColors.TextPrimary) },
      text = {
        if (playlists.isEmpty()) {
          Text("Brak playlist. Utwórz pierwszą w zakładce Playlisty.", color = PeakColors.TextSecondary)
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            playlists.forEach { pl ->
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = PeakColors.SummitGlass,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable {
                    onAddToPlaylist(pl.id, track.id)
                    showPlaylistDialog = false
                  },
              ) {
                Text(pl.name, color = PeakColors.TextPrimary, modifier = Modifier.padding(12.dp))
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showPlaylistDialog = false }) {
          Text("Zamknij", color = PeakColors.AlpineCyan)
        }
      },
    )
  }
}

@OptIn(UnstableApi::class)
@Composable
private fun MutedEditVideoStage(
  videoPath: String,
  isPlaying: Boolean,
  playbackSpeed: Float,
  audioPositionMs: Long,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val videoPlayer = remember(videoPath) {
    ExoPlayer.Builder(context).build().apply {
      volume = 0f
      repeatMode = Player.REPEAT_MODE_ONE
      setMediaItem(MediaItem.fromUri(Uri.fromFile(File(videoPath))))
      prepare()
    }
  }

  LaunchedEffect(isPlaying, videoPlayer) {
    videoPlayer.playWhenReady = isPlaying
  }

  LaunchedEffect(playbackSpeed, videoPlayer) {
    videoPlayer.setPlaybackSpeed(playbackSpeed)
  }

  LaunchedEffect(audioPositionMs, videoPlayer) {
    val dur = videoPlayer.duration
    if (dur > 0L) {
      val targetPos = audioPositionMs % dur
      if (abs(videoPlayer.currentPosition - targetPos) > 450L) {
        videoPlayer.seekTo(targetPos)
      }
    }
  }

  DisposableEffect(lifecycleOwner, videoPlayer) {
    val obs = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_STOP) {
        videoPlayer.pause()
      } else if (event == Lifecycle.Event.ON_START && isPlaying) {
        videoPlayer.play()
      }
    }
    lifecycleOwner.lifecycle.addObserver(obs)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(obs)
      videoPlayer.release()
    }
  }

  val shape = RoundedCornerShape(26.dp)
  Box(
    modifier = modifier
      .clip(shape)
      .background(PeakColors.Obsidian)
      .border(1.5.dp, PeakColors.AlpineCyan.copy(alpha = 0.5f), shape),
  ) {
    AndroidView(
      factory = { ctx ->
        PlayerView(ctx).apply {
          useController = false
          resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
          player = videoPlayer
          layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        }
      },
      update = { view ->
        if (view.player !== videoPlayer) {
          view.player = videoPlayer
        }
      },
      modifier = Modifier.fillMaxSize(),
    )
  }
}
