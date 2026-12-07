const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { computeWaveformPeaks } = require('./store.cjs');

const DESKTOP_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

const YOUTUBE_CLIENTS = [
  {
    clientName: 'ANDROID',
    clientVersion: '20.10.38',
    userAgent: 'com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip',
    extra: { androidSdkVersion: 34 },
  },
  {
    clientName: 'IOS',
    clientVersion: '20.10.4',
    userAgent: 'com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)',
    extra: { deviceModel: 'iPhone16,2' },
  },
  {
    clientName: 'ANDROID_VR',
    clientVersion: '1.61.48',
    userAgent:
      'com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip',
    extra: { deviceMake: 'Oculus', deviceModel: 'Quest 3', androidSdkVersion: 32 },
  },
];

const TIKTOK_HOSTS = ['tiktok.com', 'www.tiktok.com', 'm.tiktok.com', 'vm.tiktok.com', 'vt.tiktok.com', 'v.tiktok.com'];
const IG_HOSTS = ['instagram.com', 'www.instagram.com', 'm.instagram.com', 'instagr.am'];
const YT_HOSTS = ['youtube.com', 'www.youtube.com', 'm.youtube.com', 'music.youtube.com', 'youtu.be'];

function hostMatches(host, allowed, suffix) {
  const lower = String(host || '').toLowerCase();
  return allowed.includes(lower) || lower.endsWith(suffix);
}

