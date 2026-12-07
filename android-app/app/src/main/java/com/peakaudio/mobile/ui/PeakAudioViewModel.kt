package com.peakaudio.mobile.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peakaudio.mobile.cloud.SignUpOutcome
import com.peakaudio.mobile.cloud.SupabaseClient
import com.peakaudio.mobile.download.MediaExtractorAudioConverter
import com.peakaudio.mobile.download.TikTokAudioDownloader
import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.AppUpdateInfo
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.LibraryState
import com.peakaudio.mobile.model.PlayerVisualMode
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.nativecore.RustCoreBridge
import com.peakaudio.mobile.player.PlaybackUiState
import com.peakaudio.mobile.player.PlayerController
import com.peakaudio.mobile.update.AppUpdater
import com.peakaudio.mobile.widget.PeakWidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class DownloadUiState(
  val urlInput: String = "",
  val detectedPlatform: String? = null,
  val customTitle: String = "",
  val mode: DownloadMode = DownloadMode.MUSIC,
  val saveEditVideo: Boolean = true,
  val targetPlaylistId: String? = null,
  val isDownloading: Boolean = false,
  val progress: Float = 0f,
  val stageLabel: String = "",
  val lastDownloadedTrack: Track? = null,
  val errorMessage: String? = null,
)

data class UpdateUiState(
  val currentVersion: String = "2.0.0",
  val availableUpdate: AppUpdateInfo? = null,
  val isChecking: Boolean = false,
  val isDownloading: Boolean = false,
  val downloadProgress: Float = 0f,
  val downloadedApkPath: String? = null,
  val statusMessage: String? = null,
  val dialogOpen: Boolean = false,
  val dismissedBanner: Boolean = false,
)

data class CloudAccountUiState(
  val email: String? = null,
  val isSignedIn: Boolean = false,
  val isAuthBusy: Boolean = false,
  val isSyncing: Boolean = false,
  val syncStage: String? = null,
  val lastSyncSummary: String? = null,
  val authError: String? = null,
  val authInfo: String? = null,
)

enum class AppTab(val label: String) {
  LIBRARY("Biblioteka"),
  DOWNLOAD("Pobierz"),
  PLAYLISTS("Playlisty"),
  SETTINGS("Ustawienia"),
}

class PeakAudioViewModel(application: Application) : AndroidViewModel(application) {
  private val app = application
  private val dbPath = File(app.filesDir, "peak_audio_db.json").absolutePath
  private val playerController = PlayerController(app)

  private val _libraryState = MutableStateFlow(LibraryState())
  val libraryState: StateFlow<LibraryState> = _libraryState.asStateFlow()

  private val _filteredTracks = MutableStateFlow<List<Track>>(emptyList())
  val filteredTracks: StateFlow<List<Track>> = _filteredTracks.asStateFlow()

  private val _searchQuery = MutableStateFlow("")
  val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

  private val _platformFilter = MutableStateFlow<String?>(null)
  val platformFilter: StateFlow<String?> = _platformFilter.asStateFlow()

  private val _downloadState = MutableStateFlow(DownloadUiState())
  val downloadState: StateFlow<DownloadUiState> = _downloadState.asStateFlow()

  private val _activeTab = MutableStateFlow(AppTab.LIBRARY)
  val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

  private val _selectedPlaylistId = MutableStateFlow<String?>(null)
  val selectedPlaylistId: StateFlow<String?> = _selectedPlaylistId.asStateFlow()

  private val _nowPlayingExpanded = MutableStateFlow(false)
  val nowPlayingExpanded: StateFlow<Boolean> = _nowPlayingExpanded.asStateFlow()

  private val _toastMessage = MutableStateFlow<String?>(null)
  val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

  private val _updateState = MutableStateFlow(
    UpdateUiState(currentVersion = AppUpdater.getInstalledVersionName(app))
  )
  val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

