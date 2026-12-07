const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { pathToFileURL } = require('node:url');
const { app, BrowserWindow, ipcMain, dialog, clipboard, shell } = require('electron');
const config = require('./config.cjs');
const store = require('./store.cjs');
const { downloadMediaFromUrl, sniffFormat } = require('./mediaExtractor.cjs');
const { PeakCloudSync } = require('./cloudSync.cjs');

let mainWindow = null;
let cloudSync = null;
let dataDir = '';
let dbPath = '';

function getMediaFileUrl(filePath) {
  if (!filePath || !fs.existsSync(filePath)) return null;
  return pathToFileURL(filePath).href;
}

function enrichStateForUi(state) {
  return {
    ...state,
    tracks: state.tracks.map((t) => ({
      ...t,
      audio_url: getMediaFileUrl(t.audio_path),
      cover_url: getMediaFileUrl(t.cover_path),
    })),
  };
}

function resolveIconPath(ext = 'png') {
  const rel = path.join(__dirname, '..', 'assets', `icon.${ext}`);
  const unpacked = rel.replace('app.asar', 'app.asar.unpacked');
  if (fs.existsSync(unpacked)) return unpacked;
  return rel;
}

function createWindow() {
  const iconPngPath = resolveIconPath('png');
  const iconIcoPath = resolveIconPath('ico');

  mainWindow = new BrowserWindow({
    width: 1260,
    height: 820,
    minWidth: 940,
    minHeight: 620,
    title: 'Peak Audio',
    show: false,
    frame: false,
    backgroundColor: '#070B14',
    icon: iconPngPath,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      webSecurity: false,
    },
  });

  if (process.platform === 'win32' && typeof mainWindow.setAppDetails === 'function') {
    mainWindow.setAppDetails({
      appId: 'com.peakaudio.desktop',
      appIconPath: fs.existsSync(iconIcoPath) ? iconIcoPath : iconPngPath,
      relaunchDisplayName: 'Peak Audio',
    });
  }

  mainWindow.once('ready-to-show', () => {
    if (mainWindow && !mainWindow.isDestroyed()) mainWindow.show();
  });

  mainWindow.loadFile(path.join(__dirname, '..', 'src', 'index.html'));
}

app.setAppUserModelId('com.peakaudio.desktop');
const gotInstanceLock = app.requestSingleInstanceLock();
if (!gotInstanceLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });

  app.whenReady().then(() => {
    dataDir = app.getPath('userData');
    dbPath = path.join(dataDir, 'peak_audio_desktop_db.json');
    cloudSync = new PeakCloudSync(dataDir, dbPath);

    createWindow();

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  });
}

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

ipcMain.handle('window:minimize', () => mainWindow?.minimize());
ipcMain.handle('window:maximize', () => {
  if (!mainWindow) return;
  if (mainWindow.isMaximized()) mainWindow.unmaximize();
  else mainWindow.maximize();
});
ipcMain.handle('window:close', () => mainWindow?.close());

ipcMain.handle('app:info', () => ({
  version: config.APP_VERSION,
  dataDir,
}));

ipcMain.handle('clipboard:read', () => clipboard.readText() || '');

ipcMain.handle('state:load', () => enrichStateForUi(store.loadState(dbPath)));

ipcMain.handle('settings:update', (_e, patch) => {
  return enrichStateForUi(store.updateSettings(dbPath, patch));
});

ipcMain.handle('track:download', async (event, { rawInput, customTitle, targetPlaylistId }) => {
  const track = await downloadMediaFromUrl({
    rawInput,
    dataDir,
    onProgress: (p) => {
      event.sender.send('download:progress', p);
    },
  });
  if (customTitle && customTitle.trim()) {
    track.title = customTitle.trim();
  }
  const newState = store.upsertTrack(dbPath, track, targetPlaylistId || null);
  return { track, state: enrichStateForUi(newState) };
});

ipcMain.handle('track:import', async () => {
  const res = await dialog.showOpenDialog(mainWindow, {
    title: 'Importuj lokalne pliki audio',
    properties: ['openFile', 'multiSelections'],
    filters: [{ name: 'Pliki audio/wideo', extensions: ['mp3', 'm4a', 'wav', 'ogg', 'flac', 'webm', 'mp4'] }],
  });
  if (res.canceled || !res.filePaths.length) return null;

  const audioDir = path.join(dataDir, 'audio');
  fs.mkdirSync(audioDir, { recursive: true });
  let latestState = store.loadState(dbPath);
  for (const srcPath of res.filePaths) {
    const buf = fs.readFileSync(srcPath);
    const fmt = sniffFormat(buf);
    const ext = fmt !== 'invalid' ? (fmt === 'aac' ? 'm4a' : fmt) : path.extname(srcPath).slice(1).toLowerCase() || 'mp3';
    const trackId = `loc_${Date.now()}_${crypto.randomUUID().slice(0, 6)}`;
    const dest = path.join(audioDir, `${trackId}.${ext}`);
    fs.writeFileSync(dest, buf);
    const title = path.basename(srcPath, path.extname(srcPath)) || 'Lokalny utwór';
    latestState = store.upsertTrack(dbPath, {
      id: trackId,
      tiktok_id: '',
      platform: 'local',
      title,
      author: 'Plik lokalny',
      source_url: '',
      audio_path: dest,
      video_path: null,
      cover_path: null,
      format: ext,
      duration_ms: 0,
      file_size_bytes: buf.length,
      added_at_ms: Date.now(),
      waveform: store.computeWaveformPeaks(dest, 64),
    });
  }
  return enrichStateForUi(latestState);
});

