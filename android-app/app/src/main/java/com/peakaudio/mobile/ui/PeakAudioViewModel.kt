package com.peakaudio.mobile.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peakaudio.mobile.download.TikTokAudioDownloader
import com.peakaudio.mobile.model.AppSettings
import com.peakaudio.mobile.model.DownloadMode
import com.peakaudio.mobile.model.LibraryState
import com.peakaudio.mobile.model.Playlist
import com.peakaudio.mobile.model.RepeatUiMode
import com.peakaudio.mobile.model.Track
import com.peakaudio.mobile.nativecore.RustCoreBridge
import com.peakaudio.mobile.player.PlaybackUiState
import com.peakaudio.mobile.player.PlayerController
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
  val customTitle: String = "",
  val mode: DownloadMode = DownloadMode.MUSIC,
  val targetPlaylistId: String? = null,
  val isDownloading: Boolean = false,
  val progress: Float = 0f,
  val stageLabel: String = "",
  val lastDownloadedTrack: Track? = null,
  val errorMessage: String? = null,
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

  val playbackState: StateFlow<PlaybackUiState> = playerController.uiState

  val rustCoreInfo: String = runCatching { RustCoreBridge.nativeCoreVersion() }
    .getOrElse { "Rust Core" }

  init {
    viewModelScope.launch(Dispatchers.IO) {
      val loaded = RustCoreBridge.loadState(dbPath)
      _libraryState.value = loaded
      _filteredTracks.value = loaded.tracks
      val defaultMode = if (loaded.settings.defaultDownloadMode == DownloadMode.VIDEO_AUDIO.key) {
        DownloadMode.VIDEO_AUDIO
      } else {
        DownloadMode.MUSIC
      }
      _downloadState.update { it.copy(mode = defaultMode) }
      val defaultRepeat = RepeatUiMode.entries.firstOrNull {
        it.key == loaded.settings.defaultRepeatMode
      } ?: RepeatUiMode.ONE
      playerController.setRepeatMode(defaultRepeat)
      playerController.setPlaybackSpeed(loaded.settings.playbackSpeed)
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

  fun handleSharedText(text: String) {
    val extracted = runCatching { RustCoreBridge.extractTikTokUrl(text) }.getOrDefault("")
    val nextInput = extracted.ifBlank { text.trim() }
    _downloadState.update {
      it.copy(
        urlInput = nextInput,
        errorMessage = null,
        lastDownloadedTrack = null,
      )
    }
    _activeTab.value = AppTab.DOWNLOAD
  }

  fun updateSearchQuery(query: String) {
    _searchQuery.value = query
    viewModelScope.launch(Dispatchers.IO) {
      _filteredTracks.value = if (query.isBlank()) {
        _libraryState.value.tracks
      } else {
        RustCoreBridge.searchTracks(dbPath, query)
      }
    }
  }

  fun updateDownloadUrl(url: String) {
    _downloadState.update { it.copy(urlInput = url, errorMessage = null) }
  }

  fun updateCustomTitle(title: String) {
    _downloadState.update { it.copy(customTitle = title) }
  }

  fun updateDownloadMode(mode: DownloadMode) {
    _downloadState.update { it.copy(mode = mode) }
  }

  fun updateTargetPlaylist(playlistId: String?) {
    _downloadState.update { it.copy(targetPlaylistId = playlistId) }
  }

  fun startTikTokDownload() {
    val snapshot = _downloadState.value
    if (snapshot.isDownloading) return
    if (snapshot.urlInput.isBlank()) {
      _downloadState.update { it.copy(errorMessage = "Wklej link do filmu z TikToka.") }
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

      val result = TikTokAudioDownloader.downloadFromTikTok(
        context = app,
        dbPath = dbPath,
        rawInput = snapshot.urlInput,
        mode = snapshot.mode,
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
            customTitle = "",
          )
        }
        _toastMessage.value = "Pobrano offline: ${track.title}"
      }.onFailure { err ->
        _downloadState.update {
          it.copy(
            isDownloading = false,
            progress = 0f,
            stageLabel = "",
            errorMessage = err.message ?: "Błąd pobierania audio z TikToka.",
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
      }.onFailure { err ->
        _toastMessage.value = "Nie udało się zaimportować: ${err.message}"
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
    val updated = _libraryState.value.settings.copy(defaultRepeatMode = next.key)
    saveSettings(updated)
  }

  fun setRepeatMode(mode: RepeatUiMode) {
    playerController.setRepeatMode(mode)
    saveSettings(_libraryState.value.settings.copy(defaultRepeatMode = mode.key))
  }

  fun setPlaybackSpeed(speed: Float) {
    playerController.setPlaybackSpeed(speed)
    saveSettings(_libraryState.value.settings.copy(playbackSpeed = speed))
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
        track.coverPath?.let { runCatching { File(it).delete() } }
        applyNewLibraryState(it)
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
        }
    }
  }

  fun renamePlaylist(playlistId: String, name: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.renamePlaylist(dbPath, playlistId, name).onSuccess(::applyNewLibraryState)
    }
  }

  fun deletePlaylist(playlistId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.deletePlaylist(dbPath, playlistId).onSuccess {
        if (_selectedPlaylistId.value == playlistId) {
          _selectedPlaylistId.value = null
        }
        applyNewLibraryState(it)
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
      }
    }
  }

  fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.removeTrackFromPlaylist(dbPath, playlistId, trackId)
        .onSuccess(::applyNewLibraryState)
    }
  }

  fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.moveTrackInPlaylist(dbPath, playlistId, fromIndex, toIndex)
        .onSuccess(::applyNewLibraryState)
    }
  }

  fun saveSettings(settings: AppSettings) {
    viewModelScope.launch(Dispatchers.IO) {
      RustCoreBridge.updateSettings(dbPath, settings).onSuccess(::applyNewLibraryState)
    }
  }

  private fun refreshFromStore() {
    val loaded = RustCoreBridge.loadState(dbPath)
    applyNewLibraryState(loaded)
  }

  private fun applyNewLibraryState(newState: LibraryState) {
    _libraryState.value = newState
    val q = _searchQuery.value
    _filteredTracks.value = if (q.isBlank()) {
      newState.tracks
    } else {
      RustCoreBridge.searchTracks(dbPath, q)
    }
  }

  override fun onCleared() {
    playerController.release()
    super.onCleared()
  }
}
