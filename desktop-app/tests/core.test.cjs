const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const {
  extractMediaSource,
  stripByteRangeParams,
  parseTikwmResponse,
  parseIgObject,
  sniffFormat,
} = require('../electron/mediaExtractor.cjs');
const { computeWaveformPeaks } = require('../electron/store.cjs');
const { mergePlaylistsLogic, mimeForExt } = require('../electron/cloudSync.cjs');

test('extracts TikTok, Instagram /p/ and /reel/, and YouTube Shorts URLs', () => {
  const tt = extractMediaSource('Zobacz:https://vm.tiktok.com/ZNe999/!');
  assert.equal(tt.platform, 'tiktok');
  assert.equal(tt.url, 'https://vm.tiktok.com/ZNe999/');

  const ig = extractMediaSource('https://www.instagram.com/creator/p/AbC123_x/?igsh=1');
  assert.equal(ig.platform, 'instagram');
  assert.equal(ig.item_id, 'AbC123_x');

  const yt = extractMediaSource('https://youtube.com/shorts/jNQXAC9IVRw?si=1');
  assert.equal(yt.platform, 'youtube');
  assert.equal(yt.item_id, 'jNQXAC9IVRw');
});

test('handles TikTok photo slideshow where play equals music', () => {
  const parsed = parseTikwmResponse({
    code: 0,
    data: {
      id: '777',
      title: 'Photo Audio',
      duration: 0,
      play: 'https://cdn.example/audio.mp3',
      music: 'https://cdn.example/audio.mp3',
      music_info: { duration: 19, author: 'DJ Photo' },
      images: ['https://cdn.example/img1.jpg'],
    },
  });
  assert.equal(parsed.video_url, null);
  assert.equal(parsed.music_url, 'https://cdn.example/audio.mp3');
  assert.equal(parsed.duration_sec, 19);
  assert.equal(parsed.cover_url, 'https://cdn.example/img1.jpg');
});

test('extracts Instagram photo post with music_metadata progressive_download_url', () => {
  const parsed = parseIgObject({
    data: {
      xig_polaris_media: {
        if_not_gated_logged_out: {
          code: 'IgPhoto1',
          user: { username: 'artist' },
          image_versions2: { candidates: [{ url: 'https://cdninstagram.com/c.jpg' }] },
          music_metadata: {
            music_info: {
              music_asset_info: {
                title: 'Track Name',
                duration_in_ms: 21000,
                progressive_download_url: 'https://scontent.cdninstagram.com/track.m4a',
              },
            },
          },
        },
      },
    },
  });
  assert.equal(parsed.id, 'IgPhoto1');
  assert.equal(parsed.music_url, 'https://scontent.cdninstagram.com/track.m4a');
  assert.equal(parsed.video_url, null);
  assert.equal(parsed.duration_sec, 21);
});

test('strips DASH bytestart/byteend and sniffs audio headers', () => {
  assert.equal(
    stripByteRangeParams('https://fbcdn.net/v.mp4?bytestart=0&byteend=999&a=1'),
    'https://fbcdn.net/v.mp4?a=1',
  );
  assert.equal(sniffFormat(Buffer.from('ID3\x03\x00')), 'mp3');
  assert.equal(sniffFormat(Buffer.from('<!DOCTYPE html>')), 'invalid');
  assert.equal(mimeForExt('m4a'), 'audio/mp4');
});

test('computes 64-bar waveform and merges phone+PC playlists', () => {
  const tmpFile = path.join(os.tmpdir(), 'peak_pc_wave_test.mp3');
  fs.writeFileSync(tmpFile, Buffer.alloc(4096, 170));
  const peaks = computeWaveformPeaks(tmpFile, 64);
  fs.unlinkSync(tmpFile);
  assert.equal(peaks.length, 64);

  const merged = mergePlaylistsLogic(
    [{ id: 'pl_1', name: 'A', track_ids: ['t1'] }],
    [
      { id: 'pl_1', name: 'A', track_ids: ['t1', 't2'] },
      { id: 'pl_2', name: 'B', track_ids: ['t3'] },
    ],
  );
  assert.equal(merged.length, 2);
  assert.deepEqual(merged[0].track_ids, ['t1', 't2']);
});
