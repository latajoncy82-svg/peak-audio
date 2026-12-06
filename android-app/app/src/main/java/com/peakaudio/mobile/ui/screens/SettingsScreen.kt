package com.peakaudio.mobile.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.theme.PeakColors

@Composable
fun SettingsScreen(
  settings: AppSettings,
  tracks: List<Track>,
  rustCoreInfo: String,
  onSaveSettings: (AppSettings) -> Unit,
) {
  val context = LocalContext.current
  val totalBytes = tracks.sumOf { it.fileSizeBytes }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 140.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = "Ustawienia",
      color = PeakColors.TextPrimary,
      fontSize = 24.sp,
      fontWeight = FontWeight.ExtraBold,
    )

    SettingsCard(title = "Domyślne zapętlanie") {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RepeatUiMode.entries.forEach { mode ->
          FilterChip(
            selected = settings.defaultRepeatMode == mode.key,
            onClick = { onSaveSettings(settings.copy(defaultRepeatMode = mode.key)) },
            label = { Text(mode.label.replace("W kółko: ", ""), fontSize = 11.sp) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
              selectedLabelColor = PeakColors.AlpineCyan,
              containerColor = PeakColors.SummitGlass,
              labelColor = PeakColors.TextSecondary,
            ),
          )
        }
      }
    }

    SettingsCard(title = "Domyślny tryb pobierania z TikToka") {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DownloadMode.entries.forEach { mode ->
          FilterChip(
            selected = settings.defaultDownloadMode == mode.key,
            onClick = { onSaveSettings(settings.copy(defaultDownloadMode = mode.key)) },
            label = { Text(mode.label, fontSize = 12.sp) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
              selectedLabelColor = PeakColors.AlpineCyan,
              containerColor = PeakColors.SummitGlass,
              labelColor = PeakColors.TextSecondary,
            ),
          )
        }
      }
    }

    SettingsCard(title = "Odtwarzanie przy wyłączonym telefonie") {
      Text(
        text = "Peak Audio używa usługi Media3 w tle (Foreground Service + WakeLock). Jeśli Twój telefon agresywnie usypia aplikacje po zablokowaniu ekranu, ustaw baterię na \"Bez ograniczeń\".",
        color = PeakColors.TextSecondary,
        fontSize = 12.sp,
      )
      Spacer(Modifier.height(10.dp))
      OutlinedButton(
        onClick = {
          runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
          }
        },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
      ) {
        Text("Otwórz ustawienia baterii", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
      }
    }

    SettingsCard(title = "Pamięć offline i silnik") {
      InfoRow("Zapisane utwory offline", "${tracks.size} plików (${formatBytes(totalBytes)})")
      InfoRow("Natywny silnik", rustCoreInfo)
      InfoRow("Odtwarzacz w tle", "AndroidX Media3 ExoPlayer + WakeLock")
      InfoRow("Studio", "PEAK LABS · Mikołaj Grynienko")
    }
  }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
  Surface(
    shape = RoundedCornerShape(18.dp),
    color = PeakColors.DeepSlate,
    border = BorderStroke(1.dp, PeakColors.HairlineBorder),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(title, color = PeakColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
      Spacer(Modifier.height(10.dp))
      content()
    }
  }
}

@Composable
private fun InfoRow(label: String, value: String) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, color = PeakColors.TextSecondary, fontSize = 12.sp)
    Text(value, color = PeakColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
  }
}
