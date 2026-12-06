package com.peakaudio.mobile.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.download.MediaExtractorAudioConverter
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.theme.PeakColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CoverFramePickerDialog(
  track: Track,
  onDismiss: () -> Unit,
  onSelectFrameMs: (Long) -> Unit,
) {
  val videoPath = track.videoPath
  if (videoPath == null) {
    onDismiss()
    return
  }

  val totalDurationMs = track.durationMs.coerceAtLeast(1500L)
  var selectedMs by remember(track.id) {
    mutableLongStateOf(track.coverFrameMs ?: (totalDurationMs / 4L))
  }
  var filmstrip by remember(track.id) { mutableStateOf<List<Pair<Long, Bitmap>>>(emptyList()) }
  var previewBitmap by remember(track.id) { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(videoPath) {
    val frames = withContext(Dispatchers.IO) {
      MediaExtractorAudioConverter.extractFilmstripThumbnails(File(videoPath), count = 8)
    }
    filmstrip = frames
  }

  LaunchedEffect(videoPath, selectedMs) {
    val bmp = withContext(Dispatchers.IO) {
      val retriever = MediaMetadataRetriever()
      try {
        retriever.setDataSource(videoPath)
        retriever.getFrameAtTime(selectedMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
          ?: retriever.getFrameAtTime(selectedMs * 1000L, MediaMetadataRetriever.OPTION_PREVIOUS_SYNC)
      } catch (_: Exception) {
        null
      } finally {
        runCatching { retriever.release() }
      }
    }
    previewBitmap = bmp
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = PeakColors.DeepSlate,
    title = {
      Text("Wybierz okładkę z editu", color = PeakColors.TextPrimary, fontWeight = FontWeight.Bold)
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(
          modifier = Modifier
            .size(190.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(PeakColors.Obsidian)
            .border(1.dp, PeakColors.HairlineBorder, RoundedCornerShape(18.dp)),
          contentAlignment = Alignment.Center,
        ) {
          val bmp = previewBitmap
          if (bmp != null) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = "Podgląd klatki",
              contentScale = ContentScale.Crop,
              modifier = Modifier.size(190.dp),
            )
          } else {
            Text("Ładuję klatkę…", color = PeakColors.TextSecondary, fontSize = 12.sp)
          }
        }

        Text(
          text = "Klatka: ${formatDuration(selectedMs)} / ${formatDuration(totalDurationMs)}",
          color = PeakColors.AlpineCyan,
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
        )

        Slider(
          value = selectedMs.toFloat(),
          onValueChange = { selectedMs = it.toLong() },
          valueRange = 0f..totalDurationMs.toFloat(),
          colors = SliderDefaults.colors(
            thumbColor = PeakColors.AlpineCyan,
            activeTrackColor = PeakColors.AlpineCyan,
            inactiveTrackColor = PeakColors.HairlineBorder,
          ),
          modifier = Modifier.fillMaxWidth(),
        )

        if (filmstrip.isNotEmpty()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            filmstrip.forEach { (tMs, thumb) ->
              val near = kotlin.math.abs(tMs - selectedMs) < (totalDurationMs / 10L)
              Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(width = 56.dp, height = 74.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .border(
                    width = if (near) 2.dp else 1.dp,
                    color = if (near) PeakColors.AlpineCyan else PeakColors.HairlineBorder,
                    shape = RoundedCornerShape(8.dp),
                  )
                  .clickable { selectedMs = tMs },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSelectFrameMs(selectedMs) },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = PeakColors.AlpineCyan,
          contentColor = PeakColors.Obsidian,
        ),
      ) {
        Text("Ustaw jako okładkę", fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Anuluj", color = PeakColors.TextSecondary)
      }
    },
  )
}