function trimPunct(token) {
  return String(token || '').replace(/^["'<(\[{,.;!?]+|["'>)\]},.;!?…”“„»«]+$/g, '');
}

function isValidYtId(s) {
  return /^[A-Za-z0-9_-]{11}$/.test(String(s || ''));
}

function extractYoutubeId(host, rest) {
  const [p, q] = String(rest || '').split('?');
  const cleanPath = p.replace(/^\/+/, '');
  if (host.toLowerCase() === 'youtu.be') {
    const seg = cleanPath.split(/[\/#]/)[0];
    if (isValidYtId(seg)) return seg;
  }
  for (const prefix of ['shorts/', 'embed/', 'live/', 'v/']) {
    if (cleanPath.startsWith(prefix)) {
      const seg = cleanPath.slice(prefix.length).split(/[\/#]/)[0];
      if (isValidYtId(seg)) return seg;
    }
  }
  if (q) {
    const params = new URLSearchParams(q);
    const v = params.get('v');
    if (isValidYtId(v)) return v;
    const u = params.get('u');
    if (u) {
      const inner = extractYoutubeId(host, u);
      if (inner) return inner;
    }
  }
  return null;
}

function extractInstagramShortcode(rest) {
  const cleanPath = String(rest || '').split(/[?#]/)[0];
  const segments = cleanPath.split('/').filter(Boolean);
  if (segments[0] && segments[0].toLowerCase() === 'share') return 'share';
  for (let i = 0; i < segments.length - 1; i++) {
    const kind = segments[i].toLowerCase();
    if (['reel', 'reels', 'p', 'tv'].includes(kind) && /^[A-Za-z0-9_-]+$/.test(segments[i + 1])) {
      return segments[i + 1];
    }
  }
  return null;
}

function extractMediaSource(raw) {
  const tokens = String(raw || '').split(/\s+/);
  for (const rawTok of tokens) {
    let tok = trimPunct(rawTok);
    if (!/^https?:\/\//i.test(tok)) {
      const idx = tok.search(/https?:\/\//i);
      if (idx >= 0) {
        tok = trimPunct(tok.slice(idx));
      } else if (
        TIKTOK_HOSTS.some((h) => tok.startsWith(`${h}/`)) ||
        IG_HOSTS.some((h) => tok.startsWith(`${h}/`)) ||
        YT_HOSTS.some((h) => tok.startsWith(`${h}/`))
      ) {
        tok = `https://${tok}`;
      } else {
        continue;
      }
    }
    try {
      const u = new URL(tok);
      const rest = u.pathname + u.search + u.hash;
      if (hostMatches(u.hostname, TIKTOK_HOSTS, '.tiktok.com')) {
        return { platform: 'tiktok', url: tok, item_id: '' };
      }
      if (hostMatches(u.hostname, IG_HOSTS, '.instagram.com')) {
        const code = extractInstagramShortcode(rest);
        if (code) return { platform: 'instagram', url: tok, item_id: code };
      }
      if (hostMatches(u.hostname, YT_HOSTS, '.youtube.com')) {
        const vid = extractYoutubeId(u.hostname, rest);
        if (vid) return { platform: 'youtube', url: tok, item_id: vid };
      }
    } catch {
      continue;
    }
  }
  return null;
}

function stripByteRangeParams(url) {
  try {
    const u = new URL(url);
    u.searchParams.delete('bytestart');
    u.searchParams.delete('byteend');
    return u.toString();
  } catch {
    return url;
  }
}

function sanitizeTitle(raw) {
  const single = String(raw || '').replace(/\s+/g, ' ').trim();
  if (!single) return 'Peak Audio Track';
  return single.length > 140 ? `${single.slice(0, 137)}...` : single;
}

function isAudioOnlyUrl(url) {
  const clean = String(url || '').split(/[?#]/)[0].toLowerCase();
  return ['.mp3', '.m4a', '.aac', '.ogg', '.wav', '.flac'].some((ext) => clean.endsWith(ext));
}

function parseTikwmResponse(json) {
  const root = typeof json === 'string' ? JSON.parse(json) : json;
  if (root.code !== 0 || !root.data) {
    throw new Error(root.msg || 'TikWM API error');
  }
  const d = root.data;
  const mi = d.music_info || {};
  const author = d.author?.nickname || d.author?.unique_id || 'TikTok Creator';
  const musicTitle = mi.title || 'Original Sound';
  const musicAuthor = mi.author || author;
  const title = sanitizeTitle(d.title || `${musicTitle} — ${musicAuthor}`);
  const durationSec = Number(d.duration) > 0 ? Number(d.duration) : Number(mi.duration) || 0;

  const norm = (u) => (u && u.startsWith('/') ? `https://www.tikwm.com${u}` : u || null);
  const rawMusic = norm(d.music || mi.play);
  const rawPlay = norm(d.play || d.wmplay || d.hdplay);
  const isAudioOnly = (rawPlay && rawPlay === rawMusic) || isAudioOnlyUrl(rawPlay);
  const musicUrl = rawMusic || (isAudioOnly ? rawPlay : null);
  const videoUrl = isAudioOnly ? null : rawPlay;
  const coverUrl = norm(d.cover || d.origin_cover || mi.cover || (Array.isArray(d.images) ? d.images[0] : null));

  if (!musicUrl && !videoUrl) throw new Error('Brak strumienia w odpowiedzi TikWM');
  return {
    id: String(d.id || 'tiktok'),
    platform: 'tiktok',
    title,
    author,
    music_author: musicAuthor,
    duration_sec: durationSec,
    music_url: musicUrl,
    video_url: videoUrl,
    cover_url: coverUrl,
  };
}

function unescapeIgUrl(raw) {
  return String(raw || '')
    .replace(/\\\//g, '/')
    .replace(/\\u0026/g, '&')
    .replace(/\\u002F/gi, '/')
    .replace(/\\u0025/g, '%')
    .replace(/&amp;/g, '&');
}

function findIgMediaRecursive(val) {
  if (!val || typeof val !== 'object') return null;
  if (Array.isArray(val)) {
    for (const item of val) {
      const found = findIgMediaRecursive(item);
      if (found) return found;
    }
    return null;
  }
  if (val.if_not_gated_logged_out && typeof val.if_not_gated_logged_out === 'object') {
    const inner = findIgMediaRecursive(val.if_not_gated_logged_out);
    if (inner) return inner;
  }
  if (
    Array.isArray(val.video_versions) ||
    typeof val.video_url === 'string' ||
    (val.music_metadata?.music_info?.music_asset_info?.progressive_download_url) ||
    (val.clips_metadata?.music_info?.music_asset_info?.progressive_download_url) ||
    Array.isArray(val.carousel_media)
  ) {
    return val;
  }
  for (const v of Object.values(val)) {
    const found = findIgMediaRecursive(v);
    if (found) return found;
  }
  return null;
}

function parseIgObject(root) {
  const media =
    root?.data?.xig_polaris_media?.if_not_gated_logged_out ||
    root?.data?.xdt_shortcode_media ||
    root?.data?.shortcode_media ||
    root?.items?.[0] ||
    findIgMediaRecursive(root);
  if (!media) throw new Error('Brak danych Instagram');

  const slide =
    (Array.isArray(media.carousel_media) &&
      media.carousel_media.find((s) => Array.isArray(s.video_versions) || s.video_url)) ||
    media;

  let videoUrl = null;
  if (Array.isArray(slide.video_versions) && slide.video_versions.length > 0) {
    const sorted = [...slide.video_versions]
      .filter((v) => v.url)
      .sort((a, b) => (a.width || 999) - (b.width || 999));
    videoUrl = sorted[0]?.url ? unescapeIgUrl(sorted[0].url) : null;
  } else if (slide.video_url) {
    videoUrl = unescapeIgUrl(slide.video_url);
  }

  const audioUrl =
    media?.music_metadata?.music_info?.music_asset_info?.progressive_download_url ||
    media?.clips_metadata?.music_info?.music_asset_info?.progressive_download_url ||
    media?.music_info?.music_asset_info?.progressive_download_url ||
    null;

  const streamUrl = videoUrl || (audioUrl ? unescapeIgUrl(audioUrl) : null);
  if (!streamUrl) throw new Error('Brak strumienia audio/wideo na Instagramie');

  const author =
    media.user?.username ||
    media.owner?.username ||
    media.user?.full_name ||
    'Instagram Creator';
  const caption =
    media.caption?.text ||
    media.edge_media_to_caption?.edges?.[0]?.node?.text ||
    media.music_metadata?.music_info?.music_asset_info?.title ||
    media.clips_metadata?.music_info?.music_asset_info?.title ||
    'Instagram Audio';
  const coverRaw =
    media.image_versions2?.candidates?.[0]?.url ||
    slide.image_versions2?.candidates?.[0]?.url ||
    media.carousel_media?.[0]?.image_versions2?.candidates?.[0]?.url ||
    media.display_url ||
    null;

  const durationSec = Number(media.video_duration || 0) ||
    Math.round((Number(media.music_metadata?.music_info?.music_asset_info?.duration_in_ms || 0)) / 1000);

  return {
    id: String(media.code || media.shortcode || media.id || 'ig_reel'),
    platform: 'instagram',
    title: sanitizeTitle(caption),
    author,
    music_author: author,
    duration_sec: durationSec,
    music_url: streamUrl,
    video_url: videoUrl,
    cover_url: coverRaw ? unescapeIgUrl(coverRaw) : null,
  };
}

function sniffFormat(buf) {
  if (!buf || buf.length < 4) return 'invalid';
  const textStart = buf.subarray(0, 16).toString('utf8').trimStart();
  if (textStart.startsWith('<') || textStart.startsWith('{')) return 'invalid';
  if (buf.subarray(0, 3).toString('ascii') === 'ID3') return 'mp3';
  if (buf[0] === 0xff && (buf[1] & 0xe0) === 0xe0) {
    return ((buf[1] >> 1) & 0x03) === 0 ? 'aac' : 'mp3';
  }
  if (buf.length >= 12 && buf.subarray(4, 8).toString('ascii') === 'ftyp') {
    const brand = buf.subarray(8, 12).toString('ascii');
    return brand === 'M4A ' || brand === 'M4B ' || brand === 'mp42' ? 'm4a' : 'mp4';
  }
  if (buf.subarray(0, 4).toString('ascii') === 'OggS') return 'ogg';
  if (buf.subarray(0, 4).toString('ascii') === 'RIFF' && buf.subarray(8, 12).toString('ascii') === 'WAVE') return 'wav';
  if (buf.subarray(0, 4).toString('ascii') === 'fLaC') return 'flac';
  if (buf[0] === 0x1a && buf[1] === 0x45 && buf[2] === 0xdf && buf[3] === 0xa3) return 'webm';
  return 'invalid';
}

async function probeReachable(url, headers) {
  try {
    const r = await fetch(url, {
      headers: { ...headers, Range: 'bytes=0-63' },
      redirect: 'follow',
    });
    return r.ok || r.status === 206;
  } catch {
    return false;
  }
}

async function resolveTikTok(url) {
  const headers = { 'User-Agent': DESKTOP_UA, Referer: 'https://www.tikwm.com/' };
  const encoded = encodeURIComponent(url);
  const res = await fetch(`https://www.tikwm.com/api/?url=${encoded}&hd=1`, { headers });
  const json = await res.json();
  if (json.code === 0 && json.data) {
    return { meta: parseTikwmResponse(json), headers };
  }
  if (String(json.msg || '').toLowerCase().includes('limit')) {
    await new Promise((r) => setTimeout(r, 1350));
    const retry = await fetch('https://www.tikwm.com/api/', {
      method: 'POST',
      headers: { ...headers, 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `url=${encoded}&hd=1`,
    });
    const retryJson = await retry.json();
    return { meta: parseTikwmResponse(retryJson), headers };
  }
  throw new Error(json.msg || 'Nie udało się pobrać danych z TikToka');
}

async function resolveYouTube(videoId) {
  let lastErr = 'YouTube nie udostępnił filmu';
  for (const client of YOUTUBE_CLIENTS) {
    try {
      const payload = {
        videoId,
        context: {
          client: {
            clientName: client.clientName,
            clientVersion: client.clientVersion,
            hl: 'en',
            gl: 'US',
            ...client.extra,
          },
        },
      };
      const r = await fetch('https://www.youtube.com/youtubei/v1/player?prettyPrint=false', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'User-Agent': client.userAgent },
        body: JSON.stringify(payload),
      });
      if (!r.ok) {
        lastErr = `YouTube HTTP ${r.status}`;
        continue;
      }
      const data = await r.json();
      if (data?.playabilityStatus?.status !== 'OK') {
        lastErr = data?.playabilityStatus?.reason || data?.playabilityStatus?.status || lastErr;
        continue;
      }
      const adaptive = data.streamingData?.adaptiveFormats || [];
      const prog = data.streamingData?.formats || [];
      const audioFmt =
        adaptive.find((f) => f.itag === 140 && f.url) ||
        adaptive.find((f) => f.itag === 139 && f.url) ||
        adaptive.find((f) => String(f.mimeType || '').startsWith('audio/') && f.url) ||
        prog.find((f) => f.url);
      if (!audioFmt?.url) {
        lastErr = 'Brak strumienia audio YouTube';
        continue;
      }
      const headers = { 'User-Agent': client.userAgent };
      const reachable = await probeReachable(audioFmt.url, headers);
      if (!reachable) {
        lastErr = 'Strumień YouTube odrzucił połączenie';
        continue;
      }
      const thumbs = data.videoDetails?.thumbnail?.thumbnails || [];
      const coverUrl = thumbs[thumbs.length - 1]?.url || null;
      return {
        meta: {
          id: data.videoDetails?.videoId || videoId,
          platform: 'youtube',
          title: sanitizeTitle(data.videoDetails?.title || 'YouTube Audio'),
          author: data.videoDetails?.author || 'YouTube',
          music_author: data.videoDetails?.author || 'YouTube',
          duration_sec: Number(data.videoDetails?.lengthSeconds || 0),
          music_url: audioFmt.url,
          video_url: null,
          cover_url: coverUrl,
        },
        headers,
      };
    } catch (e) {
      lastErr = e.message;
    }
  }
  throw new Error(lastErr);
}

async function resolveInstagramWithElectron(url) {
  const { BrowserWindow } = require('electron');
  return new Promise((resolve, reject) => {
    let settled = false;
    let capturedMp4 = null;
    let capturedAudio = null;
    let capturedTitle = 'Instagram Audio';
    let capturedCover = null;

    const win = new BrowserWindow({
      show: false,
      width: 960,
      height: 760,
      webPreferences: {
        sandbox: true,
        contextIsolation: true,
        nodeIntegration: false,
      },
    });
    win.webContents.setUserAgent(DESKTOP_UA);

    const finish = (err, meta) => {
      if (settled) return;
      settled = true;
      clearInterval(pollTimer);
      clearTimeout(timeoutTimer);
      if (!win.isDestroyed()) win.destroy();
      if (err) reject(err);
      else resolve({ meta, headers: { 'User-Agent': DESKTOP_UA, Referer: url } });
    };

    win.webContents.session.webRequest.onBeforeRequest(
      { urls: ['*://*.fbcdn.net/*', '*://*.cdninstagram.com/*'] },
      (details, callback) => {
        const u = details.url;
        const lower = u.toLowerCase();
        if (lower.includes('.mp4') || lower.includes('.m4a') || lower.includes('.mp3') || lower.includes('mime_type=audio')) {
          const clean = stripByteRangeParams(u);
          if (lower.includes('mime_type=audio') || lower.includes('dash_heaac') || lower.includes('.m4a') || lower.includes('.mp3')) {
            if (!capturedAudio) capturedAudio = clean;
          } else if (!lower.includes('bytestart=')) {
            capturedMp4 = clean;
          }
        }
        callback({});
      },
    );

    const pollTimer = setInterval(async () => {
      if (settled || win.isDestroyed()) return;
      try {
        const res = await win.webContents.executeJavaScript(`
          (function() {
            var btns = document.querySelectorAll('button, [role="button"]');
            for (var i = 0; i < btns.length; i++) {
              var txt = (btns[i].innerText || '').trim().toLowerCase();
              if (txt.includes('allow all') || txt.includes('zezwól na wszystkie') || txt.includes('accept all')) {
                try { btns[i].click(); } catch (e) {}
                break;
              }
            }
            var scripts = document.querySelectorAll('script[type="application/json"]');
            var payloads = [];
            for (var j = 0; j < scripts.length; j++) {
              var t = scripts[j].textContent || '';
              if (t.includes('video_versions') || t.includes('xig_polaris_media') || t.includes('progressive_download_url') || t.includes('carousel_media')) {
                payloads.push(t);
              }
            }
            var ogImg = document.querySelector('meta[property="og:image"]')?.getAttribute('content') || '';
            return { title: document.title || '', ogImg: ogImg, payloads: payloads };
          })();
        `);
        if (res.title && res.title !== 'Instagram') capturedTitle = res.title;
        if (res.ogImg) capturedCover = res.ogImg;
        for (const p of res.payloads || []) {
          try {
            const parsed = parseIgObject(JSON.parse(p));
            finish(null, parsed);
            return;
          } catch {
            // Try next script block
          }
        }
      } catch {
        // Ignore transient navigation errors
      }
    }, 450);

    const timeoutTimer = setTimeout(() => {
      const streamUrl = capturedMp4 || capturedAudio;
      if (streamUrl) {
        finish(null, {
          id: 'ig_' + crypto.randomUUID().slice(0, 8),
          platform: 'instagram',
          title: sanitizeTitle(capturedTitle),
          author: 'Instagram',
          music_author: 'Instagram',
          duration_sec: 0,
          music_url: streamUrl,
          video_url: capturedMp4,
          cover_url: capturedCover,
        });
      } else {
        finish(new Error('Przekroczono czas ładowania Instagrama (link może być prywatny).'));
      }
    }, 11500);

    win.loadURL(url).catch((e) => finish(e));
  });
}

async function downloadMediaFromUrl({ rawInput, dataDir, onProgress }) {
  onProgress?.({ fraction: 0.08, stageLabel: 'Analizuję link…' });
  const source = extractMediaSource(rawInput);
  if (!source) {
    throw new Error('Wklej prawidłowy link z TikToka, Instagrama lub YouTube Shorts.');
  }

  onProgress?.({ fraction: 0.2, stageLabel: `Łączę ze źródłem (${source.platform})…` });
  let resolved;
  if (source.platform === 'youtube') {
    resolved = await resolveYouTube(source.item_id);
  } else if (source.platform === 'instagram') {
    const targetUrl =
      source.item_id && source.item_id !== 'share'
        ? `https://www.instagram.com/${source.url.includes('/p/') ? 'p' : 'reel'}/${source.item_id}/`
        : source.url;
    try {
      resolved = await resolveInstagramWithElectron(targetUrl);
    } catch {
      if (source.item_id && source.item_id !== 'share') {
        const kind = source.url.includes('/p/') ? 'p' : 'reel';
        resolved = await resolveInstagramWithElectron(
          `https://www.instagram.com/${kind}/${source.item_id}/embed/captioned/`,
        );
      } else {
        throw new Error('Nie udało się pobrać z Instagrama.');
      }
    }
  } else {
    resolved = await resolveTikTok(source.url);
  }

  const { meta, headers } = resolved;
  const streamUrl = meta.music_url || meta.video_url;
  if (!streamUrl) throw new Error('Źródło nie zwróciło strumienia audio.');

  onProgress?.({ fraction: 0.45, stageLabel: 'Pobieram strumień audio…' });
  const trackId = `tr_${Date.now()}_${crypto.randomUUID().slice(0, 6)}`;
  const resp = await fetch(streamUrl, { headers, redirect: 'follow' });
  if (!resp.ok) throw new Error(`HTTP ${resp.status} podczas pobierania pliku.`);
  const arrayBuf = await resp.arrayBuffer();
  const buf = Buffer.from(arrayBuf);
  const fmt = sniffFormat(buf);
  if (fmt === 'invalid') {
    throw new Error('Serwer zwrócił nieprawidłowy format audio (możliwa blokada źródła).');
  }
  const ext = fmt === 'aac' ? 'm4a' : fmt;

  const audioDir = path.join(dataDir, 'audio');
  const coversDir = path.join(dataDir, 'covers');
  fs.mkdirSync(audioDir, { recursive: true });
  fs.mkdirSync(coversDir, { recursive: true });

  const audioPath = path.join(audioDir, `${trackId}.${ext}`);
  fs.writeFileSync(audioPath, buf);

  onProgress?.({ fraction: 0.8, stageLabel: 'Pobieram okładkę i analizuję falę dźwiękową…' });
  let coverPath = null;
  if (meta.cover_url) {
    try {
      const cRes = await fetch(meta.cover_url, { headers: { 'User-Agent': DESKTOP_UA } });
      if (cRes.ok) {
        const cBuf = Buffer.from(await cRes.arrayBuffer());
        if (cBuf.length > 512) {
          const destCover = path.join(coversDir, `${trackId}.jpg`);
          fs.writeFileSync(destCover, cBuf);
          coverPath = destCover;
        }
      }
    } catch {
      // Optional cover art
    }
  }

  const waveform = computeWaveformPeaks(audioPath, 64);
  onProgress?.({ fraction: 1, stageLabel: 'Zapisano offline!' });

  return {
    id: trackId,
    tiktok_id: meta.id,
    platform: source.platform,
    title: meta.title,
    author: meta.music_author || meta.author,
    source_url: source.url,
    audio_path: audioPath,
    video_path: null,
    cover_path: coverPath,
    format: ext,
    duration_ms: (meta.duration_sec || 0) * 1000,
    file_size_bytes: buf.length,
    added_at_ms: Date.now(),
    waveform,
  };
}

module.exports = {
  extractMediaSource,
  stripByteRangeParams,
  parseTikwmResponse,
  parseIgObject,
  sniffFormat,
  downloadMediaFromUrl,
};
