package com.peakaudio.mobile.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peakaudio.mobile.cloud.SupabaseClient
import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.ui.CloudAccountUiState
import com.peakaudio.mobile.ui.UpdateUiState
import com.peakaudio.mobile.ui.components.PeakGlassCard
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
  cloudState: CloudAccountUiState,
  onSaveSettings: (AppSettings) -> Unit,
  onCheckUpdates: () -> Unit,
  onStartUpdateDownload: () -> Unit,
  onInstallDownloaded: () -> Unit,
  onOpenUpdateDialog: () -> Unit,
  onSignInGmail: (String, String) -> Unit,
  onSignUpGmail: (String, String) -> Unit,
  onSendOtp: (String) -> Unit,
  onVerifyOtp: (String, String) -> Unit,
  onSyncCloudNow: () -> Unit,
  onSignOutCloud: () -> Unit,
  onShowToast: (String) -> Unit,
) {
  val context = LocalContext.current
  val totalAudioBytes = tracks.sumOf { it.fileSizeBytes }
  val totalVideoBytes = tracks.sumOf { t ->
    t.videoPath?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
  }
  val videoCount = tracks.count { t -> t.videoPath?.let { File(it).exists() } == true }
  val avail = updateState.availableUpdate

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

    // Prominent Update Card right at the top of Settings
    SettingsCard(
      title = "Aktualizacja aplikacji",
      icon = Icons.Rounded.SystemUpdate,
      accentBorder = avail != null || updateState.downloadedApkPath != null,
      trailingBadge = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
          StatusBadgeChip(
            text = "v${updateState.currentVersion}",
            bg = PeakColors.SummitGlass,
            fg = PeakColors.TextPrimary,
          )
          StatusBadgeChip(
            text = if (avail != null) "Nowa ${avail.tag}" else "Aktualna",
            bg = if (avail != null) PeakColors.AlpineCyan.copy(alpha = 0.2f) else PeakColors.EmeraldOffline.copy(alpha = 0.18f),
            fg = if (avail != null) PeakColors.AlpineCyan else PeakColors.EmeraldOffline,
          )
        }
      },
    ) {
      Text(
        text = updateState.statusMessage ?: "Sprawdź, czy dostępna jest nowsza wersja Peak Audio.",
        color = if (avail != null) PeakColors.AlpineCyan else PeakColors.TextSecondary,
        fontSize = 12.sp,
      )

      if (updateState.isDownloading) {
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
          progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
          color = PeakColors.AlpineCyan,
          trackColor = PeakColors.SummitGlass,
          modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = "Pobieranie aktualizacji: ${(updateState.downloadProgress * 100).toInt()}%",
          color = PeakColors.AlpineCyan,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
        )
      }

      Spacer(Modifier.height(12.dp))

      when {
        updateState.downloadedApkPath != null -> {
          Button(
            onClick = onInstallDownloaded,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.EmeraldOffline,
              contentColor = PeakColors.Obsidian,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp),
          ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Zainstaluj ${avail?.tag ?: "aktualizację"} teraz",
              fontSize = 14.sp,
              fontWeight = FontWeight.Bold,
            )
          }
        }

        avail != null -> {
          Button(
            onClick = onStartUpdateDownload,
            enabled = !updateState.isDownloading,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp),
          ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              text = if (updateState.isDownloading) "Pobieranie…" else "Aktualizuj do ${avail.tag}",
              fontSize = 14.sp,
              fontWeight = FontWeight.Bold,
            )
          }
          Spacer(Modifier.height(4.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = onOpenUpdateDialog) {
              Text("Co nowego?", color = PeakColors.AlpineCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = onCheckUpdates, enabled = !updateState.isChecking && !updateState.isDownloading) {
              Text("Sprawdź ponownie", color = PeakColors.TextSecondary, fontSize = 12.sp)
            }
          }
        }

        else -> {
          Button(
            onClick = onCheckUpdates,
            enabled = !updateState.isChecking,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp),
          ) {
            if (updateState.isChecking) {
              CircularProgressIndicator(
                color = PeakColors.Obsidian,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text("Sprawdzam aktualizację…", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            } else {
              Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Sprawdź aktualizację", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
          }
        }
      }

      Spacer(Modifier.height(10.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Automatyczne sprawdzanie przy starcie",
          color = PeakColors.TextPrimary,
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        Switch(
          checked = settings.autoCheckUpdates,
          onCheckedChange = { onSaveSettings(settings.copy(autoCheckUpdates = it)) },
          colors = SwitchDefaults.colors(
            checkedThumbColor = PeakColors.Obsidian,
            checkedTrackColor = PeakColors.AlpineCyan,
          ),
        )
      }

      Spacer(Modifier.height(6.dp))
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.OfflinePin,
          contentDescription = null,
          tint = PeakColors.EmeraldOffline,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text = "Aktualizacja nie usuwa pobranych utworów ani playlist.",
          color = PeakColors.TextSecondary,
          fontSize = 11.sp,
        )
      }
    }

    // Gmail Account + Supabase Cloud Sync Card (Telefon <-> PC)
    var gmailInput by remember { mutableStateOf(cloudState.email.orEmpty()) }
    var passwordInput by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }
    var useOtpMode by remember { mutableStateOf(false) }

    SettingsCard(
      title = "Konto Gmail i synchronizacja z PC",
      icon = if (cloudState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
      accentBorder = cloudState.isSignedIn,
      trailingBadge = {
        StatusBadgeChip(
          text = if (cloudState.isSignedIn) "Połączono (Supabase)" else "Offline",
          bg = if (cloudState.isSignedIn) PeakColors.EmeraldOffline.copy(alpha = 0.2f) else PeakColors.SummitGlass,
          fg = if (cloudState.isSignedIn) PeakColors.EmeraldOffline else PeakColors.TextSecondary,
        )
      },
    ) {
      if (cloudState.isSignedIn) {
        Text(
          text = "Zalogowano: ${cloudState.email.orEmpty()}",
          color = PeakColors.AlpineCyan,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = cloudState.syncStage
            ?: cloudState.lastSyncSummary
            ?: "Utwory i playlisty synchronizują się z aplikacją Peak Audio na PC.",
          color = PeakColors.TextSecondary,
          fontSize = 12.sp,
        )
        if (cloudState.isSyncing) {
          Spacer(Modifier.height(8.dp))
          LinearProgressIndicator(
            color = PeakColors.AlpineCyan,
            trackColor = PeakColors.SummitGlass,
            modifier = Modifier
              .fillMaxWidth()
              .height(6.dp)
              .clip(RoundedCornerShape(3.dp)),
          )
        }
        cloudState.authError?.let { err ->
          Spacer(Modifier.height(6.dp))
          Text(err, color = PeakColors.RoseDanger, fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          Button(
            onClick = onSyncCloudNow,
            enabled = !cloudState.isSyncing,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
            modifier = Modifier.weight(1f).height(44.dp),
          ) {
            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (cloudState.isSyncing) "Synchronizuję…" else "Synchronizuj teraz",
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
            )
          }
          OutlinedButton(
            onClick = onSignOutCloud,
            enabled = !cloudState.isSyncing,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.RoseDanger),
            modifier = Modifier.height(44.dp),
          ) {
            Text("Wyloguj", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          }
        }
      } else {
        Text(
          text = "Zaloguj się tym samym Gmailem na telefonie i w aplikacji na PC, aby słuchać swoich utworów i playlist na komputerze.",
          color = PeakColors.TextSecondary,
          fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
          value = gmailInput,
          onValueChange = { gmailInput = it },
          label = { Text("Adres Gmail") },
          placeholder = { Text("twoj.nick@gmail.com", color = PeakColors.TextMuted) },
          leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null, tint = PeakColors.AlpineCyan) },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PeakColors.AlpineCyan,
            unfocusedBorderColor = PeakColors.HairlineBorder,
            focusedTextColor = PeakColors.TextPrimary,
            unfocusedTextColor = PeakColors.TextPrimary,
          ),
          modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = !useOtpMode,
            onClick = { useOtpMode = false },
            label = { Text("Hasło", fontSize = 11.sp) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
              selectedLabelColor = PeakColors.AlpineCyan,
              containerColor = PeakColors.SummitGlass,
              labelColor = PeakColors.TextSecondary,
            ),
          )
          FilterChip(
            selected = useOtpMode,
            onClick = { useOtpMode = true },
            label = { Text("Kod na Gmail (OTP)", fontSize = 11.sp) },
            colors = FilterChipDefaults.filterChipColors(
              selectedContainerColor = PeakColors.AlpineCyan.copy(alpha = 0.2f),
              selectedLabelColor = PeakColors.AlpineCyan,
              containerColor = PeakColors.SummitGlass,
              labelColor = PeakColors.TextSecondary,
            ),
          )
        }
        Spacer(Modifier.height(8.dp))
        if (!useOtpMode) {
          OutlinedTextField(
            value = passwordInput,
            onValueChange = { passwordInput = it },
            label = { Text("Hasło (min. 6 znaków)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = PeakColors.AlpineCyan,
              unfocusedBorderColor = PeakColors.HairlineBorder,
              focusedTextColor = PeakColors.TextPrimary,
              unfocusedTextColor = PeakColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = { onSignInGmail(gmailInput, passwordInput) },
              enabled = !cloudState.isAuthBusy,
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = PeakColors.AlpineCyan,
                contentColor = PeakColors.Obsidian,
              ),
              modifier = Modifier.weight(1f).height(44.dp),
            ) {
              Text(if (cloudState.isAuthBusy) "…" else "Zaloguj się", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
              onClick = { onSignUpGmail(gmailInput, passwordInput) },
              enabled = !cloudState.isAuthBusy,
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
              modifier = Modifier.weight(1f).height(44.dp),
            ) {
              Text("Załóż konto", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        } else {
          OutlinedTextField(
            value = otpInput,
            onValueChange = { otpInput = it },
            label = { Text("Kod z maila Gmail") },
            placeholder = { Text("np. 123456", color = PeakColors.TextMuted) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
              focusedBorderColor = PeakColors.AlpineCyan,
              unfocusedBorderColor = PeakColors.HairlineBorder,
              focusedTextColor = PeakColors.TextPrimary,
              unfocusedTextColor = PeakColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = { onSendOtp(gmailInput) },
              enabled = !cloudState.isAuthBusy,
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = PeakColors.AlpineCyan),
              modifier = Modifier.weight(1f).height(44.dp),
            ) {
              Text("Wyślij kod", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
              onClick = { onVerifyOtp(gmailInput, otpInput) },
              enabled = !cloudState.isAuthBusy,
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = PeakColors.AlpineCyan,
                contentColor = PeakColors.Obsidian,
              ),
              modifier = Modifier.weight(1f).height(44.dp),
            ) {
              Text("Potwierdź kod", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
          }
        }

        Spacer(Modifier.height(6.dp))
        TextButton(
          onClick = {
            runCatching {
              context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SupabaseClient.buildGoogleOAuthUrl())))
            }.onFailure {
              onShowToast("Nie można otworzyć przeglądarki.")
            }
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Lub kontynuuj przez Google (OAuth)", color = PeakColors.SummitIndigo, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        cloudState.authInfo?.let { info ->
          Text(info, color = PeakColors.EmeraldOffline, fontSize = 11.sp)
        }
        cloudState.authError?.let { err ->
          Text(err, color = PeakColors.RoseDanger, fontSize = 11.sp)
        }
      }
    }

    SettingsCard(title = "Wideo editu i okładki", icon = Icons.Rounded.Movie) {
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

    SettingsCard(title = "Widżety na ekran główny", icon = Icons.Rounded.Widgets) {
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

    SettingsCard(title = "Domyślne zapętlanie", icon = Icons.Rounded.RepeatOne) {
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

    SettingsCard(title = "Domyślny tryb pobierania", icon = Icons.Rounded.Download) {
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

    SettingsCard(title = "Odtwarzanie przy wyłączonym telefonie", icon = Icons.Rounded.BatteryChargingFull) {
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

    SettingsCard(title = "Pamięć offline i silnik", icon = Icons.Rounded.Memory) {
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
private fun SettingsCard(
  title: String,
  icon: ImageVector,
  accentBorder: Boolean = false,
  trailingBadge: (@Composable () -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  PeakGlassCard(accentBorder = accentBorder, cornerRadius = 18.dp) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PeakColors.AlpineCyan,
            modifier = Modifier.size(18.dp),
          )
          Text(title, color = PeakColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        trailingBadge?.invoke()
      }
      Spacer(Modifier.height(10.dp))
      content()
    }
  }
}

@Composable
private fun StatusBadgeChip(text: String, bg: Color, fg: Color) {
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(8.dp))
      .background(bg)
      .padding(horizontal = 7.dp, vertical = 3.dp),
  ) {
    Text(text = text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