  private val _cloudState = MutableStateFlow(CloudAccountUiState())
  val cloudState: StateFlow<CloudAccountUiState> = _cloudState.asStateFlow()

  val playbackState: StateFlow<PlaybackUiState> = playerController.uiState

  val rustCoreInfo: String = runCatching { RustCoreBridge.nativeCoreVersion() }
    .getOrElse { "Rust Core" }

  init {
    viewModelScope.launch(Dispatchers.IO) {
      val loaded = RustCoreBridge.loadState(dbPath)
      _libraryState.value = loaded
      applyFilters(loaded.tracks, _searchQuery.value, _platformFilter.value)
      val defaultMode = if (loaded.settings.defaultDownloadMode == DownloadMode.VIDEO_AUDIO.key) {
        DownloadMode.VIDEO_AUDIO
      } else {
        DownloadMode.MUSIC
      }
      _downloadState.update {
        it.copy(
          mode = defaultMode,
          saveEditVideo = loaded.settings.saveEditVideo,
        )
      }
      val defaultRepeat = RepeatUiMode.entries.firstOrNull {
        it.key == loaded.settings.defaultRepeatMode
      } ?: RepeatUiMode.ONE
      playerController.setRepeatMode(defaultRepeat)
      playerController.setPlaybackSpeed(loaded.settings.playbackSpeed)
      PeakWidgetUpdater.refreshAll(app)
      AppUpdater.cleanupOldApks(app)
      if (loaded.settings.autoCheckUpdates) {
        checkForUpdates(manual = false)
      }
      val savedCloud = SupabaseClient.loadSession(app)
      if (savedCloud != null) {
        _cloudState.update {
          it.copy(
            isSignedIn = true,
            email = savedCloud.email,
          )
        }
        syncCloudNow(manual = false)
      }
    }
  }

  fun selectTab(tab: AppTab) {
    _activeTab.value = tab
    if (tab != AppTab.PLAYLISTS) {
      _selectedPlaylistId.value = null
    }
  }

  fun openNowPlaying(open: Boolean) {
    _nowPlayingExpanded.value = open
  }

  fun clearToast() {
    _toastMessage.value = null
  }

  fun showToast(msg: String) {
    _toastMessage.value = msg
  }

  fun handleSharedText(text: String) {
    val src = RustCoreBridge.extractMediaSourceResult(text).getOrNull()
    val nextInput = src?.url ?: text.trim()
    _downloadState.update {
      it.copy(
        urlInput = nextInput,
        detectedPlatform = src?.platform,
        errorMessage = null,
        lastDownloadedTrack = null,
      )
    }
    _activeTab.value = AppTab.DOWNLOAD
  }

  fun updateSearchQuery(query: String) {
    _searchQuery.value = query
    viewModelScope.launch(Dispatchers.IO) {
      applyFilters(_libraryState.value.tracks, query, _platformFilter.value)
    }
  }

  fun updatePlatformFilter(platform: String?) {
    _platformFilter.value = platform
    viewModelScope.launch(Dispatchers.IO) {
      applyFilters(_libraryState.value.tracks, _searchQuery.value, platform)
    }
  }

  private fun applyFilters(allTracks: List<Track>, query: String, platform: String?) {
    val searched = if (query.isBlank()) {
      allTracks
    } else {
      RustCoreBridge.searchTracks(dbPath, query)
    }
    _filteredTracks.value = if (platform == null) {
      searched
    } else {
      searched.filter { it.platform == platform }
    }
  }

  fun updateDownloadUrl(url: String) {
    val detected = RustCoreBridge.extractMediaSourceResult(url).getOrNull()?.platform
    _downloadState.update {
      it.copy(urlInput = url, detectedPlatform = detected, errorMessage = null)
    }
  }

  fun updateCustomTitle(title: String) {
    _downloadState.update { it.copy(customTitle = title) }
  }

  fun updateDownloadMode(mode: DownloadMode) {
    _downloadState.update { it.copy(mode = mode) }
  }

