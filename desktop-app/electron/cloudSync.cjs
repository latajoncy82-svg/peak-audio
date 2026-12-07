const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const { createClient } = require('@supabase/supabase-js');
const { shell } = require('electron');
const config = require('./config.cjs');
const store = require('./store.cjs');

function createStorageAdapter(sessionFile) {
  const readMap = () => {
    try {
      if (!fs.existsSync(sessionFile)) return {};
      return JSON.parse(fs.readFileSync(sessionFile, 'utf8'));
    } catch {
      return {};
    }
  };
  const writeMap = (map) => {
    fs.mkdirSync(path.dirname(sessionFile), { recursive: true });
    fs.writeFileSync(sessionFile, JSON.stringify(map), 'utf8');
  };
  return {
    getItem: (key) => {
      const m = readMap();
      return Object.prototype.hasOwnProperty.call(m, key) ? m[key] : null;
    },
    setItem: (key, val) => {
      const m = readMap();
      m[key] = val;
      writeMap(m);
    },
    removeItem: (key) => {
      const m = readMap();
      delete m[key];
      writeMap(m);
    },
  };
}

function mimeForExt(ext) {
  switch (String(ext || 'mp3').toLowerCase()) {
    case 'm4a':
    case 'aac':
      return 'audio/mp4';
    case 'ogg':
      return 'audio/ogg';
    case 'wav':
      return 'audio/wav';
    case 'flac':
      return 'audio/flac';
    case 'webm':
      return 'audio/webm';
    case 'mp4':
      return 'video/mp4';
    default:
      return 'audio/mpeg';
  }
}

function friendlyAuthError(err) {
  const raw = String(err?.message || err || 'Błąd autoryzacji Supabase');
  const lower = raw.toLowerCase();
  if (lower.includes('invalid login credentials')) {
    return 'Nieprawidłowy adres Gmail lub hasło. Możesz też użyć jednorazowego kodu OTP na Gmail.';
  }
  if (lower.includes('email not confirmed')) {
    return 'Konto Gmail wymaga potwierdzenia — kliknij link z wiadomości na Gmailu (sprawdź też folder Spam) albo zaloguj się jednorazowym kodem OTP.';
  }
  if (lower.includes('user already registered')) {
    return 'Ten adres Gmail ma już konto w Peak Audio — kliknij „Zaloguj się” lub użyj jednorazowego kodu OTP.';
  }
  if (lower.includes('password should be at least')) {
    return 'Hasło musi mieć co najmniej 6 znaków.';
  }
  if (lower.includes('rate limit') || lower.includes('too many requests') || lower.includes('security purposes')) {
    return 'Zbyt wiele prób z rzędu. Odczekaj minutę i spróbuj ponownie (lub sprawdź folder Spam w Gmailu).';
  }
  return raw;
}

function mergePlaylistsLogic(localPlaylists, remotePlaylists) {
  const byId = new Map();
  for (const l of localPlaylists || []) {
    byId.set(l.id, { ...l, track_ids: [...new Set(l.track_ids || [])] });
  }
  for (const r of remotePlaylists || []) {
    const existing = byId.get(r.id);
    if (!existing) {
      byId.set(r.id, {
        id: r.id,
        name: r.name || 'Playlista',
        accent_hex: r.accent_hex || '#38BDF8',
        track_ids: [...new Set(Array.isArray(r.track_ids) ? r.track_ids : [])],
        created_at_ms: Number(r.created_at_ms || Date.now()),
      });
    } else {
      const mergedIds = [...new Set([...existing.track_ids, ...(Array.isArray(r.track_ids) ? r.track_ids : [])])];
      byId.set(r.id, { ...existing, track_ids: mergedIds });
    }
  }
  return [...byId.values()];
}

class PeakCloudSync {
  constructor(userDataDir, dbPath) {
    this.dataDir = userDataDir;
    this.dbPath = dbPath;
    this.sessionFile = path.join(userDataDir, 'supabase_session.json');
    this.supabase = createClient(config.SUPABASE_URL, config.SUPABASE_PUBLISHABLE_KEY, {
      auth: {
        persistSession: true,
        autoRefreshToken: true,
        storage: createStorageAdapter(this.sessionFile),
      },
    });
  }

