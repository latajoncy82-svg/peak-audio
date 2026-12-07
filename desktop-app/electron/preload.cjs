const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('peakDesktop', {
  minimizeWindow: () => ipcRenderer.invoke('window:minimize'),
  maximizeWindow: () => ipcRenderer.invoke('window:maximize'),
  closeWindow: () => ipcRenderer.invoke('window:close'),
  getAppInfo: () => ipcRenderer.invoke('app:info'),
  readClipboard: () => ipcRenderer.invoke('clipboard:read'),
  openExternal: (url) => ipcRenderer.invoke('shell:openExternal', url),
  checkUpdate: () => ipcRenderer.invoke('update:check'),

  loadState: () => ipcRenderer.invoke('state:load'),
  updateSettings: (patch) => ipcRenderer.invoke('settings:update', patch),

  downloadMedia: (payload) => ipcRenderer.invoke('track:download', payload),
  importLocalFiles: () => ipcRenderer.invoke('track:import'),
  renameTrack: (trackId, title) => ipcRenderer.invoke('track:rename', { trackId, title }),
  deleteTrack: (trackId) => ipcRenderer.invoke('track:delete', { trackId }),

  createPlaylist: (name, accentHex) => ipcRenderer.invoke('playlist:create', { name, accentHex }),
  renamePlaylist: (playlistId, name) => ipcRenderer.invoke('playlist:rename', { playlistId, name }),
  deletePlaylist: (playlistId) => ipcRenderer.invoke('playlist:delete', { playlistId }),
  addTrackToPlaylist: (playlistId, trackId) => ipcRenderer.invoke('playlist:addTrack', { playlistId, trackId }),
  removeTrackFromPlaylist: (playlistId, trackId) => ipcRenderer.invoke('playlist:removeTrack', { playlistId, trackId }),
  moveTrackInPlaylist: (playlistId, fromIndex, toIndex) =>
    ipcRenderer.invoke('playlist:moveTrack', { playlistId, fromIndex, toIndex }),

  getCloudSession: () => ipcRenderer.invoke('cloud:session'),
  signIn: (email, password) => ipcRenderer.invoke('cloud:signIn', { email, password }),
  signUp: (email, password) => ipcRenderer.invoke('cloud:signUp', { email, password }),
  sendOtp: (email) => ipcRenderer.invoke('cloud:sendOtp', { email }),
  verifyOtp: (email, code) => ipcRenderer.invoke('cloud:verifyOtp', { email, code }),
  googleSignIn: () => ipcRenderer.invoke('cloud:googleSignIn'),
  signOut: () => ipcRenderer.invoke('cloud:signOut'),
  syncCloud: () => ipcRenderer.invoke('cloud:sync'),

  onDownloadProgress: (cb) => {
    const fn = (_e, data) => cb(data);
    ipcRenderer.on('download:progress', fn);
    return () => ipcRenderer.removeListener('download:progress', fn);
  },
  onCloudSyncStage: (cb) => {
    const fn = (_e, stage) => cb(stage);
    ipcRenderer.on('cloud:syncStage', fn);
    return () => ipcRenderer.removeListener('cloud:syncStage', fn);
  },
});
