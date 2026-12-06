package com.peakaudio.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.DownloadUiState
import com.peakaudio.mobile.ui.components.CoverFramePickerDialog
import com.peakaudio.mobile.ui.components.PeakGlassCard
import com.peakaudio.mobile.ui.components.PlatformBadge
import com.peakaudio.mobile.ui.components.TrackCoverArt
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.components.formatDuration
import com.peakaudio.mobile.ui.theme.PeakColors

@Composable
fun DownloadScreen(
  state: DownloadUiState,
  playlists: List<Playlist>,
  onUrlChange: (String) -> Unit,
  onCustomTitleChange: (String) -> Unit,
  onModeChange: (DownloadMode) -> Unit,
  onSaveEditVideoChange: (Boolean) -> Unit,
  onTargetPlaylistChange: (String?) -> Unit,
  onStartDownload: () -> Unit,
  onPlayTrackInLoop: (Track) -> Unit,
  onUpdateCoverFromFrame: (Track, Long) -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  var showCoverPicker by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 140.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(
        text = "Pobierz offline",
        color = PeakColors.TextPrimary,
        fontSize = 24.sp,
        fontWeight = FontWeight.ExtraBold,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlatformBadge("tiktok")
        Text("TikTok", color = PeakColors.TextSecondary, fontSize = 11.sp)
        PlatformBadge("instagram")
        Text("Instagram", color = PeakColors.TextSecondary, fontSize = 11.sp)
        PlatformBadge("youtube")
        Text("YT Shorts", color = PeakColors.TextSecondary, fontSize = 11.sp)
      }
    }

    PeakGlassCard(accentBorder = state.detectedPlatform != null, cornerRadius = 20.dp) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = state.urlInput,
          onValueChange = onUrlChange,
          label = { Text("Link z TikToka, Instagrama lub YT Shorts") },
          placeholder = { Text("https://vm.tiktok.com/... · instagram.com/reel/... · youtube.com/shorts/...", color = PeakColors.TextMuted) },
          minLines = 2,
          maxLines = 4,
          trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
              state.detectedPlatform?.let { plat ->
                PlatformBadge(plat)
              }
              if (state.urlInput.isNotEmpty()) {
                IconButton(onClick = { onUrlChange("") }) {
                  Icon(Icons.Rounded.Close, contentDescription = "Wyczyść link", tint = PeakColors.TextSecondary)
                }
              }
            }
          },
          shape = RoundedCornerShape(14.dp),
          colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = PeakColors.Obsidian.copy(alpha = 0.65f),
            unfocusedContainerColor = PeakColors.Obsidian.copy(alpha = 0.5f),
            focusedBorderColor = PeakColors.AlpineCyan,
            unfocusedBorderColor = PeakColors.HairlineBorder,
            focusedTextColor = PeakColors.TextPrimary,
            unfocusedTextColor = PeakColors.TextPrimary,
          ),
          modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = {
              val text = clipboard.getText()?.text
              if (!text.isNullOrBlank()) {
                onUrlChange(text)
              }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
            modifier = Modifier.weight(1f).height(46.dp),
          ) {
            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Wklej link", fontSize = 13.sp)
          }

          Button(
            onClick = onStartDownload,
            enabled = !state.isDownloading,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
            modifier = Modifier.weight(1f).height(46.dp),
          ) {
            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (state.isDownloading) "Pobieram…" else "Pobierz offline",
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp,
            )
          }
        }
      }
    }

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = PeakColors.DeepSlate,
      border = BorderStroke(1.dp, PeakColors.HairlineBorder),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
          Text(
            text = "Pobierz też edit wideo (niska jakość)",
            color = PeakColors.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
          )
          Text(
            text = "Zapisuje lekki klip MP4 z dźwiękiem — umożliwia podgląd całego editu i wybór klatki okładki.",
            color = PeakColors.TextSecondary,
            fontSize = 11.sp,
          )
        }
        Switch(
          checked = state.saveEditVideo,
          onCheckedChange = onSaveEditVideoChange,
          colors = SwitchDefaults.colors(
            checkedThumbColor = PeakColors.Obsidian,
            checkedTrackColor = PeakColors.AlpineCyan,
          ),
        )
      }
    }

    Text(
      text = "Źródło dźwięku",
      color = PeakColors.TextSecondary,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      DownloadMode.entries.forEach { mode ->
        val selected = state.mode == mode
        FilterChip(
          selected = selected,
          onClick = { onModeChange(mode) },
          label = { Text(mode.label, fontSize = 12.sp) },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
            selectedLabelColor = PeakColors.AlpineCyan,
            containerColor = PeakColors.DeepSlate,
            labelColor = PeakColors.TextSecondary,
          ),
        )
      }
    }

    OutlinedTextField(
      value = state.customTitle,
      onValueChange = onCustomTitleChange,
      label = { Text("Własna nazwa utworu (opcjonalnie)") },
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
      modifier = Modifier.fillMaxWidth(),
    )

    if (playlists.isNotEmpty()) {
      Text(
        text = "Dodaj od razu do playlisty",
        color = PeakColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
      )
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilterChip(
          selected = state.targetPlaylistId == null,
          onClick = { onTargetPlaylistChange(null) },
          label = { Text("Tylko Biblioteka") },
          colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = PeakColors.SummitIndigo.copy(alpha = 0.25f),
            selectedLabelColor = PeakColors.TextPrimary,
            containerColor = PeakColors.DeepSlate,
            labelColor = PeakColors.TextSecondary,
          ),
        )
        playlists.forEach { pl ->
          FilterChip(
            selected = state.targetPlaylistId == pl.id,
            onClick = { onTargetPlaylistChange(pl.id) },
            label = { Text(pl.name) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = PeakColors.SummitIndigo.copy(alpha = 0.25f),
              selectedLabelColor = PeakColors.TextPrimary,
              containerColor = PeakColors.DeepSlate,
              labelColor = PeakColors.TextSecondary,
            ),
          )
        }
      }
    }

    if (state.isDownloading) {
      PeakGlassCard(accentBorder = true, cornerRadius = 18.dp) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = state.stageLabel,
              color = PeakColors.AlpineCyan,
              fontWeight = FontWeight.SemiBold,
              fontSize = 13.sp,
              modifier = Modifier.weight(1f),
            )
            Text(
              text = "${(state.progress * 100).toInt()}%",
              color = PeakColors.TextPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 12.sp,
            )
          }
          LinearProgressIndicator(
            progress = { state.progress.coerceIn(0f, 1f) },
            color = PeakColors.AlpineCyan,
            trackColor = PeakColors.SummitGlass,
            modifier = Modifier
              .fillMaxWidth()
              .height(8.dp)
              .clip(RoundedCornerShape(4.dp)),
          )
        }
      }
    }

    state.errorMessage?.let { err ->
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = PeakColors.RoseDanger.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, PeakColors.RoseDanger.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = err,
            color = PeakColors.RoseDanger,
            fontSize = 13.sp,
          )
          TextButton(onClick = onStartDownload) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = PeakColors.AlpineCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Spróbuj ponownie", color = PeakColors.AlpineCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
          }
        }
      }
    }

    state.lastDownloadedTrack?.let { track ->
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = PeakColors.ElevatedGlass,
        border = BorderStroke(1.dp, PeakColors.EmeraldOffline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { onPlayTrackInLoop(track) },
          ) {
            TrackCoverArt(coverPath = track.coverPath, size = 56.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlatformBadge(track.platform)
                Text("Zapisano offline!", color = PeakColors.EmeraldOffline, fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
              Text(track.title, color = PeakColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
              Text(
                "${track.format.uppercase()} · ${formatDuration(track.durationMs)} · ${formatBytes(track.fileSizeBytes)}",
                color = PeakColors.TextSecondary,
                fontSize = 12.sp,
              )
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = { onPlayTrackInLoop(track) },
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = PeakColors.AlpineCyan,
                contentColor = PeakColors.Obsidian,
              ),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.RepeatOne, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("Odtwórz w kółko", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            if (track.videoPath != null) {
              OutlinedButton(
                onClick = { showCoverPicker = true },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
              ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Okładka", fontSize = 12.sp)
              }
            }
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
    }

    Surface(
      shape = RoundedCornerShape(18.dp),
      color = PeakColors.DeepSlate,
      border = BorderStroke(1.dp, PeakColors.HairlineBorder),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Icon(Icons.Rounded.Share, contentDescription = null, tint = PeakColors.SummitIndigo)
        Column {
          Text("Udostępnij z TikToka, Instagrama lub YouTube", color = PeakColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
          Text(
            "Kliknij Udostępnij → Więcej → Pobierz w Peak Audio w dowolnej z tych aplikacji.",
            color = PeakColors.TextSecondary,
            fontSize = 12.sp,
          )
        }
      }
    }
  }
}
