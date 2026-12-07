const fs = require('node:fs');
const path = require('node:path');

function defaultState() {
  return {
    tracks: [],
    playlists: [],
    settings: {
      default_repeat_mode: 'ONE',
      playback_speed: 1.0,
      auto_sync: true,
      volume: 0.9,
    },
  };
}

function loadState(dbPath) {
  try {
    if (!fs.existsSync(dbPath)) return defaultState();
    const raw = fs.readFileSync(dbPath, 'utf8');
    const parsed = JSON.parse(raw);
    return {
      tracks: Array.isArray(parsed.tracks) ? parsed.tracks : [],
      playlists: Array.isArray(parsed.playlists) ? parsed.playlists : [],
      settings: { ...defaultState().settings, ...(parsed.settings || {}) },
    };
  } catch {
    return defaultState();
  }
}

function saveStateAtomic(dbPath, state) {
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const tmp = `${dbPath}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(state, null, 2), 'utf8');
  fs.renameSync(tmp, dbPath);
  return state;
}

function upsertTrack(dbPath, track, targetPlaylistId = null) {
  const state = loadState(dbPath);
  const idx = state.tracks.findIndex((t) => t.id === track.id);
  if (idx >= 0) {
    state.tracks[idx] = { ...state.tracks[idx], ...track };
  } else {
    state.tracks.unshift(track);
  }
  if (targetPlaylistId) {
    const pl = state.playlists.find((p) => p.id === targetPlaylistId);
    if (pl && !pl.track_ids.includes(track.id)) {
      pl.track_ids.push(track.id);
    }
  }
  return saveStateAtomic(dbPath, state);
}

function renameTrack(dbPath, trackId, title) {
  const clean = String(title || '').trim();
  if (!clean) throw new Error('Tytuł nie może być pusty.');
  const state = loadState(dbPath);
  const tr = state.tracks.find((t) => t.id === trackId);
  if (tr) tr.title = clean;
  return saveStateAtomic(dbPath, state);
}

function deleteTrack(dbPath, trackId) {
  const state = loadState(dbPath);
  state.tracks = state.tracks.filter((t) => t.id !== trackId);
  for (const pl of state.playlists) {
    pl.track_ids = (pl.track_ids || []).filter((id) => id !== trackId);
  }
  return saveStateAtomic(dbPath, state);
}

function createPlaylist(dbPath, id, name, accentHex = '#38BDF8', createdAtMs = Date.now()) {
  const clean = String(name || '').trim();
  if (!clean) throw new Error('Podaj nazwę playlisty.');
  const state = loadState(dbPath);
  const existing = state.playlists.find((p) => p.id === id);
  if (!existing) {
    state.playlists.unshift({
      id,
      name: clean,
      accent_hex: accentHex,
      track_ids: [],
      created_at_ms: createdAtMs,
    });
  }
  return saveStateAtomic(dbPath, state);
}

function renamePlaylist(dbPath, playlistId, name) {
  const clean = String(name || '').trim();
  if (!clean) throw new Error('Podaj nazwę playlisty.');
  const state = loadState(dbPath);
  const pl = state.playlists.find((p) => p.id === playlistId);
  if (pl) pl.name = clean;
  return saveStateAtomic(dbPath, state);
}

function deletePlaylist(dbPath, playlistId) {
  const state = loadState(dbPath);
  state.playlists = state.playlists.filter((p) => p.id !== playlistId);
  return saveStateAtomic(dbPath, state);
}

function addTrackToPlaylist(dbPath, playlistId, trackId) {
  const state = loadState(dbPath);
  const pl = state.playlists.find((p) => p.id === playlistId);
  if (pl) {
    if (!Array.isArray(pl.track_ids)) pl.track_ids = [];
    if (!pl.track_ids.includes(trackId)) pl.track_ids.push(trackId);
  }
  return saveStateAtomic(dbPath, state);
}

function removeTrackFromPlaylist(dbPath, playlistId, trackId) {
  const state = loadState(dbPath);
  const pl = state.playlists.find((p) => p.id === playlistId);
  if (pl && Array.isArray(pl.track_ids)) {
    pl.track_ids = pl.track_ids.filter((id) => id !== trackId);
  }
  return saveStateAtomic(dbPath, state);
}

function moveTrackInPlaylist(dbPath, playlistId, fromIndex, toIndex) {
  const state = loadState(dbPath);
  const pl = state.playlists.find((p) => p.id === playlistId);
  if (pl && Array.isArray(pl.track_ids)) {
    if (fromIndex >= 0 && fromIndex < pl.track_ids.length && toIndex >= 0 && toIndex < pl.track_ids.length) {
      const [item] = pl.track_ids.splice(fromIndex, 1);
      pl.track_ids.splice(toIndex, 0, item);
    }
  }
  return saveStateAtomic(dbPath, state);
}

function updateSettings(dbPath, patch) {
  const state = loadState(dbPath);
  state.settings = { ...state.settings, ...patch };
  return saveStateAtomic(dbPath, state);
}

function computeWaveformPeaks(filePath, bars = 64) {
  const count = Math.max(8, Math.min(128, bars));
  const fallback = () => Array(count).fill(0.35);
  try {
    const stat = fs.statSync(filePath);
    if (stat.size < 128) return fallback();
    const maxRead = Math.min(stat.size, 4 * 1024 * 1024);
    const fd = fs.openSync(filePath, 'r');
    const buf = Buffer.allocUnsafe(maxRead);
    try {
      fs.readSync(fd, buf, 0, maxRead, 0);
    } finally {
      fs.closeSync(fd);
    }
    const skip = Math.min(Math.floor(stat.size / 64), 2048);
    const slice = skip < buf.length ? buf.subarray(skip) : buf;
    const chunk = Math.max(1, Math.floor(slice.length / count));
    const energies = [];
    for (let i = 0; i < count; i++) {
      const start = i * chunk;
      if (start >= slice.length) {
        energies.push(0.2);
        continue;
      }
      const end = Math.min((i + 1) * chunk, slice.length);
      const step = Math.max(1, Math.floor((end - start) / 64));
      let acc = 0;
      let samples = 0;
      let prev = slice[start];
      for (let pos = start; pos < end; pos += step) {
        const b = slice[pos];
        acc += Math.abs(b - prev) * 2 + Math.abs(b - 128);
        prev = b;
        samples++;
      }
      energies.push(samples > 0 ? acc / samples : 32);
    }
    const minE = Math.min(...energies);
    const maxE = Math.max(...energies);
    const span = Math.max(1, maxE - minE);
    return energies.map((e) => {
      const val = 0.16 + ((e - minE) / span) * 0.84;
      return Math.max(0.16, Math.min(1, Number(val.toFixed(3))));
    });
  } catch {
    return fallback();
  }
}

module.exports = {
  loadState,
  saveStateAtomic,
  upsertTrack,
  renameTrack,
  deleteTrack,
  createPlaylist,
  renamePlaylist,
  deletePlaylist,
  addTrackToPlaylist,
  removeTrackFromPlaylist,
  moveTrackInPlaylist,
  updateSettings,
  computeWaveformPeaks,
};
