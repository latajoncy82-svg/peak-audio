package com.peakaudio.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.player.PlaybackUiState
import com.peakaudio.mobile.ui.components.TrackCoverArt
import com.peakaudio.mobile.ui.components.WaveformSeekBar
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.ui.theme.PeakColors

@Composable
fun MiniPlayerBar(
  track: Track,
  playback: PlaybackUiState,
  onExpand: () -> Unit,
  onTogglePlayPause: () -> Unit,
  onCycleRepeat: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(18.dp),
    color = PeakColors.ElevatedGlass,
    border = BorderStroke(1.dp, PeakColors.AlpineCyan.copy(alpha = 0.45f)),
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp)
      .clickable(onClick = onExpand),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TrackCoverArt(coverPath = track.coverPath, size = 44.dp, cornerRadius = 10.dp)
      Spacer(Modifier.width(10.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = track.title,
          color = PeakColors.TextPrimary,
          fontWeight = FontWeight.SemiBold,
          fontSize = 14.sp,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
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
  }
}

@Composable
fun NowPlayingSheet(
  track: Track,
  playback: PlaybackUiState,
  allTracks: List<Track>,
  playlists: List<Playlist>,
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
      .padding(horizontal = 22.dp, vertical = 14.dp),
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
        Text("ODTWARZANIE OFFLINE", color = PeakColors.AlpineCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("Tło i wygaszony ekran aktywne", color = PeakColors.TextSecondary, fontSize = 11.sp)
      }
      IconButton(onClick = { showQueueDialog = true }) {
        Icon(Icons.Rounded.QueueMusic, contentDescription = "Kolejka", tint = PeakColors.TextPrimary)
      }
    }

    Spacer(Modifier.height(18.dp))
    TrackCoverArt(coverPath = track.coverPath, size = 240.dp, cornerRadius = 26.dp)
    Spacer(Modifier.height(22.dp))

    Text(
      text = track.title,
      color = PeakColors.TextPrimary,
      fontSize = 21.sp,
      fontWeight = FontWeight.ExtraBold,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(4.dp))
    Text(
      text = track.author,
      color = PeakColors.TextSecondary,
      fontSize = 14.sp,
      maxLines = 1,
    )

    Spacer(Modifier.height(20.dp))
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

    Spacer(Modifier.height(16.dp))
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

    Spacer(Modifier.height(14.dp))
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
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
      )
    }

    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(0.8f, 1.0f, 1.15f, 1.25f).forEach { spd ->
        FilterChip(
          selected = kotlin.math.abs(playback.playbackSpeed - spd) < 0.03f,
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

    Spacer(Modifier.weight(1f))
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
        Icon(Icons.Rounded.PlaylistAdd, contentDescription = null, tint = PeakColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Do playlisty", color = PeakColors.TextSecondary)
      }
    }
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
