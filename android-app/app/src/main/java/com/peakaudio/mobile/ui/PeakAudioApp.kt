package com.peakaudio.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.ui.components.PeakAuroraBackground
import com.peakaudio.mobile.ui.components.formatBytes
import com.peakaudio.mobile.ui.screens.DownloadScreen
import com.peakaudio.mobile.ui.screens.LibraryScreen
import com.peakaudio.mobile.ui.screens.MiniPlayerBar
import com.peakaudio.mobile.ui.screens.NowPlayingSheet
import com.peakaudio.mobile.ui.screens.PlaylistsScreen
import com.peakaudio.mobile.ui.screens.SettingsScreen
import com.peakaudio.mobile.ui.theme.PeakColors

@Composable
fun PeakAudioApp(viewModel: PeakAudioViewModel) {
  val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
  val filteredTracks by viewModel.filteredTracks.collectAsStateWithLifecycle()
  val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
  val platformFilter by viewModel.platformFilter.collectAsStateWithLifecycle()
  val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
  val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
  val selectedPlaylistId by viewModel.selectedPlaylistId.collectAsStateWithLifecycle()
  val playback by viewModel.playbackState.collectAsStateWithLifecycle()
  val nowPlayingExpanded by viewModel.nowPlayingExpanded.collectAsStateWithLifecycle()
  val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
  val updateState by viewModel.updateState.collectAsStateWithLifecycle()
  val cloudState by viewModel.cloudState.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(toastMessage) {
    val msg = toastMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearToast()
  }

  val currentTrack = remember(playback.currentTrackId, libraryState.tracks) {
    libraryState.tracks.firstOrNull { it.id == playback.currentTrackId }
  }

  val visualMode = remember(libraryState.settings.playerVisualMode) {
    if (libraryState.settings.playerVisualMode == PlayerVisualMode.COVER_ONLY.key) {
      PlayerVisualMode.COVER_ONLY
    } else {
      PlayerVisualMode.FULL_EDIT
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    PeakAuroraBackground()

    Scaffold(
      containerColor = Color.Transparent,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      bottomBar = {
        Column(modifier = Modifier.navigationBarsPadding()) {
          if (currentTrack != null && !nowPlayingExpanded) {
            MiniPlayerBar(
              track = currentTrack,
              playback = playback,
              onExpand = { viewModel.openNowPlaying(true) },
              onTogglePlayPause = viewModel::togglePlayPause,
              onCycleRepeat = viewModel::cycleRepeatMode,
            )
          }
          HorizontalDivider(color = PeakColors.HairlineBorder, thickness = 1.dp)
          NavigationBar(
            containerColor = PeakColors.DeepSlate.copy(alpha = 0.96f),
            tonalElevation = 0.dp,
          ) {
            AppTab.entries.forEach { tab ->
              val icon = when (tab) {
                AppTab.LIBRARY -> Icons.Rounded.LibraryMusic
                AppTab.DOWNLOAD -> Icons.Rounded.Download
                AppTab.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                AppTab.SETTINGS -> Icons.Rounded.Settings
              }
              val showUpdateDot = tab == AppTab.SETTINGS && updateState.availableUpdate != null
              NavigationBarItem(
                selected = activeTab == tab,
                onClick = { viewModel.selectTab(tab) },
                icon = {
                  Box {
                    Icon(icon, contentDescription = tab.label)
                    if (showUpdateDot) {
                      Box(
                        modifier = Modifier
                          .align(Alignment.TopEnd)
                          .size(7.dp)
                          .background(PeakColors.AlpineCyan, CircleShape),
                      )
                    }
                  }
                },
                label = { Text(tab.label, fontSize = 11.sp) },
                colors = NavigationBarItemDefaults.colors(
                  selectedIconColor = PeakColors.AlpineCyan,
                  selectedTextColor = PeakColors.AlpineCyan,
                  indicatorColor = PeakColors.SummitGlass,
                  unselectedIconColor = PeakColors.TextSecondary,
                  unselectedTextColor = PeakColors.TextSecondary,
                ),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .padding(bottom = innerPadding.calculateBottomPadding()),
      ) {
        val avail = updateState.availableUpdate
        if (avail != null && !updateState.dismissedBanner) {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = PeakColors.ElevatedGlass,
            border = BorderStroke(1.dp, PeakColors.AlpineCyan.copy(alpha = 0.6f)),
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 6.dp)
              .clickable { viewModel.openUpdateDialog(true) },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = PeakColors.AlpineCyan,
                modifier = Modifier.size(20.dp),
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Dostępna aktualizacja ${avail.tag}",
                  color = PeakColors.TextPrimary,
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                )
                Text(
                  text = if (updateState.isDownloading) {
                    "Pobieranie ${(updateState.downloadProgress * 100).toInt()}%…"
                  } else {
                    "Dotknij, aby pobrać i zainstalować"
                  },
                  color = PeakColors.AlpineCyan,
                  fontSize = 11.sp,
                )
              }
              IconButton(
                onClick = viewModel::dismissUpdateBanner,
                modifier = Modifier.size(28.dp),
              ) {
                Icon(Icons.Rounded.Close, contentDescription = "Ukryj", tint = PeakColors.TextSecondary, modifier = Modifier.size(16.dp))
              }
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          when (activeTab) {
          AppTab.LIBRARY -> LibraryScreen(
            tracks = filteredTracks,
            allTracksCount = libraryState.tracks.size,
            playlists = libraryState.playlists,
            searchQuery = searchQuery,
            platformFilter = platformFilter,
            currentTrackId = playback.currentTrackId,
            isPlaying = playback.isPlaying,
            cloudState = cloudState,
            onCloudPillClick = {
              if (cloudState.isSignedIn) {
                viewModel.syncCloudNow(manual = true)
              } else {
                viewModel.selectTab(AppTab.SETTINGS)
              }
            },
            onSearchChange = viewModel::updateSearchQuery,
            onPlatformFilterChange = viewModel::updatePlatformFilter,
            onPlayInLoop = { track -> viewModel.playTrackInLoop(track, filteredTracks) },
            onTogglePlayPause = viewModel::togglePlayPause,
            onRenameTrack = viewModel::renameTrack,
            onDeleteTrack = viewModel::deleteTrack,
            onAddTrackToPlaylist = viewModel::addTrackToPlaylist,
            onUpdateCoverFromFrame = viewModel::updateTrackCoverFromEdit,
            onImportUri = viewModel::importLocalFile,
            onGoToDownload = { viewModel.selectTab(AppTab.DOWNLOAD) },
          )

          AppTab.DOWNLOAD -> DownloadScreen(
            state = downloadState,
            playlists = libraryState.playlists,
            onUrlChange = viewModel::updateDownloadUrl,
            onCustomTitleChange = viewModel::updateCustomTitle,
            onModeChange = viewModel::updateDownloadMode,
            onSaveEditVideoChange = viewModel::updateSaveEditVideoInDownload,
            onTargetPlaylistChange = viewModel::updateTargetPlaylist,
            onStartDownload = viewModel::startMediaDownload,
            onPlayTrackInLoop = { track -> viewModel.playTrackInLoop(track) },
            onUpdateCoverFromFrame = viewModel::updateTrackCoverFromEdit,
          )

          AppTab.PLAYLISTS -> PlaylistsScreen(
            playlists = libraryState.playlists,
            allTracks = libraryState.tracks,
            selectedPlaylistId = selectedPlaylistId,
            onOpenPlaylist = viewModel::openPlaylistDetail,
            onCreatePlaylist = viewModel::createPlaylist,
            onRenamePlaylist = viewModel::renamePlaylist,
            onDeletePlaylist = viewModel::deletePlaylist,
            onPlayPlaylist = viewModel::playPlaylist,
            onAddTrackToPlaylist = viewModel::addTrackToPlaylist,
            onRemoveTrackFromPlaylist = viewModel::removeTrackFromPlaylist,
            onMoveTrackInPlaylist = viewModel::moveTrackInPlaylist,
          )

          AppTab.SETTINGS -> SettingsScreen(
            settings = libraryState.settings,
            tracks = libraryState.tracks,
            rustCoreInfo = viewModel.rustCoreInfo,
            updateState = updateState,
            cloudState = cloudState,
            onSaveSettings = viewModel::saveSettings,
            onCheckUpdates = { viewModel.checkForUpdates(manual = true) },
            onStartUpdateDownload = viewModel::startUpdateDownload,
            onInstallDownloaded = viewModel::triggerInstallDownloadedApk,
            onOpenUpdateDialog = { viewModel.openUpdateDialog(true) },
            onSignInGmail = viewModel::signInWithGmail,
            onSignUpGmail = viewModel::signUpWithGmail,
            onSendOtp = viewModel::sendGmailOtp,
            onVerifyOtp = viewModel::verifyGmailOtp,
            onSyncCloudNow = { viewModel.syncCloudNow(manual = true) },
            onSignOutCloud = viewModel::signOutCloud,
            onShowToast = viewModel::showToast,
          )
        }
        }
      }
    }

    AnimatedVisibility(
      visible = nowPlayingExpanded && currentTrack != null,
      enter = slideInVertically { it },
      exit = slideOutVertically { it },
      modifier = Modifier.align(Alignment.BottomCenter),
    ) {
      if (currentTrack != null) {
        NowPlayingSheet(
          track = currentTrack,
          playback = playback,
          allTracks = libraryState.tracks,
          playlists = libraryState.playlists,
          visualMode = visualMode,
          onSelectVisualMode = viewModel::setPlayerVisualMode,
          onUpdateCoverFromFrame = viewModel::updateTrackCoverFromEdit,
          onClose = { viewModel.openNowPlaying(false) },
          onTogglePlayPause = viewModel::togglePlayPause,
          onSeekTo = viewModel::seekTo,
          onNext = viewModel::skipNext,
          onPrevious = viewModel::skipPrevious,
          onCycleRepeat = viewModel::cycleRepeatMode,
          onToggleShuffle = viewModel::toggleShuffle,
          onSelectSpeed = viewModel::setPlaybackSpeed,
          onSetSleepTimer = viewModel::setSleepTimer,
          onAddToPlaylist = viewModel::addTrackToPlaylist,
          onJumpToQueueIndex = viewModel::jumpToQueueIndex,
        )
      }
    }

    val pendingUpdate = updateState.availableUpdate
    if (updateState.dialogOpen && pendingUpdate != null) {
      AlertDialog(
        onDismissRequest = { viewModel.openUpdateDialog(false) },
        containerColor = PeakColors.DeepSlate,
        title = {
          Text("Aktualizacja ${pendingUpdate.tag}", color = PeakColors.TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = "Zainstalowana: v${updateState.currentVersion} → Nowa: ${pendingUpdate.tag}" +
                if (pendingUpdate.apkSizeBytes > 0L) " (${formatBytes(pendingUpdate.apkSizeBytes)})" else "",
              color = PeakColors.AlpineCyan,
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
            )
            if (pendingUpdate.changelog.isNotBlank()) {
              Text(
                text = pendingUpdate.changelog.take(600),
                color = PeakColors.TextSecondary,
                fontSize = 12.sp,
              )
            }
            if (updateState.isDownloading) {
              LinearProgressIndicator(
                progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
                color = PeakColors.AlpineCyan,
                trackColor = PeakColors.SummitGlass,
                modifier = Modifier.fillMaxWidth().height(8.dp),
              )
              Text(
                text = "Pobieranie: ${(updateState.downloadProgress * 100).toInt()}%",
                color = PeakColors.AlpineCyan,
                fontSize = 12.sp,
              )
            }
          }
        },
        confirmButton = {
          val downloaded = updateState.downloadedApkPath != null
          Button(
            onClick = {
              if (downloaded) viewModel.triggerInstallDownloadedApk() else viewModel.startUpdateDownload()
            },
            enabled = !updateState.isDownloading,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = PeakColors.AlpineCyan,
              contentColor = PeakColors.Obsidian,
            ),
          ) {
            Text(
              text = when {
                updateState.isDownloading -> "Pobieram…"
                downloaded -> "Zainstaluj teraz"
                else -> "Pobierz i zainstaluj"
              },
              fontWeight = FontWeight.Bold,
            )
          }
        },
        dismissButton = {
          TextButton(onClick = { viewModel.openUpdateDialog(false) }) {
            Text("Później", color = PeakColors.TextSecondary)
          }
        },
      )
    }
  }
}
