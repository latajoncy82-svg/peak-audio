package com.peakaudio.mobile.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.ui.components.PeakAuroraBackground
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
          NavigationBar(
            containerColor = PeakColors.DeepSlate.copy(alpha = 0.94f),
            tonalElevation = 0.dp,
          ) {
            AppTab.entries.forEach { tab ->
              val icon = when (tab) {
                AppTab.LIBRARY -> Icons.Rounded.LibraryMusic
                AppTab.DOWNLOAD -> Icons.Rounded.Download
                AppTab.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
                AppTab.SETTINGS -> Icons.Rounded.Settings
              }
              NavigationBarItem(
                selected = activeTab == tab,
                onClick = { viewModel.selectTab(tab) },
                icon = { Icon(icon, contentDescription = tab.label) },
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
      Box(
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .padding(bottom = innerPadding.calculateBottomPadding()),
      ) {
        when (activeTab) {
          AppTab.LIBRARY -> LibraryScreen(
            tracks = filteredTracks,
            allTracksCount = libraryState.tracks.size,
            playlists = libraryState.playlists,
            searchQuery = searchQuery,
            platformFilter = platformFilter,
            currentTrackId = playback.currentTrackId,
            isPlaying = playback.isPlaying,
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
            onSaveSettings = viewModel::saveSettings,
            onShowToast = viewModel::showToast,
          )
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
  }
}
