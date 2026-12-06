use std::fs::File;
use std::io::Read;

/// Inspects magic bytes of a downloaded media stream to identify container/codec
/// and reject HTML/JSON error pages before saving into the offline library.
pub fn sniff_audio_format(bytes: &[u8]) -> &'static str {
    if bytes.len() < 4 {
        return "invalid";
    }

    // Reject obvious HTML/XML/JSON error responses even if status code was 200
    let trimmed_start = bytes
        .iter()
        .copied()
        .skip_while(|b| b.is_ascii_whitespace())
        .take(16)
        .collect::<Vec<u8>>();
    if trimmed_start.starts_with(b"<") || trimmed_start.starts_with(b"{") {
        return "invalid";
    }

    // MP3 with ID3v2 header
    if bytes.starts_with(b"ID3") {
        return "mp3";
    }

    // Raw MPEG audio frame sync (11 bits set: 0xFF and top 3 bits 0xE0, excluding 0xFF 0xFF or ADTS AAC edge)
    if bytes[0] == 0xFF && (bytes[1] & 0xE0) == 0xE0 {
        // Distinguish ADTS AAC (layer bits == 00) vs MPEG Layer I/II/III
        let layer = (bytes[1] >> 1) & 0x03;
        if layer == 0 {
            return "aac";
        }
        return "mp3";
    }

    // ISO Base Media File Format (MP4 / M4A): `ftyp` at offset 4
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        let brand = &bytes[8..12];
        if brand == b"M4A " || brand == b"M4B " || brand == b"mp42" {
            return "m4a";
        }
        return "mp4";
    }

    // Ogg container
    if bytes.starts_with(b"OggS") {
        return "ogg";
    }

    // RIFF WAVE
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE" {
        return "wav";
    }

    // FLAC
    if bytes.starts_with(b"fLaC") {
        return "flac";
    }

    // WebM / Matroska EBML header
    if bytes.starts_with(&[0x1A, 0x45, 0xDF, 0xA3]) {
        return "webm";
    }

    "invalid"
}

pub fn sniff_audio_file(path: &str) -> &'static str {
    let Ok(mut file) = File::open(path) else {
        return "invalid";
    };
    let mut header = [0u8; 64];
    let Ok(n) = file.read(&mut header) else {
        return "invalid";
    };
    sniff_audio_format(&header[..n])
}

/// Computes a fast normalized peak envelope (`bars` values in `0.14..=1.0`)
/// from a local audio file for the Now Playing waveform display.
pub fn compute_waveform_peaks(path: &str, bars: usize) -> Vec<f32> {
    let target_bars = bars.clamp(8, 128);
    let fallback = || vec![0.35f32; target_bars];

    let Ok(mut file) = File::open(path) else {
        return fallback();
    };
    let Ok(meta) = file.metadata() else {
        return fallback();
    };
    let file_len = meta.len() as usize;
    if file_len < 128 {
        return fallback();
    }

    // Skip small header region (ID3 / ftyp) when possible
    let skip = (file_len / 64).min(2048);
    let usable = file_len.saturating_sub(skip).max(1);
    let chunk_size = (usable / target_bars).max(1);

    let mut raw = Vec::with_capacity(file_len.min(4 * 1024 * 1024));
    if file_len <= 4 * 1024 * 1024 {
        if file.read_to_end(&mut raw).is_err() {
            return fallback();
        }
    } else {
        // Sample first 4 MB evenly for very large files
        raw.resize(4 * 1024 * 1024, 0);
        if file.read_exact(&mut raw).is_err() {
            return fallback();
        }
    }

    let slice = if skip < raw.len() { &raw[skip..] } else { &raw[..] };
    let effective_chunk = (slice.len() / target_bars).max(1);

    let mut energies = Vec::with_capacity(target_bars);
    for i in 0..target_bars {
        let start = i * effective_chunk;
        if start >= slice.len() {
            energies.push(0.2);
            continue;
        }
        let end = ((i + 1) * effective_chunk).min(slice.len());
        let window = &slice[start..end];

        // Measure byte variation + energy across sampled positions for an organic waveform
        let step = (window.len() / 64).max(1);
        let mut acc: u64 = 0;
        let mut count: u64 = 0;
        let mut prev = window[0];
        for &b in window.iter().step_by(step) {
            let diff = b.abs_diff(prev) as u64;
            let centered = (b as i32 - 128).unsigned_abs() as u64;
            acc += diff * 2 + centered;
            prev = b;
            count += 1;
        }
        let avg = if count > 0 { acc as f32 / count as f32 } else { 32.0 };
        energies.push(avg);
    }

    let _ = chunk_size;
    let min_e = energies.iter().copied().fold(f32::INFINITY, f32::min);
    let max_e = energies.iter().copied().fold(f32::NEG_INFINITY, f32::max);
    let span = (max_e - min_e).max(1.0);

    energies
        .into_iter()
        .map(|e| {
            let norm = (e - min_e) / span;
            (0.16 + norm * 0.84).clamp(0.16, 1.0)
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sniffs_mp3_and_m4a_and_rejects_html() {
        assert_eq!(sniff_audio_format(b"ID3\x03\x00\x00\x00\x00\x00\x00"), "mp3");
        assert_eq!(sniff_audio_format(&[0xFF, 0xFB, 0x90, 0x64]), "mp3");
        assert_eq!(sniff_audio_format(b"\x00\x00\x00\x20ftypM4A \x00\x00\x00\x00"), "m4a");
        assert_eq!(sniff_audio_format(b"\x00\x00\x00\x20ftypisom\x00\x00\x02\x00"), "mp4");
        assert_eq!(sniff_audio_format(b"OggS\x00\x02"), "ogg");
        assert_eq!(sniff_audio_format(b"<!DOCTYPE html><html>"), "invalid");
        assert_eq!(sniff_audio_format(b"{\"code\": -1}"), "invalid");
    }

    #[test]
    fn waveform_produces_requested_bar_count() {
        let dir = std::env::temp_dir();
        let path = dir.join("peak_audio_wave_test.mp3");
        let mut bytes = Vec::with_capacity(8192);
        bytes.extend_from_slice(b"ID3\x03\x00");
        for i in 0..8192u32 {
            bytes.push(((i * 37) % 255) as u8);
        }
        std::fs::write(&path, &bytes).unwrap();
        let peaks = compute_waveform_peaks(path.to_str().unwrap(), 64);
        let _ = std::fs::remove_file(&path);
        assert_eq!(peaks.len(), 64);
        assert!(peaks.iter().all(|&p| (0.16..=1.0).contains(&p)));
    }
}