  fun updateSaveEditVideoInDownload(enabled: Boolean) {
    _downloadState.update { it.copy(saveEditVideo = enabled) }
  }

  fun updateTargetPlaylist(playlistId: String?) {
    _downloadState.update { it.copy(targetPlaylistId = playlistId) }
  }

  fun startMediaDownload() {
    val snapshot = _downloadState.value
    if (snapshot.isDownloading) return
    if (snapshot.urlInput.isBlank()) {
      _downloadState.update {
        it.copy(errorMessage = "Wklej link z TikToka, Instagrama lub YouTube Shorts.")
      }
      return
    }

    viewModelScope.launch {
      _downloadState.update {
        it.copy(
          isDownloading = true,
          progress = 0.04f,
          stageLabel = "Uruchamiam pobieranie…",
          errorMessage = null,
          lastDownloadedTrack = null,
        )
      }

      val result = TikTokAudioDownloader.downloadMedia(
        context = app,
        dbPath = dbPath,
        rawInput = snapshot.urlInput,
        mode = snapshot.mode,
        saveEditVideo = snapshot.saveEditVideo,
        customTitle = snapshot.customTitle,
        targetPlaylistId = snapshot.targetPlaylistId,
      ) { progress ->
        _downloadState.update {
          it.copy(progress = progress.fraction, stageLabel = progress.stageLabel)
        }
      }

      result.onSuccess { track ->
        refreshFromStore()
        _downloadState.update {
          it.copy(
            isDownloading = false,
            progress = 1f,
            stageLabel = "Zapisano offline!",
            lastDownloadedTrack = track,
            urlInput = "",
            detectedPlatform = null,
            customTitle = "",
          )
        }
        _toastMessage.value = "Pobrano offline: ${track.title}"
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }.onFailure { err ->
        _downloadState.update {
          it.copy(
            isDownloading = false,
            progress = 0f,
            stageLabel = "",
            errorMessage = err.message ?: "Błąd pobierania.",
          )
        }
      }
    }
  }

  fun importLocalFile(uri: Uri) {
    viewModelScope.launch {
      val result = TikTokAudioDownloader.importLocalAudio(app, dbPath, uri)
      result.onSuccess { track ->
        refreshFromStore()
        _toastMessage.value = "Dodano lokalny plik: ${track.title}"
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }.onFailure { err ->
        _toastMessage.value = "Nie udało się zaimportować: ${err.message}"
      }
    }
  }

  fun updateTrackCoverFromEdit(track: Track, frameMs: Long) {
    val vPath = track.videoPath ?: return
    val videoFile = File(vPath)
    if (!videoFile.exists()) {
      _toastMessage.value = "Brak pliku wideo dla tego utworu."
      return
    }
    viewModelScope.launch(Dispatchers.IO) {
      val coversDir = File(app.filesDir, "covers").apply { mkdirs() }
      val dest = File(coversDir, "${track.id}_${System.currentTimeMillis()}.jpg")
      val ok = MediaExtractorAudioConverter.extractFrameToJpeg(videoFile, frameMs, dest)
      if (!ok) {
        dest.delete()
        _toastMessage.value = "Nie udało się wyodrębnić klatki z wideo."
        return@launch
      }
      // Clean old cover file if it differs
      track.coverPath?.let { oldPath ->
        if (oldPath != dest.absolutePath) {
          runCatching { File(oldPath).delete() }
        }
      }
      RustCoreBridge.updateTrackCover(dbPath, track.id, dest.absolutePath, frameMs)
        .onSuccess { newState ->
          applyNewLibraryState(newState)
          val updatedTrack = newState.tracks.firstOrNull { it.id == track.id }
          if (updatedTrack != null) {
            _downloadState.update { dl ->
              if (dl.lastDownloadedTrack?.id == updatedTrack.id) {
                dl.copy(lastDownloadedTrack = updatedTrack)
              } else dl
            }
            launch(Dispatchers.Main) {
              playerController.refreshTrackArtwork(updatedTrack)
            }
            if (playbackState.value.currentTrackId == updatedTrack.id) {
              PeakWidgetUpdater.saveAndUpdateAll(
                context = app,
                trackId = updatedTrack.id,
                title = updatedTrack.title,
                author = updatedTrack.author,
                coverPath = updatedTrack.coverPath,
                isPlaying = playbackState.value.isPlaying,
                repeatMode = playbackState.value.repeatMode.key,
                platform = updatedTrack.platform,
              )
            }
          }
          _toastMessage.value = "Zaktualizowano okładkę z klatki editu!"
        }
    }
  }

