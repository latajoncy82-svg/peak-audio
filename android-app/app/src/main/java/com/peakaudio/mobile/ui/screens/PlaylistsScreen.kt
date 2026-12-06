package com.peakaudio.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.components.PeakGlassCard
import com.peakaudio.mobile.ui.components.TrackCoverArt
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.ui.components.parseHexColor
import com.peakaudio.mobile.ui.theme.PeakColors

private val ACCENT_OPTIONS = listOf("#38BDF8", "#818CF8", "#34D399", "#FBBF24", "#FB7185")

@Composable
fun PlaylistsScreen(
  playlists: List<Playlist>,
  allTracks: List<Track>,
  selectedPlaylistId: String?,
  onOpenPlaylist: (String?) -> Unit,
  onCreatePlaylist: (String, String) -> Unit,
  onRenamePlaylist: (String, String) -> Unit,
  onDeletePlaylist: (String) -> Unit,
  onPlayPlaylist: (Playlist, String?) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onRemoveTrackFromPlaylist: (String, String) -> Unit,
  onMoveTrackInPlaylist: (String, Int, Int) -> Unit,
) {
  val selectedPlaylist = playlists.firstOrNull { it.id == selectedPlaylistId }
  var showCreateDialog by remember { mutableStateOf(false) }

  if (selectedPlaylist != null) {
    PlaylistDetailView(
      playlist = selectedPlaylist,
      allTracks = allTracks,
      onBack = { onOpenPlaylist(null) },
      onPlayAll = { onPlayPlaylist(selectedPlaylist, null) },
      onPlayFromTrack = { trackId -> onPlayPlaylist(selectedPlaylist, trackId) },
      onAddTrack = { trackId -> onAddTrackToPlaylist(selectedPlaylist.id, trackId) },
      onRemoveTrack = { trackId -> onRemoveTrackFromPlaylist(selectedPlaylist.id, trackId) },
      onMoveTrack = { from, to -> onMoveTrackInPlaylist(selectedPlaylist.id, from, to) },
      onRename = { newName -> onRenamePlaylist(selectedPlaylist.id, newName) },
      onDelete = { onDeletePlaylist(selectedPlaylist.id) },
    )
    return
  }

  Column(modifier = Modifier.fillMaxSize()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp, vertical = 14.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(
          text = "Playlisty",
          color = PeakColors.TextPrimary,
          fontSize = 24.sp,
          fontWeight = FontWeight.ExtraBold,
        )
        Text(
          text = "${playlists.size} kolekcji offline",
          color = PeakColors.TextSecondary,
          fontSize = 12.sp,
        )
      }
      Button(
        onClick = { showCreateDialog = true },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = PeakColors.AlpineCyan,
          contentColor = PeakColors.Obsidian,
        ),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Nowa", fontWeight = FontWeight.Bold)
      }
    }

    if (playlists.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(28.dp),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = null,
            tint = PeakColors.SummitIndigo,
            modifier = Modifier.size(48.dp),
          )
          Text(
            text = "Stwórz swoją pierwszą playlistę",
            color = PeakColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "Grupuj pobrane dźwięki z TikToka i odtwarzaj całą listę w nieskończonej pętli offline.",
            color = PeakColors.TextSecondary,
            fontSize = 13.sp,
          )
          Button(
            onClick = { showCreateDialog = true },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
          ) {
            Text("Utwórz playlistę", fontWeight = FontWeight.Bold)
          }
        }
      }
    } else {
      val trackMap = allTracks.associateBy { it.id }
      LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        itemsIndexed(playlists, key = { _, pl -> pl.id }) { _, pl ->
          val accent = parseHexColor(pl.accentHex)
          val plTracks = pl.trackIds.mapNotNull { trackMap[it] }
          val count = plTracks.size
          val totalMs = plTracks.sumOf { it.durationMs }
          val firstCover = plTracks.firstOrNull { !it.coverPath.isNullOrBlank() }?.coverPath
          PeakGlassCard(
            cornerRadius = 18.dp,
            modifier = Modifier.clickable { onOpenPlaylist(pl.id) },
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (firstCover != null) {
                TrackCoverArt(coverPath = firstCover, size = 48.dp, cornerRadius = 12.dp, accentColor = accent)
              } else {
                Box(
                  modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.2f))
                    .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = accent)
                }
              }
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(pl.name, color = PeakColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                  text = if (totalMs > 0L) "$count utworów · ${formatDuration(totalMs)}" else "$count utworów offline",
                  color = PeakColors.TextSecondary,
                  fontSize = 12.sp,
                )
              }
              IconButton(onClick = { onPlayPlaylist(pl, null) }) {
                Icon(Icons.Rounded.Repeat, contentDescription = "Odtwórz listę w pętli", tint = accent)
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    var name by remember { mutableStateOf("") }
    var chosenHex by remember { mutableStateOf(ACCENT_OPTIONS.first()) }
    AlertDialog(
      onDismissRequest = { showCreateDialog = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Nowa playlista", color = PeakColors.TextPrimary) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text("Nazwa playlisty") },
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = PeakColors.AlpineCyan,
              unfocusedBorderColor = PeakColors.HairlineBorder,
              focusedTextColor = PeakColors.TextPrimary,
              unfocusedTextColor = PeakColors.TextPrimary,
            ),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ACCENT_OPTIONS.forEach { hex ->
              val c = parseHexColor(hex)
              Box(
                modifier = Modifier
                  .size(30.dp)
                  .clip(CircleShape)
                  .background(c)
                  .border(
                    width = if (chosenHex == hex) 3.dp else 0.dp,
                    color = if (chosenHex == hex) Color.White else Color.Transparent,
                    shape = CircleShape,
                  )
                  .clickable { chosenHex = hex },
              )
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            if (name.isNotBlank()) {
              onCreatePlaylist(name, chosenHex)
              showCreateDialog = false
            }
          },
        ) {
          Text("Utwórz", color = PeakColors.AlpineCyan, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showCreateDialog = false }) {
          Text("Anuluj", color = PeakColors.TextSecondary)
        }
      },
    )
  }
}

