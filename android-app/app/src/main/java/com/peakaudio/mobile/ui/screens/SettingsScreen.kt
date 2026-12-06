package com.peakaudio.mobile.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.UpdateUiState
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.theme.PeakColors
import com.peakaudio.mobile.widget.PeakAudioMiniWidgetProvider
import com.peakaudio.mobile.widget.PeakAudioPlayerWidgetProvider
import java.io.File

@Composable
fun SettingsScreen(
  settings: AppSettings,
  tracks: List<Track>,
  rustCoreInfo: String,
  updateState: UpdateUiState,
  onSaveSettings: (AppSettings) -> Unit,
  onCheckUpdates: () -> Unit,
  onOpenUpdateDialog: () -> Unit,
  onShowToast: (String) -> Unit,
) {
  val context = LocalContext.current
  val totalAudioBytes = tracks.sumOf { it.fileSizeBytes }
  val totalVideoBytes = tracks.sumOf { t ->
    t.videoPath?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
  }
  val videoCount = tracks.count { t -> t.videoPath?.let { File(it).exists() } == true }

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

    SettingsCard(title = "Wideo editu i okładki") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
          Text(
            text = "Pobieraj edit w niskiej jakości z dźwiękiem",
            color = PeakColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Zachowuje lekki plik MP4 editu do odtwarzania w playerze oraz wyboru własnej klatki okładki.",
            color = PeakColors.TextSecondary,
            fontSize = 11.sp,
          )
        }
        Switch(
          checked = settings.saveEditVideo,
          onCheckedChange = { onSaveSettings(settings.copy(saveEditVideo = it)) },
          colors = SwitchDefaults.colors(
            checkedThumbColor = PeakColors.Obsidian,
            checkedTrackColor = PeakColors.AlpineCyan,
          ),
        )
      }

      Spacer(Modifier.height(12.dp))
      Text(
        text = "Domyślny widok w odtwarzaczu",
        color = PeakColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
      )
      Spacer(Modifier.height(6.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerVisualMode.entries.forEach { mode ->
          FilterChip(
            selected = settings.playerVisualMode == mode.key,
            onClick = { onSaveSettings(settings.copy(playerVisualMode = mode.key)) },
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

    SettingsCard(title = "Widżety na ekran główny") {
      Text(
        text = "Dodaj elegancki widżet Peak Audio na pulpit telefonu, aby sterować odtwarzaniem w kółko bez otwierania aplikacji.",
        color = PeakColors.TextSecondary,
        fontSize = 12.sp,
      )
      Spacer(Modifier.height(10.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
          onClick = {
            requestPinWidget(context, PeakAudioPlayerWidgetProvider::class.java, onShowToast)
          },
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
          modifier = Modifier.weight(1f),
        ) {
          Text("Karta 4×2", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
          onClick = {
            requestPinWidget(context, PeakAudioMiniWidgetProvider::class.java, onShowToast)
          },
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
          modifier = Modifier.weight(1f),
        ) {
          Text("Pasek mini 4×1", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
      }
    }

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

    SettingsCard(title = "Domyślny tryb pobierania") {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DownloadMode.entries.forEach { mode ->
          FilterChip(
            selected = settings.defaultDownloadMode == mode.key,
            onClick = { onSaveSettings(settings.copy(defaultDownloadMode = mode.key)) },
            label = { Text(mode.label, fontSize = 11.sp) },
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
        text = "Peak Audio używa usługi Media3 w tle (Foreground Service + WakeLock). Jeśli telefon usypia aplikacje po zablokowaniu ekranu, ustaw baterię na \"Bez ograniczeń\".",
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

    SettingsCard(title = "Aktualizacje aplikacji") {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
          Text(
            text = "Automatyczne sprawdzanie aktualizacji",
            color = PeakColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = updateState.statusMessage ?: "Zainstalowana wersja: v${updateState.currentVersion}",
            color = if (updateState.availableUpdate != null) PeakColors.AlpineCyan else PeakColors.TextSecondary,
            fontSize = 11.sp,
          )
        }
        Switch(
          checked = settings.autoCheckUpdates,
          onCheckedChange = { onSaveSettings(settings.copy(autoCheckUpdates = it)) },
          colors = SwitchDefaults.colors(
            checkedThumbColor = PeakColors.Obsidian,
            checkedTrackColor = PeakColors.AlpineCyan,
          ),
        )
      }
      Spacer(Modifier.height(10.dp))
      val avail = updateState.availableUpdate
      if (avail != null) {
        Button(
          onClick = onOpenUpdateDialog,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = PeakColors.AlpineCyan,
            contentColor = PeakColors.Obsidian,
          ),
        ) {
          Text("Aktualizuj do ${avail.tag}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      } else {
        OutlinedButton(
          onClick = onCheckUpdates,
          enabled = !updateState.isChecking,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
        ) {
          Text(
            text = if (updateState.isChecking) "Sprawdzam…" else "Sprawdź aktualizacje teraz",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }

    SettingsCard(title = "Pamięć offline i silnik") {
      InfoRow("Wersja aplikacji", "v${updateState.currentVersion}")
      InfoRow("Pliki audio offline", "${tracks.size} utworów (${formatBytes(totalAudioBytes)})")
      InfoRow("Pobrane edity wideo", "$videoCount klipów (${formatBytes(totalVideoBytes)})")
      InfoRow("Platformy", "TikTok · Instagram · YT Shorts")
      InfoRow("Natywny silnik", rustCoreInfo)
      InfoRow("Studio", "PEAK LABS · Mikołaj Grynienko")
    }
  }
}

private fun requestPinWidget(
  context: Context,
  providerClass: Class<*>,
  onShowToast: (String) -> Unit,
) {
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    val mgr = AppWidgetManager.getInstance(context)
    if (mgr.isRequestPinAppWidgetSupported) {
      val ok = mgr.requestPinAppWidget(ComponentName(context, providerClass), null, null)
      if (!ok) {
        onShowToast("Dodaj widżet Peak Audio przytrzymując pusty ekran główny.")
      }
      return
    }
  }
  onShowToast("Przytrzymaj pusty ekran główny i wybierz Widżety → Peak Audio.")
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