  fun playTrackInLoop(track: Track, queue: List<Track> = _libraryState.value.tracks) {
    playerController.playQueue(
      tracks = queue,
      startTrackId = track.id,
      repeatMode = RepeatUiMode.ONE,
      speed = _libraryState.value.settings.playbackSpeed,
    )
    _toastMessage.value = "Odtwarzanie w kółko: ${track.title}"
  }

  fun playPlaylist(playlist: Playlist, startTrackId: String? = null) {
    val trackMap = _libraryState.value.tracks.associateBy { it.id }
    val ordered = playlist.trackIds.mapNotNull { trackMap[it] }
    if (ordered.isEmpty()) {
      _toastMessage.value = "Playlista jest pusta."
      return
    }
    val startId = startTrackId ?: ordered.first().id
    val repeatMode = if (startTrackId != null) RepeatUiMode.ONE else RepeatUiMode.ALL
    playerController.playQueue(
      tracks = ordered,
      startTrackId = startId,
      repeatMode = repeatMode,
      speed = _libraryState.value.settings.playbackSpeed,
    )
  }

  fun togglePlayPause() = playerController.togglePlayPause()
  fun seekTo(ms: Long) = playerController.seekTo(ms)
  fun skipNext() = playerController.skipNext()
  fun skipPrevious() = playerController.skipPrevious()
  fun jumpToQueueIndex(idx: Int) = playerController.jumpToQueueIndex(idx)
  fun toggleShuffle() = playerController.toggleShuffle()

  fun cycleRepeatMode() {
    val next = playerController.cycleRepeatMode()
    saveSettings(_libraryState.value.settings.copy(defaultRepeatMode = next.key))
  }

  fun setPlaybackSpeed(speed: Float) {
    playerController.setPlaybackSpeed(speed)
    saveSettings(_libraryState.value.settings.copy(playbackSpeed = speed))
  }

  fun setPlayerVisualMode(mode: PlayerVisualMode) {
    saveSettings(_libraryState.value.settings.copy(playerVisualMode = mode.key))
  }

  fun setSleepTimer(minutes: Int?) {
    playerController.setSleepTimer(minutes)
    _toastMessage.value = if (minutes == null) {
      "Wyłącznik czasowy anulowany"
    } else {
      "Wyłącznik czasowy: $minutes min"
    }
  }