ipcMain.handle('track:rename', (_e, { trackId, title }) => {
  return enrichStateForUi(store.renameTrack(dbPath, trackId, title));
});

ipcMain.handle('track:delete', async (_e, { trackId }) => {
  const before = store.loadState(dbPath);
  const tr = before.tracks.find((t) => t.id === trackId);
  if (tr) {
    try {
      if (tr.audio_path && fs.existsSync(tr.audio_path)) fs.unlinkSync(tr.audio_path);
      if (tr.cover_path && fs.existsSync(tr.cover_path)) fs.unlinkSync(tr.cover_path);
    } catch {
      // Ignore cleanup errors
    }
    await cloudSync.deleteTrackRemote(trackId, tr.format).catch(() => {});
  }
  return enrichStateForUi(store.deleteTrack(dbPath, trackId));
});

ipcMain.handle('playlist:create', (_e, { name, accentHex }) => {
  const id = `pl_${Date.now()}_${crypto.randomUUID().slice(0, 4)}`;
  return enrichStateForUi(store.createPlaylist(dbPath, id, name, accentHex || '#38BDF8', Date.now()));
});

ipcMain.handle('playlist:rename', (_e, { playlistId, name }) => {
  return enrichStateForUi(store.renamePlaylist(dbPath, playlistId, name));
});

ipcMain.handle('playlist:delete', async (_e, { playlistId }) => {
  await cloudSync.deletePlaylistRemote(playlistId).catch(() => {});
  return enrichStateForUi(store.deletePlaylist(dbPath, playlistId));
});

ipcMain.handle('playlist:addTrack', (_e, { playlistId, trackId }) => {
  return enrichStateForUi(store.addTrackToPlaylist(dbPath, playlistId, trackId));
});

ipcMain.handle('playlist:removeTrack', (_e, { playlistId, trackId }) => {
  return enrichStateForUi(store.removeTrackFromPlaylist(dbPath, playlistId, trackId));
});

ipcMain.handle('playlist:moveTrack', (_e, { playlistId, fromIndex, toIndex }) => {
  return enrichStateForUi(store.moveTrackInPlaylist(dbPath, playlistId, fromIndex, toIndex));
});

// Supabase Auth & Cloud Sync
ipcMain.handle('cloud:session', () => cloudSync.getSessionInfo());
ipcMain.handle('cloud:signIn', (_e, { email, password }) => cloudSync.signInWithPassword(email, password));
ipcMain.handle('cloud:signUp', (_e, { email, password }) => cloudSync.signUpWithEmail(email, password));
ipcMain.handle('cloud:sendOtp', (_e, { email }) => cloudSync.sendEmailOtp(email));
ipcMain.handle('cloud:verifyOtp', (_e, { email, code }) => cloudSync.verifyEmailOtp(email, code));
ipcMain.handle('cloud:googleSignIn', () => cloudSync.signInWithGoogleBrowser());
ipcMain.handle('cloud:signOut', () => cloudSync.signOut());
ipcMain.handle('cloud:sync', async (event) => {
  const summary = await cloudSync.syncAll((stage) => {
    event.sender.send('cloud:syncStage', stage);
  });
  return { summary, state: enrichStateForUi(store.loadState(dbPath)) };
});

ipcMain.handle('update:check', async () => {
  try {
    const res = await fetch(`https://api.github.com/repos/${config.GITHUB_REPO}/releases/latest`, {
      headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'PeakAudio-Desktop' },
    });
    if (!res.ok) return null;
    const rel = await res.json();
    const setupAsset = (rel.assets || []).find((a) => /setup.*\.exe$/i.test(a.name));
    return {
      tag: rel.tag_name,
      currentVersion: config.APP_VERSION,
      hasNewer: String(rel.tag_name || '').replace(/^v/i, '') !== config.APP_VERSION,
      url: setupAsset?.browser_download_url || rel.html_url,
    };
  } catch {
    return null;
  }
});

ipcMain.handle('shell:openExternal', (_e, url) => shell.openExternal(url));