  async getSessionInfo() {
    const { data, error } = await this.supabase.auth.getSession();
    if (error || !data?.session?.user) {
      return { signedIn: false, email: null, userId: null };
    }
    return {
      signedIn: true,
      email: data.session.user.email || '',
      userId: data.session.user.id,
    };
  }

  async signInWithPassword(email, password) {
    const { data, error } = await this.supabase.auth.signInWithPassword({
      email: String(email || '').trim().toLowerCase(),
      password: String(password || ''),
    });
    if (error) throw new Error(friendlyAuthError(error));
    return {
      signedIn: true,
      email: data.user?.email || email,
      userId: data.user?.id,
    };
  }

  async signUpWithEmail(email, password) {
    const cleanEmail = String(email || '').trim().toLowerCase();
    const { data, error } = await this.supabase.auth.signUp({
      email: cleanEmail,
      password: String(password || ''),
      options: {
        emailRedirectTo: 'https://peaklabstudio.vercel.app/audio/',
      },
    });
    if (error) throw new Error(friendlyAuthError(error));
    if (data.session) {
      return {
        signedIn: true,
        needsConfirmation: false,
        email: data.user?.email || cleanEmail,
      };
    }
    return {
      signedIn: false,
      needsConfirmation: true,
      email: cleanEmail,
    };
  }

  async sendEmailOtp(email) {
    const cleanEmail = String(email || '').trim().toLowerCase();
    const { error } = await this.supabase.auth.signInWithOtp({
      email: cleanEmail,
      options: { shouldCreateUser: true },
    });
    if (error) throw new Error(friendlyAuthError(error));
    return { sent: true, email: cleanEmail };
  }

  async verifyEmailOtp(email, token) {
    const { data, error } = await this.supabase.auth.verifyOtp({
      email: String(email || '').trim().toLowerCase(),
      token: String(token || '').trim(),
      type: 'email',
    });
    if (error) throw new Error(friendlyAuthError(error));
    return {
      signedIn: true,
      email: data.user?.email || email,
      userId: data.user?.id,
    };
  }

  async signInWithGoogleBrowser() {
    const redirectTo = `http://127.0.0.1:${config.OAUTH_LOOPBACK_PORT}${config.OAUTH_CALLBACK_PATH}`;
    const authUrl = `${config.SUPABASE_URL}/auth/v1/authorize?provider=google&redirect_to=${encodeURIComponent(redirectTo)}`;

    return new Promise((resolve, reject) => {
      let finished = false;
      const server = http.createServer(async (req, res) => {
        const reqUrl = new URL(req.url || '/', `http://127.0.0.1:${config.OAUTH_LOOPBACK_PORT}`);
        if (reqUrl.pathname === config.OAUTH_CALLBACK_PATH) {
          const accessToken = reqUrl.searchParams.get('access_token');
          const refreshToken = reqUrl.searchParams.get('refresh_token');
          if (accessToken && refreshToken) {
            try {
              const { data, error } = await this.supabase.auth.setSession({
                access_token: accessToken,
                refresh_token: refreshToken,
              });
              if (error) throw error;
              res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
              res.end('<html><body style="background:#070B14;color:#F8FAFC;font-family:sans-serif;text-align:center;padding:48px"><h2>Zalogowano do Peak Audio!</h2><p>Możesz zamknąć tę kartę i wrócić do aplikacji na PC.</p></body></html>');
              if (!finished) {
                finished = true;
                server.close();
                resolve({ signedIn: true, email: data.user?.email || '' });
              }
              return;
            } catch (e) {
              res.writeHead(400, { 'Content-Type': 'text/plain; charset=utf-8' });
              res.end(e.message);
              if (!finished) {
                finished = true;
                server.close();
                reject(e);
              }
              return;
            }
          }

          // Supabase sends tokens in URL hash (#access_token=...): bounce via tiny client script to /token-capture
          res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
          res.end(`<!doctype html><html><body style="background:#070B14;color:#F8FAFC;font-family:sans-serif;text-align:center;padding:48px"><p>Kończenie logowania Peak Audio…</p><script>
            var h = location.hash ? location.hash.slice(1) : '';
            if (h) { location.replace('${config.OAUTH_CALLBACK_PATH}?' + h); }
            else { document.body.innerHTML = '<h2>Brak danych logowania Google</h2>'; }
          </script></body></html>`);
        }
      });

      const timer = setTimeout(() => {
        if (!finished) {
          finished = true;
          server.close();
          reject(new Error('Przekroczono czas logowania Google (120 s).'));
        }
      }, 120000);

      server.on('close', () => clearTimeout(timer));
      server.listen(config.OAUTH_LOOPBACK_PORT, '127.0.0.1', () => {
        shell.openExternal(authUrl);
      });
    });
  }