  fun renameTrack(trackId: String, newTitle: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.renameTrack(dbPath, trackId, newTitle).onSuccess {
        applyNewLibraryState(it)
      }
    }
  }

  fun deleteTrack(track: Track) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.deleteTrack(dbPath, track.id).onSuccess {
        runCatching { File(track.audioPath).delete() }
        track.videoPath?.let { runCatching { File(it).delete() } }
        track.coverPath?.let { runCatching { File(it).delete() } }
        applyNewLibraryState(it)
        PeakWidgetUpdater.refreshAll(app)
        if (_cloudState.value.isSignedIn) {
          SupabaseClient.deleteTrackFromCloud(app, track.id, track.format)
        }
        _toastMessage.value = "Usunięto z telefonu: ${track.title}"
      }
    }
  }

  fun createPlaylist(name: String, accentHex: String) {
    viewModelScope.launch(Dispatchers.IO) {
      val id = "pl_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}"
      RustCoreBridge.createPlaylist(dbPath, id, name, accentHex, System.currentTimeMillis())
        .onSuccess {
          applyNewLibraryState(it)
          _toastMessage.value = "Utworzono playlistę: $name"
          if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
        }
    }
  }

  fun renamePlaylist(playlistId: String, name: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.renamePlaylist(dbPath, playlistId, name).onSuccess {
        applyNewLibraryState(it)
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }
    }
  }

  fun deletePlaylist(playlistId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.deletePlaylist(dbPath, playlistId).onSuccess {
        if (_selectedPlaylistId.value == playlistId) {
          _selectedPlaylistId.value = null
        }
        applyNewLibraryState(it)
        if (_cloudState.value.isSignedIn) {
          SupabaseClient.deletePlaylistFromCloud(app, playlistId)
        }
      }
    }
  }

  fun openPlaylistDetail(playlistId: String?) {
    _selectedPlaylistId.value = playlistId
  }

  fun addTrackToPlaylist(playlistId: String, trackId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.addTrackToPlaylist(dbPath, playlistId, trackId).onSuccess {
        applyNewLibraryState(it)
        val plName = it.playlists.firstOrNull { p -> p.id == playlistId }?.name ?: "playlisty"
        _toastMessage.value = "Dodano do: $plName"
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }
    }
  }

  fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.removeTrackFromPlaylist(dbPath, playlistId, trackId).onSuccess {
        applyNewLibraryState(it)
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }
    }
  }

  fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.moveTrackInPlaylist(dbPath, playlistId, fromIndex, toIndex).onSuccess {
        applyNewLibraryState(it)
        if (_cloudState.value.isSignedIn) syncCloudNow(manual = false)
      }
    }
  }

  fun saveSettings(settings: AppSettings) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.updateSettings(dbPath, settings).onSuccess {
        applyNewLibraryState(it)
        _downloadState.update { dl -> dl.copy(saveEditVideo = settings.saveEditVideo) }
      }
    }
  }

  fun checkForUpdates(manual: Boolean) {
    if (_updateState.value.isChecking || _updateState.value.isDownloading) return
    val currentVer = _updateState.value.currentVersion
    viewModelScope.launch {
      _updateState.update {
        it.copy(
          isChecking = true,
          statusMessage = if (manual) "Sprawdzam dostępność aktualizacji…" else it.statusMessage,
        )
      }
      val res = AppUpdater.checkForUpdate(currentVer)
      res.onSuccess { found ->
        if (found != null) {
          _updateState.update {
            it.copy(
              isChecking = false,
              availableUpdate = found,
              dismissedBanner = false,
              dialogOpen = manual || it.dialogOpen,
              statusMessage = "Dostępna nowa wersja ${found.tag}",
            )
          }
        } else {
          _updateState.update {
            it.copy(
              isChecking = false,
              availableUpdate = null,
              statusMessage = "Masz najnowszą wersję (v$currentVer)",
            )
          }
          if (manual) {
            _toastMessage.value = "Masz już najnowszą wersję Peak Audio v$currentVer"
          }
        }
      }.onFailure { err ->
        _updateState.update {
          it.copy(
            isChecking = false,
            statusMessage = if (manual) "Błąd sprawdzania: ${err.message}" else it.statusMessage,
          )
        }
        if (manual) {
          _toastMessage.value = "Nie udało się sprawdzić aktualizacji: ${err.message}"
        }
      }
    }
  }

  fun openUpdateDialog(open: Boolean) {
    _updateState.update { it.copy(dialogOpen = open) }
  }

  fun dismissUpdateBanner() {
    _updateState.update { it.copy(dismissedBanner = true) }
  }

  fun startUpdateDownload() {
    val info = _updateState.value.availableUpdate ?: return
    if (_updateState.value.isDownloading) return
    viewModelScope.launch {
      _updateState.update {
        it.copy(isDownloading = true, downloadProgress = 0.03f, statusMessage = "Pobieram ${info.tag}…")
      }
      val dlRes = AppUpdater.downloadUpdateApk(app, info) { pct ->
        _updateState.update { it.copy(downloadProgress = pct) }
      }
      dlRes.onSuccess { apkFile ->
        _updateState.update {
          it.copy(
            isDownloading = false,
            downloadProgress = 1f,
            downloadedApkPath = apkFile.absolutePath,
            statusMessage = "Pobrano ${info.tag} — gotowe do instalacji",
          )
        }
        val launched = AppUpdater.launchApkInstall(app, apkFile)
        if (!launched) {
          _toastMessage.value = "Zezwól na instalację z tego źródła, a potem kliknij Zainstaluj teraz."
        }
      }.onFailure { err ->
        _updateState.update {
          it.copy(
            isDownloading = false,
            downloadProgress = 0f,
            statusMessage = "Błąd pobierania: ${err.message}",
          )
        }
        _toastMessage.value = "Błąd pobierania aktualizacji: ${err.message}"
      }
    }
  }

  fun triggerInstallDownloadedApk() {
    val path = _updateState.value.downloadedApkPath ?: return
    val file = File(path)
    if (!file.exists()) {
      startUpdateDownload()
      return
    }
    val launched = AppUpdater.launchApkInstall(app, file)
    if (!launched) {
      _toastMessage.value = "Włącz \"Zezwalaj z tego źródła\" dla Peak Audio, aby dokończyć instalację."
    }
  }

  fun signInWithGmail(email: String, password: String) {
    if (_cloudState.value.isAuthBusy) return
    viewModelScope.launch {
      _cloudState.update { it.copy(isAuthBusy = true, authError = null, authInfo = null) }
      SupabaseClient.signInWithPassword(app, email, password)
        .onSuccess { session ->
          _cloudState.update {
            it.copy(
              isAuthBusy = false,
              isSignedIn = true,
              email = session.email,
              authError = null,
              authInfo = "Zalogowano jako ${session.email}",
            )
          }
          _toastMessage.value = "Zalogowano: ${session.email}"
          syncCloudNow(manual = true)
        }
        .onFailure { err ->
          _cloudState.update {
            it.copy(isAuthBusy = false, authError = err.message ?: "Błąd logowania")
          }
        }
    }
  }

  fun signUpWithGmail(email: String, password: String) {
    if (_cloudState.value.isAuthBusy) return
    viewModelScope.launch {
      _cloudState.update { it.copy(isAuthBusy = true, authError = null, authInfo = null) }
      SupabaseClient.signUpWithEmail(app, email, password)
        .onSuccess { outcome ->
          when (outcome) {
            is SignUpOutcome.SignedIn -> {
              _cloudState.update {
                it.copy(
                  isAuthBusy = false,
                  isSignedIn = true,
                  email = outcome.session.email,
                  authInfo = "Konto utworzone i zalogowane!",
                )
              }
              _toastMessage.value = "Konto gotowe: ${outcome.session.email}"
              syncCloudNow(manual = true)
            }
            is SignUpOutcome.NeedsEmailConfirmation -> {
              _cloudState.update {
                it.copy(
                  isAuthBusy = false,
                  authInfo = "Wysłaliśmy link potwierdzający na ${outcome.email}. Kliknij go w Gmailu i zaloguj się.",
                )
              }
            }
          }
        }
        .onFailure { err ->
          _cloudState.update {
            it.copy(isAuthBusy = false, authError = err.message ?: "Błąd rejestracji")
          }
        }
    }
  }

  fun sendGmailOtp(email: String) {
    if (_cloudState.value.isAuthBusy) return
    viewModelScope.launch {
      _cloudState.update { it.copy(isAuthBusy = true, authError = null, authInfo = null) }
      SupabaseClient.sendEmailOtp(email)
        .onSuccess {
          _cloudState.update {
            it.copy(
              isAuthBusy = false,
              authInfo = "Kod OTP został wysłany na $email — wpisz go poniżej.",
            )
          }
        }
        .onFailure { err ->
          _cloudState.update {
            it.copy(isAuthBusy = false, authError = err.message ?: "Nie udało się wysłać kodu")
          }
        }
    }
  }

  fun verifyGmailOtp(email: String, code: String) {
    if (_cloudState.value.isAuthBusy) return
    viewModelScope.launch {
      _cloudState.update { it.copy(isAuthBusy = true, authError = null, authInfo = null) }
      SupabaseClient.verifyEmailOtp(app, email, code)
        .onSuccess { session ->
          _cloudState.update {
            it.copy(
              isAuthBusy = false,
              isSignedIn = true,
              email = session.email,
              authInfo = "Zalogowano kodem OTP!",
            )
          }
          _toastMessage.value = "Połączono z chmurą: ${session.email}"
          syncCloudNow(manual = true)
        }
        .onFailure { err ->
          _cloudState.update {
            it.copy(isAuthBusy = false, authError = err.message ?: "Błędny kod OTP")
          }
        }
    }
  }

  fun handleAuthCallback(uri: Uri) {
    viewModelScope.launch {
      _cloudState.update { it.copy(isAuthBusy = true, authError = null) }
      SupabaseClient.handleOAuthCallback(app, uri)
        .onSuccess { session ->
          _cloudState.update {
            it.copy(
              isAuthBusy = false,
              isSignedIn = true,
              email = session.email,
              authInfo = "Połączono konto Google: ${session.email}",
            )
          }
          _activeTab.value = AppTab.SETTINGS
          _toastMessage.value = "Zalogowano przez Google: ${session.email}"
          syncCloudNow(manual = true)
        }
        .onFailure { err ->
          _cloudState.update {
            it.copy(isAuthBusy = false, authError = err.message ?: "Błąd logowania Google")
          }
        }
    }
  }

  fun signOutCloud() {
    viewModelScope.launch {
      SupabaseClient.signOut(app)
      _cloudState.value = CloudAccountUiState()
      _toastMessage.value = "Wylogowano z chmury Peak Audio"
    }
  }

  fun syncCloudNow(manual: Boolean = true) {
    if (!_cloudState.value.isSignedIn || _cloudState.value.isSyncing) return
    viewModelScope.launch {
      _cloudState.update {
        it.copy(
          isSyncing = true,
          syncStage = "Synchronizuję z chmurą Supabase…",
          authError = null,
        )
      }
      SupabaseClient.syncAll(app, dbPath) { stage ->
        _cloudState.update { it.copy(syncStage = stage) }
      }.onSuccess { summary ->
        refreshFromStore()
        PeakWidgetUpdater.refreshAll(app)
        val msg = "Zsynchronizowano: ↑${summary.uploaded} wysłanych · ↓${summary.downloaded} pobranych"
        _cloudState.update {
          it.copy(
            isSyncing = false,
            syncStage = null,
            lastSyncSummary = msg,
          )
        }
        if (manual || summary.downloaded > 0) {
          _toastMessage.value = msg
        }
      }.onFailure { err ->
        _cloudState.update {
          it.copy(
            isSyncing = false,
            syncStage = null,
            authError = if (manual) err.message else it.authError,
          )
        }
        if (manual) {
          _toastMessage.value = "Błąd synchronizacji: ${err.message}"
        }
      }
    }
  }

  private fun refreshFromStore() {
    val loaded = RustCoreBridge.loadState(dbPath)
    applyNewLibraryState(loaded)
  }

  private fun applyNewLibraryState(newState: LibraryState) {
    _libraryState.value = newState
    applyFilters(newState.tracks, _searchQuery.value, _platformFilter.value)
  }

  override fun onCleared() {
    playerController.release()
    super.onCleared()
  }
}
