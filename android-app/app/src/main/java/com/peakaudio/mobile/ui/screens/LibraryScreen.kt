package com.peakaudio.mobile.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.CloudAccountUiState
import com.peakaudio.mobile.ui.components.AnimatedEqualizerIcon
import com.peakaudio.mobile.ui.components.CoverFramePickerDialog
import com.peakaudio.mobile.ui.components.PeakGlassCard
import com.peakaudio.mobile.ui.components.PlatformBadge
import com.peakaudio.mobile.ui.components.TrackCoverArt
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.ui.theme.PeakColors
import java.io.File

@Composable
fun LibraryScreen(
  tracks: List<Track>,
  allTracksCount: Int,
  playlists: List<Playlist>,
  searchQuery: String,
  platformFilter: String?,
  currentTrackId: String?,
  isPlaying: Boolean,
  cloudState: CloudAccountUiState,
  onCloudPillClick: () -> Unit,
  onSearchChange: (String) -> Unit,
  onPlatformFilterChange: (String?) -> Unit,
  onPlayInLoop: (Track) -> Unit,
  onTogglePlayPause: () -> Unit,
  onRenameTrack: (String, String) -> Unit,
  onDeleteTrack: (Track) -> Unit,
  onAddTrackToPlaylist: (String, String) -> Unit,
  onUpdateCoverFromFrame: (Track, Long) -> Unit,
  onImportUri: (android.net.Uri) -> Unit,
  onGoToDownload: () -> Unit,
) {
  val context = LocalContext.current
  val importLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) onImportUri(uri)
  }

  var trackToRename by remember { mutableStateOf<Track?>(null) }
  var trackForPlaylist by remember { mutableStateOf<Track?>(null) }
  var trackForCover by remember { mutableStateOf<Track?>(null) }

  Column(modifier = Modifier.fillMaxSize()) {
    val totalBytes = remember(tracks) { tracks.sumOf { it.fileSizeBytes } }
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          modifier = Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(PeakColors.AlpineCyan.copy(alpha = 0.16f))
            .border(1.dp, PeakColors.AlpineCyan.copy(alpha = 0.45f), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = PeakColors.AlpineCyan,
            modifier = Modifier.size(22.dp),
          )
        }
        Column {
          Text(
            text = "Peak Audio",
            color = PeakColors.TextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.OfflinePin,
              contentDescription = null,
              tint = PeakColors.EmeraldOffline,
              modifier = Modifier.size(13.dp),
            )
            Text(
              text = "$allTracksCount utworów · ${formatBytes(totalBytes)}",
              color = PeakColors.TextSecondary,
              fontSize = 11.sp,
            )
          }
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
          onClick = onCloudPillClick,
          modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(
              if (cloudState.isSignedIn) PeakColors.EmeraldOffline.copy(alpha = 0.16f) else PeakColors.DeepSlate,
            )
            .border(
              1.dp,
              if (cloudState.isSignedIn) PeakColors.EmeraldOffline.copy(alpha = 0.5f) else PeakColors.HairlineBorder,
              CircleShape,
            ),
        ) {
          Icon(
            imageVector = if (cloudState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
            contentDescription = "Konto chmury",
            tint = if (cloudState.isSignedIn) PeakColors.EmeraldOffline else PeakColors.TextSecondary,
            modifier = Modifier.size(18.dp),
          )
        }

        OutlinedButton(
          onClick = { importLauncher.launch(arrayOf("audio/*", "video/mp4")) },
          shape = RoundedCornerShape(14.dp),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Importuj", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }

    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchChange,
      placeholder = { Text("Szukaj utworów lub autorów…", color = PeakColors.TextMuted) },
      leadingIcon = {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = PeakColors.TextSecondary)
      },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(onClick = { onSearchChange("") }) {
            Icon(Icons.Rounded.Close, contentDescription = "Wyczyść", tint = PeakColors.TextSecondary)
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(16.dp),
      colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = PeakColors.DeepSlate,
        unfocusedContainerColor = PeakColors.DeepSlate,
        focusedBorderColor = PeakColors.AlpineCyan,
        unfocusedBorderColor = PeakColors.HairlineBorder,
        focusedTextColor = PeakColors.TextPrimary,
        unfocusedTextColor = PeakColors.TextPrimary,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp),
    )

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 18.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      val filters = listOf(
        null to "Wszystkie",
        "tiktok" to "TikTok",
        "instagram" to "Instagram",
        "youtube" to "YT Shorts",
        "local" to "Lokalne",
      )
      filters.forEach { (key, label) ->
        FilterChip(
          selected = platformFilter == key,
          onClick = { onPlatformFilterChange(key) },
          label = { Text(label, fontSize = 11.sp) },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
            selectedLabelColor = PeakColors.AlpineCyan,
            containerColor = PeakColors.DeepSlate,
            labelColor = PeakColors.TextSecondary,
          ),
        )
      }
    }

    if (tracks.isEmpty()) {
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
          Box(
            modifier = Modifier
              .size(68.dp)
              .clip(CircleShape)
              .background(PeakColors.SummitGlass)
              .border(1.dp, PeakColors.HairlineBorder, CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.AudioFile,
              contentDescription = null,
              tint = PeakColors.AlpineCyan,
              modifier = Modifier.size(32.dp),
            )
          }
          Text(
            text = if (searchQuery.isBlank() && platformFilter == null) "Brak pobranych utworów" else "Brak wyników",
            color = PeakColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = if (searchQuery.isBlank() && platformFilter == null) {
              "Wklej link z TikToka, Instagrama lub YT Shorts, aby słuchać w kółko offline nawet przy wyłączonym ekranie."
            } else {
              "Zmień filtr platformy lub wyczyść wyszukiwanie."
            },
            color = PeakColors.TextSecondary,
            fontSize = 13.sp,
          )
          if (searchQuery.isBlank() && platformFilter == null) {
            Button(
              onClick = onGoToDownload,
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = PeakColors.AlpineCyan,
                contentColor = PeakColors.Obsidian,
              ),
            ) {
              Text("Pobierz audio / edit", fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(tracks, key = { it.id }) { track ->
          val isCurrent = track.id == currentTrackId
          var menuOpen by remember { mutableStateOf(false) }

          PeakGlassCard(
            accentBorder = isCurrent,
            cornerRadius = 18.dp,
            modifier = Modifier.clickable {
              if (isCurrent) onTogglePlayPause() else onPlayInLoop(track)
            },
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TrackCoverArt(coverPath = track.coverPath, size = 54.dp, cornerRadius = 12.dp)
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  if (isCurrent) {
                    AnimatedEqualizerIcon(isPlaying = isPlaying)
                  }
                  Text(
                    text = track.title,
                    color = if (isCurrent) PeakColors.AlpineCyan else PeakColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                  text = track.author,
                  color = PeakColors.TextSecondary,
                  fontSize = 12.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(
                  horizontalArrangement = Arrangement.spacedBy(5.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  PlatformBadge(track.platform)
                  MetaPill(track.format.uppercase(), PeakColors.AlpineCyan)
                  if (track.videoPath != null) {
                    MetaPill("EDIT", PeakColors.SummitIndigo)
                  }
                  MetaPill(formatDuration(track.durationMs), PeakColors.TextSecondary)
                  MetaPill(formatBytes(track.fileSizeBytes), PeakColors.TextMuted)
                }
              }

              IconButton(
                onClick = {
                  if (isCurrent) onTogglePlayPause() else onPlayInLoop(track)
                },
                modifier = Modifier
                  .size(38.dp)
                  .clip(CircleShape)
                  .background(if (isCurrent) PeakColors.AlpineCyan else PeakColors.SummitGlass),
              ) {
                Icon(
                  imageVector = when {
                    isCurrent && isPlaying -> Icons.Rounded.Pause
                    isCurrent -> Icons.Rounded.PlayArrow
                    else -> Icons.Rounded.RepeatOne
                  },
                  contentDescription = "Odtwórz w kółko",
                  tint = if (isCurrent) PeakColors.Obsidian else PeakColors.AlpineCyan,
                )
              }

              Box {
                IconButton(onClick = { menuOpen = true }) {
                  Icon(Icons.Rounded.MoreVert, contentDescription = "Opcje", tint = PeakColors.TextSecondary)
                }
                DropdownMenu(
                  expanded = menuOpen,
                  onDismissRequest = { menuOpen = false },
                  containerColor = PeakColors.SummitGlass,
                ) {
                  DropdownMenuItem(
                    text = { Text("Odtwórz w kółko", color = PeakColors.TextPrimary) },
                    leadingIcon = {
                      Icon(Icons.Rounded.RepeatOne, contentDescription = null, tint = PeakColors.AlpineCyan)
                    },
                    onClick = {
                      menuOpen = false
                      onPlayInLoop(track)
                    },
                  )
                  if (track.videoPath != null) {
                    DropdownMenuItem(
                      text = { Text("Wybierz okładkę z editu", color = PeakColors.TextPrimary) },
                      leadingIcon = {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = PeakColors.EmeraldOffline)
                      },
                      onClick = {
                        menuOpen = false
                        trackForCover = track
                      },
                    )
                  }
                  DropdownMenuItem(
                    text = { Text("Dodaj do playlisty", color = PeakColors.TextPrimary) },
                    leadingIcon = {
                      Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = PeakColors.TextPrimary)
                    },
                    onClick = {
                      menuOpen = false
                      trackForPlaylist = track
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Zmień tytuł", color = PeakColors.TextPrimary) },
                    leadingIcon = {
                      Icon(Icons.Rounded.Edit, contentDescription = null, tint = PeakColors.TextPrimary)
                    },
                    onClick = {
                      menuOpen = false
                      trackToRename = track
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Udostępnij plik audio", color = PeakColors.TextPrimary) },
                    leadingIcon = {
                      Icon(Icons.Rounded.Share, contentDescription = null, tint = PeakColors.TextPrimary)
                    },
                    onClick = {
                      menuOpen = false
                      runCatching {
                        val file = File(track.audioPath)
                        val uri = FileProvider.getUriForFile(
                          context,
                          "${context.packageName}.fileprovider",
                          file,
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                          type = "audio/*"
                          putExtra(Intent.EXTRA_STREAM, uri)
                          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Udostępnij audio"))
                      }
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("Usuń z telefonu", color = PeakColors.RoseDanger) },
                    leadingIcon = {
                      Icon(Icons.Rounded.Delete, contentDescription = null, tint = PeakColors.RoseDanger)
                    },
                    onClick = {
                      menuOpen = false
                      onDeleteTrack(track)
                    },
                  )
                }
              }
            }
          }
        }
      }
    }
  }

  trackForCover?.let { target ->
    CoverFramePickerDialog(
      track = target,
      onDismiss = { trackForCover = null },
      onSelectFrameMs = { frameMs ->
        onUpdateCoverFromFrame(target, frameMs)
        trackForCover = null
      },
    )
  }

  trackToRename?.let { target ->
    var newTitle by remember(target.id) { mutableStateOf(target.title) }
    AlertDialog(
      onDismissRequest = { trackToRename = null },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Zmień nazwę utworu", color = PeakColors.TextPrimary) },
      text = {
        OutlinedTextField(
          value = newTitle,
          onValueChange = { newTitle = it },
          singleLine = true,
          label = { Text("Tytuł") },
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
            if (newTitle.isNotBlank()) onRenameTrack(target.id, newTitle)
            trackToRename = null
          },
        ) {
          Text("Zapisz", color = PeakColors.AlpineCyan)
        }
      },
      dismissButton = {
        TextButton(onClick = { trackToRename = null }) {
          Text("Anuluj", color = PeakColors.TextSecondary)
        }
      },
    )
  }

  trackForPlaylist?.let { target ->
    AlertDialog(
      onDismissRequest = { trackForPlaylist = null },
      containerColor = PeakColors.DeepSlate,
      title = { Text("Dodaj do playlisty", color = PeakColors.TextPrimary) },
      text = {
        if (playlists.isEmpty()) {
          Text(
            "Nie masz jeszcze żadnej playlisty. Utwórz ją w zakładce Playlisty.",
            color = PeakColors.TextSecondary,
          )
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            playlists.forEach { pl ->
              val already = pl.trackIds.contains(target.id)
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = PeakColors.SummitGlass,
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable(enabled = !already) {
                    onAddTrackToPlaylist(pl.id, target.id)
                    trackForPlaylist = null
                  },
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(pl.name, color = PeakColors.TextPrimary, fontWeight = FontWeight.Medium)
                  Text(
                    text = if (already) "Dodano" else "${pl.trackIds.size} utw.",
                    color = if (already) PeakColors.EmeraldOffline else PeakColors.TextSecondary,
                    fontSize = 12.sp,
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { trackForPlaylist = null }) {
          Text("Zamknij", color = PeakColors.AlpineCyan)
        }
      },
    )
  }
}

@Composable
private fun MetaPill(text: String, color: Color) {
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(6.dp))
      .background(PeakColors.SummitGlass)
      .padding(horizontal = 6.dp, vertical = 2.dp),
  ) {
    Text(text = text, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
  }
}