@Composable
private fun PlaylistDetailView(
  playlist: Playlist,
  allTracks: List<Track>,
  onBack: () -> Unit,
  onPlayAll: () -> Unit,
  onPlayFromTrack: (String) -> Unit,
  onAddTrack: (String) -> Unit,
  onRemoveTrack: (String) -> Unit,
  onMoveTrack: (Int, Int) -> Unit,
  onRename: (String) -> Unit,
  onDelete: () -> Unit,
) {
  val trackMap = allTracks.associateBy { it.id }
  val tracksInPlaylist = playlist.trackIds.mapNotNull { trackMap[it] }
  val availableToAdd = allTracks.filterNot { playlist.trackIds.contains(it.id) }
  val accent = parseHexColor(playlist.accentHex)

  var showAddPicker by remember { mutableStateOf(false) }
  var showRenameDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Wróć", tint = PeakColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(playlist.name, color = PeakColors.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("${tracksInPlaylist.size} utworów", color = PeakColors.TextSecondary, fontSize = 12.sp)
      }
      IconButton(onClick = { showRenameDialog = true }) {
        Icon(Icons.Rounded.Edit, contentDescription = "Zmień nazwę", tint = PeakColors.TextSecondary)
      }
      IconButton(onClick = onDelete) {
        Icon(Icons.Rounded.Delete, contentDescription = "Usuń playlistę", tint = PeakColors.RoseDanger)
      }
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Button(
        onClick = onPlayAll,
        enabled = tracksInPlaylist.isNotEmpty(),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = PeakColors.Obsidian),
        modifier = Modifier.weight(1f),
      ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Odtwarzaj w pętli", fontWeight = FontWeight.Bold, fontSize = 13.sp)
      }

      OutlinedButton(
        onClick = { showAddPicker = true },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Dodaj utwór", fontSize = 13.sp)
      }
    }

    Spacer(Modifier.height(12.dp))

    if (tracksInPlaylist.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Ta playlista jest pusta. Dodaj utwory przyciskiem powyżej.", color = PeakColors.TextSecondary)
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        itemsIndexed(tracksInPlaylist, key = { _, t -> t.id }) { idx, track ->
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = PeakColors.DeepSlate,
            border = BorderStroke(1.dp, PeakColors.HairlineBorder),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onPlayFromTrack(track.id) },
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TrackCoverArt(coverPath = track.coverPath, size = 46.dp, accentColor = accent)
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  track.title,
                  color = PeakColors.TextPrimary,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  "${track.author} · ${formatDuration(track.durationMs)}",
                  color = PeakColors.TextSecondary,
                  fontSize = 12.sp,
                  maxLines = 1,
                )
              }
              if (idx > 0) {
                IconButton(onClick = { onMoveTrack(idx, idx - 1) }) {
                  Icon(Icons.Rounded.ArrowUpward, contentDescription = "W górę", tint = PeakColors.TextSecondary)
                }
              }
              if (idx < tracksInPlaylist.lastIndex) {
                IconButton(onClick = { onMoveTrack(idx, idx + 1) }) {
                  Icon(Icons.Rounded.ArrowDownward, contentDescription = "W dół", tint = PeakColors.TextSecondary)
                }
              }
              IconButton(onClick = { onRemoveTrack(track.id) }) {
                Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = "Usuń z playlisty", tint = PeakColors.RoseDanger)
              }
            }
          }
        }
      }
    }
  }

  if (showAddPicker) {
    AlertDialog(
      onDismissRequest = { showAddPicker = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Dodaj utwory do playlisty", color = PeakColors.TextPrimary) },
      text = {
        if (availableToAdd.isEmpty()) {
          Text("Wszystkie pobrane utwory są już na tej playliście.", color = PeakColors.TextSecondary)
        } else {
          LazyColumn(modifier = Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(availableToAdd, key = { _, t -> t.id }) { _, track ->
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = PeakColors.SummitGlass,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onAddTrack(track.id) },
              ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                  TrackCoverArt(coverPath = track.coverPath, size = 38.dp)
                  Spacer(Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, color = PeakColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.author, color = PeakColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
                  }
                  Icon(Icons.Rounded.Add, contentDescription = null, tint = PeakColors.AlpineCyan)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showAddPicker = false }) {
          Text("Gotowe", color = PeakColors.AlpineCyan)
        }
      },
    )
  }

  if (showRenameDialog) {
    var nextName by remember(playlist.id) { mutableStateOf(playlist.name) }
    AlertDialog(
      onDismissRequest = { showRenameDialog = false },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Zmień nazwę playlisty", color = PeakColors.TextPrimary) },
      text = {
        OutlinedTextField(
          value = nextName,
          onValueChange = { nextName = it },
          singleLine = true,
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PeakColors.AlpineCyan,
            unfocusedBorderColor = PeakColors.HairlineBorder,
            focusedTextColor = PeakColors.TextPrimary,
            unfocusedTextColor = PeakColors.TextPrimary,
          ),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            if (nextName.isNotBlank()) onRename(nextName)
            showRenameDialog = false
          },
        ) {
          Text("Zapisz", color = PeakColors.AlpineCyan)
        }
      },
      dismissButton = {
        TextButton(onClick = { showRenameDialog = false }) {
          Text("Anuluj", color = PeakColors.TextSecondary)
        }
      },
    )
  }
}