  async signOut() {
    await this.supabase.auth.signOut();
    return { signedIn: false, email: null };
  }

  async syncAll(onStage) {
    const { data: sessionData } = await this.supabase.auth.getSession();
    const session = sessionData?.session;
    if (!session?.user) {
      throw new Error('Zaloguj się kontem Gmail, aby zsynchronizować utwory z telefonu.');
    }
    const uid = session.user.id;

    onStage?.('Pobieram listę utworów z Supabase…');
    const localState = store.loadState(this.dbPath);

    const { data: remoteTracks, error: trErr } = await this.supabase
      .from('tracks')
      .select('*')
      .order('added_at_ms', { ascending: false });
    if (trErr) throw new Error(trErr.message);

    const { data: remotePlaylists, error: plErr } = await this.supabase
      .from('playlists')
      .select('*');
    if (plErr) throw new Error(plErr.message);

    const remoteById = new Map((remoteTracks || []).map((r) => [r.id, r]));
    let uploaded = 0;
    let downloaded = 0;

    // 1) Upload local tracks missing from remote
    const toUpload = localState.tracks.filter((t) => {
      const r = remoteById.get(t.id);
      return !r || !r.audio_storage_path;
    });

    for (let i = 0; i < toUpload.length; i++) {
      const tr = toUpload[i];
      if (!tr.audio_path || !fs.existsSync(tr.audio_path)) continue;
      onStage?.(`Wysyłam do chmury (${i + 1}/${toUpload.length}): ${tr.title.slice(0, 28)}…`);

      const ext = String(tr.format || 'mp3').toLowerCase();
      const audioObjectPath = `${uid}/audio/${tr.id}.${ext}`;
      const audioBytes = fs.readFileSync(tr.audio_path);
      const { error: upAudioErr } = await this.supabase.storage
        .from(config.BUCKET)
        .upload(audioObjectPath, audioBytes, {
          contentType: mimeForExt(ext),
          upsert: true,
        });
      if (upAudioErr) throw new Error(upAudioErr.message);

      let coverObjectPath = null;
      if (tr.cover_path && fs.existsSync(tr.cover_path)) {
        const cPath = `${uid}/covers/${tr.id}.jpg`;
        const { error: upCovErr } = await this.supabase.storage
          .from(config.BUCKET)
          .upload(cPath, fs.readFileSync(tr.cover_path), {
            contentType: 'image/jpeg',
            upsert: true,
          });
        if (!upCovErr) coverObjectPath = cPath;
      }

      const { error: upRowErr } = await this.supabase.from('tracks').upsert(
        {
          id: tr.id,
          user_id: uid,
          tiktok_id: tr.tiktok_id || '',
          platform: tr.platform || 'tiktok',
          title: tr.title,
          author: tr.author || '',
          source_url: tr.source_url || '',
          format: ext,
          duration_ms: tr.duration_ms || 0,
          file_size_bytes: audioBytes.length,
          added_at_ms: tr.added_at_ms || Date.now(),
          waveform: tr.waveform || [],
          audio_storage_path: audioObjectPath,
          cover_storage_path: coverObjectPath,
        },
        { onConflict: 'user_id,id' },
      );
      if (upRowErr) throw new Error(upRowErr.message);
      uploaded++;
    }

    // 2) Download remote tracks missing locally (from phone!)
    const localById = new Map(localState.tracks.map((t) => [t.id, t]));
    const audioDir = path.join(this.dataDir, 'audio');
    const coversDir = path.join(this.dataDir, 'covers');
    fs.mkdirSync(audioDir, { recursive: true });
    fs.mkdirSync(coversDir, { recursive: true });

    const remoteMissing = (remoteTracks || []).filter((r) => {
      const existing = localById.get(r.id);
      return r.audio_storage_path && (!existing || !existing.audio_path || !fs.existsSync(existing.audio_path));
    });

    for (let i = 0; i < remoteMissing.length; i++) {
      const r = remoteMissing[i];
      onStage?.(`Pobieram z telefonu (${i + 1}/${remoteMissing.length}): ${String(r.title || '').slice(0, 28)}…`);
      const ext = String(r.format || 'mp3').toLowerCase();
      const { data: audioBlob, error: dlErr } = await this.supabase.storage
        .from(config.BUCKET)
        .download(r.audio_storage_path);
      if (dlErr || !audioBlob) throw new Error(dlErr?.message || 'Błąd pobierania audio z chmury');

      const audioBuf = Buffer.from(await audioBlob.arrayBuffer());
      const localAudioPath = path.join(audioDir, `${r.id}.${ext}`);
      fs.writeFileSync(localAudioPath, audioBuf);

      let localCoverPath = null;
      if (r.cover_storage_path) {
        const { data: covBlob } = await this.supabase.storage
          .from(config.BUCKET)
          .download(r.cover_storage_path);
        if (covBlob) {
          const covBuf = Buffer.from(await covBlob.arrayBuffer());
          if (covBuf.length > 256) {
            const destCov = path.join(coversDir, `${r.id}.jpg`);
            fs.writeFileSync(destCov, covBuf);
            localCoverPath = destCov;
          }
        }
      }

      const waveform =
        Array.isArray(r.waveform) && r.waveform.length > 0
          ? r.waveform
          : store.computeWaveformPeaks(localAudioPath, 64);

      store.upsertTrack(this.dbPath, {
        id: r.id,
        tiktok_id: r.tiktok_id || '',
        platform: r.platform || 'tiktok',
        title: r.title || 'Peak Audio Track',
        author: r.author || '',
        source_url: r.source_url || '',
        audio_path: localAudioPath,
        video_path: null,
        cover_path: localCoverPath,
        format: ext,
        duration_ms: Number(r.duration_ms || 0),
        file_size_bytes: audioBuf.length,
        added_at_ms: Number(r.added_at_ms || Date.now()),
        waveform,
      });
      downloaded++;
    }

    // 3) Sync playlists bidirectionally
    onStage?.('Synchronizuję playlisty…');
    const latestLocal = store.loadState(this.dbPath);
    const mergedPlaylists = mergePlaylistsLogic(latestLocal.playlists, remotePlaylists || []);
    store.saveStateAtomic(this.dbPath, {
      ...latestLocal,
      playlists: mergedPlaylists,
    });

    for (const pl of mergedPlaylists) {
      await this.supabase.from('playlists').upsert(
        {
          id: pl.id,
          user_id: uid,
          name: pl.name,
          accent_hex: pl.accent_hex || '#38BDF8',
          track_ids: pl.track_ids || [],
          created_at_ms: pl.created_at_ms || Date.now(),
        },
        { onConflict: 'user_id,id' },
      );
    }

    return { uploaded, downloaded, playlistsSynced: mergedPlaylists.length };
  }

  async deleteTrackRemote(trackId, format) {
    const info = await this.getSessionInfo();
    if (!info.signedIn) return;
    await this.supabase.from('tracks').delete().eq('id', trackId);
    await this.supabase.storage
      .from(config.BUCKET)
      .remove([`${info.userId}/audio/${trackId}.${format || 'mp3'}`, `${info.userId}/covers/${trackId}.jpg`]);
  }

  async deletePlaylistRemote(playlistId) {
    const info = await this.getSessionInfo();
    if (!info.signedIn) return;
    await this.supabase.from('playlists').delete().eq('id', playlistId);
  }
}

module.exports = {
  PeakCloudSync,
  mergePlaylistsLogic,
  mimeForExt,
};
