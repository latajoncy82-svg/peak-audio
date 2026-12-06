use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MediaSourceInfo {
    pub platform: String,
    pub url: String,
    pub item_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ResolvedTrackMeta {
    pub id: String,
    #[serde(default)]
    pub platform: String,
    pub title: String,
    pub author: String,
    pub music_title: String,
    pub music_author: String,
    pub duration_sec: u64,
    pub music_url: Option<String>,
    pub video_url: Option<String>,
    #[serde(default)]
    pub video_has_audio: bool,
    pub cover_url: Option<String>,
}

const TIKTOK_HOSTS: [&str; 6] = [
    "tiktok.com",
    "www.tiktok.com",
    "m.tiktok.com",
    "vm.tiktok.com",
    "vt.tiktok.com",
    "v.tiktok.com",
];

const INSTAGRAM_HOSTS: [&str; 4] = [
    "instagram.com",
    "www.instagram.com",
    "m.instagram.com",
    "instagr.am",
];

const YOUTUBE_HOSTS: [&str; 5] = [
    "youtube.com",
    "www.youtube.com",
    "m.youtube.com",
    "music.youtube.com",
    "youtu.be",
];

fn host_matches(host: &str, allowed: &[&str], suffix: &str) -> bool {
    let lower = host.to_ascii_lowercase();
    allowed.iter().any(|h| lower == *h) || lower.ends_with(suffix)
}

fn is_valid_tiktok_host(host: &str) -> bool {
    host_matches(host, &TIKTOK_HOSTS, ".tiktok.com")
}

fn is_valid_instagram_host(host: &str) -> bool {
    host_matches(host, &INSTAGRAM_HOSTS, ".instagram.com")
}

fn is_valid_youtube_host(host: &str) -> bool {
    host_matches(host, &YOUTUBE_HOSTS, ".youtube.com")
}

fn decode_percent_basic(s: &str) -> String {
    s.replace("%3F", "?")
        .replace("%3f", "?")
        .replace("%3D", "=")
        .replace("%3d", "=")
        .replace("%26", "&")
        .replace("%2F", "/")
        .replace("%2f", "/")
        .replace("%23", "#")
}

fn extract_youtube_id(host: &str, path_and_query: &str) -> Option<String> {
    let (path, query) = match path_and_query.split_once('?') {
        Some((p, q)) => (p, Some(q)),
        None => (path_and_query, None),
    };
    let clean_path = path.trim_start_matches('/');

    if host.eq_ignore_ascii_case("youtu.be") {
        let seg = clean_path.split(['/', '#']).next().unwrap_or("");
        if is_valid_yt_id(seg) {
            return Some(seg.to_string());
        }
    }

    for prefix in ["shorts/", "embed/", "live/", "v/"] {
        if let Some(rest) = clean_path.strip_prefix(prefix) {
            let seg = rest.split(['/', '#']).next().unwrap_or("");
            if is_valid_yt_id(seg) {
                return Some(seg.to_string());
            }
        }
    }

    if let Some(q) = query {
        for pair in q.split('&') {
            if let Some(val) = pair.strip_prefix("v=") {
                let id = val.split('#').next().unwrap_or("");
                if is_valid_yt_id(id) {
                    return Some(id.to_string());
                }
            }
        }
        // Handle YouTube attribution_link?u=%2Fwatch%3Fv%3D...
        for pair in q.split('&') {
            if let Some(u_raw) = pair.strip_prefix("u=") {
                let decoded = decode_percent_basic(u_raw);
                if let Some(id) = extract_youtube_id(host, &decoded) {
                    return Some(id);
                }
            }
        }
    }
    None
}

fn is_valid_yt_id(s: &str) -> bool {
    s.len() == 11
        && s.bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

fn extract_instagram_shortcode(path_and_query: &str) -> Option<String> {
    let path = path_and_query.split(['?', '#']).next().unwrap_or("");
    let segments: Vec<&str> = path.split('/').filter(|s| !s.is_empty()).collect();
    if segments.first().is_some_and(|s| s.eq_ignore_ascii_case("share")) {
        return Some("share".to_string());
    }
    for pair in segments.windows(2) {
        let kind = pair[0].to_ascii_lowercase();
        if matches!(kind.as_str(), "reel" | "reels" | "p" | "tv") {
            let code = pair[1];
            if !code.is_empty()
                && code
                    .chars()
                    .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
            {
                return Some(code.to_string());
            }
        }
    }
    None
}

fn is_trim_punct(c: char) -> bool {
    matches!(
        c,
        '"' | '\''
            | '<'
            | '>'
            | '('
            | ')'
            | '['
            | ']'
            | '{'
            | '}'
            | ','
            | '.'
            | ';'
            | '!'
            | '?'
            | '”'
            | '“'
            | '„'
            | '»'
            | '«'
            | '…'
    )
}

fn normalize_candidate_url(token: &str) -> Option<String> {
    let trimmed = token.trim_matches(is_trim_punct);
    let candidate = if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        trimmed.to_string()
    } else if TIKTOK_HOSTS.iter().any(|h| trimmed.starts_with(&format!("{h}/")))
        || INSTAGRAM_HOSTS.iter().any(|h| trimmed.starts_with(&format!("{h}/")))
        || YOUTUBE_HOSTS.iter().any(|h| trimmed.starts_with(&format!("{h}/")))
    {
        format!("https://{trimmed}")
    } else {
        return None;
    };

    let clean = candidate.trim_end_matches(is_trim_punct);
    Some(clean.to_string())
}

/// Extracts TikTok, Instagram Reels, or YouTube Shorts source metadata from pasted/shared text.
pub fn extract_media_source(raw: &str) -> Option<MediaSourceInfo> {
    for token in raw.split_whitespace() {
        let candidate_opt = normalize_candidate_url(token).or_else(|| {
            let idx = match (token.find("https://"), token.find("http://")) {
                (Some(a), Some(b)) => Some(a.min(b)),
                (Some(a), None) => Some(a),
                (None, Some(b)) => Some(b),
                (None, None) => None,
            }?;
            normalize_candidate_url(&token[idx..])
        });
        let Some(candidate) = candidate_opt else {
            continue;
        };
        let after_scheme = candidate
            .strip_prefix("https://")
            .or_else(|| candidate.strip_prefix("http://"))?;
        let (host_port, rest) = match after_scheme.find('/') {
            Some(idx) => (&after_scheme[..idx], &after_scheme[idx..]),
            None => (after_scheme, "/"),
        };
        let host = host_port.split(':').next().unwrap_or("");

        if is_valid_tiktok_host(host) {
            return Some(MediaSourceInfo {
                platform: "tiktok".to_string(),
                url: candidate,
                item_id: String::new(),
            });
        }

        if is_valid_instagram_host(host) {
            if let Some(code) = extract_instagram_shortcode(rest) {
                return Some(MediaSourceInfo {
                    platform: "instagram".to_string(),
                    url: candidate,
                    item_id: code,
                });
            }
        }

        if is_valid_youtube_host(host) {
            if let Some(video_id) = extract_youtube_id(host, rest) {
                return Some(MediaSourceInfo {
                    platform: "youtube".to_string(),
                    url: candidate,
                    item_id: video_id,
                });
            }
        }
    }
    None
}

/// Backwards-compatible helper returning the first TikTok URL from raw share text.
pub fn extract_tiktok_url(raw: &str) -> Option<String> {
    extract_media_source(raw)
        .filter(|m| m.platform == "tiktok")
        .map(|m| m.url)
}

fn non_empty_str(val: Option<&Value>) -> Option<String> {
    val.and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn sanitize_title(raw: &str) -> String {
    let single_line: String = raw.split_whitespace().collect::<Vec<_>>().join(" ");
    let trimmed = single_line.trim();
    if trimmed.is_empty() {
        "Peak Audio Track".to_string()
    } else if trimmed.chars().count() > 140 {
        let truncated: String = trimmed.chars().take(137).collect();
        format!("{truncated}...")
    } else {
        trimmed.to_string()
    }
}

fn normalize_tikwm_url(url: String) -> String {
    if url.starts_with('/') {
        format!("https://www.tikwm.com{url}")
    } else {
        url
    }
}

fn is_audio_only_url(url: &str) -> bool {
    let path = url.split(['?', '#']).next().unwrap_or("").to_ascii_lowercase();
    [".mp3", ".m4a", ".aac", ".ogg", ".wav", ".flac"]
        .iter()
        .any(|ext| path.ends_with(ext))
}

/// Parses JSON returned by `https://www.tikwm.com/api/?url=...`.
pub fn parse_tikwm_json(json: &str) -> Result<ResolvedTrackMeta, String> {
    let root: Value = serde_json::from_str(json).map_err(|e| format!("Invalid JSON: {e}"))?;
    let code = root.get("code").and_then(|v| v.as_i64()).unwrap_or(-1);
    if code != 0 {
        let msg = root
            .get("msg")
            .and_then(|v| v.as_str())
            .unwrap_or("TikWM API returned an error");
        return Err(msg.to_string());
    }

    let data = root
        .get("data")
        .ok_or_else(|| "Missing 'data' object in TikWM response".to_string())?;

    let id = non_empty_str(data.get("id")).unwrap_or_else(|| "tiktok".to_string());

    let author_obj = data.get("author");
    let author_nick = author_obj.and_then(|a| non_empty_str(a.get("nickname")));
    let author_uid = author_obj.and_then(|a| non_empty_str(a.get("unique_id")));
    let author = author_nick
        .or(author_uid)
        .unwrap_or_else(|| "TikTok Creator".to_string());

    let music_info = data.get("music_info");
    let music_title = music_info
        .and_then(|m| non_empty_str(m.get("title")))
        .unwrap_or_else(|| "Original Sound".to_string());
    let music_author = music_info
        .and_then(|m| non_empty_str(m.get("author")))
        .unwrap_or_else(|| author.clone());

    let raw_title = non_empty_str(data.get("title"))
        .unwrap_or_else(|| format!("{music_title} — {music_author}"));
    let title = sanitize_title(&raw_title);

    let duration_sec = data
        .get("duration")
        .and_then(|v| v.as_u64())
        .filter(|&d| d > 0)
        .or_else(|| {
            music_info
                .and_then(|m| m.get("duration"))
                .and_then(|v| v.as_u64())
                .filter(|&d| d > 0)
        })
        .unwrap_or(0);

    let raw_music_url = non_empty_str(data.get("music"))
        .or_else(|| music_info.and_then(|m| non_empty_str(m.get("play"))))
        .map(normalize_tikwm_url);
    let raw_video_url = non_empty_str(data.get("play"))
        .or_else(|| non_empty_str(data.get("wmplay")))
        .or_else(|| non_empty_str(data.get("hdplay")))
        .map(normalize_tikwm_url);

    let is_photo_or_audio_only = (raw_video_url.is_some() && raw_video_url == raw_music_url)
        || raw_video_url.as_deref().is_some_and(is_audio_only_url);

    let music_url = raw_music_url.or_else(|| {
        if is_photo_or_audio_only {
            raw_video_url.clone()
        } else {
            None
        }
    });
    let video_url = if is_photo_or_audio_only {
        None
    } else {
        raw_video_url
    };
    let cover_url = non_empty_str(data.get("cover"))
        .or_else(|| non_empty_str(data.get("origin_cover")))
        .or_else(|| music_info.and_then(|m| non_empty_str(m.get("cover"))))
        .or_else(|| {
            data.get("images")
                .and_then(|v| v.as_array())
                .and_then(|arr| arr.first())
                .and_then(|v| non_empty_str(Some(v)))
        })
        .map(normalize_tikwm_url);

    if music_url.is_none() && video_url.is_none() {
        return Err("No audio or video stream URL found in TikWM response".to_string());
    }

    Ok(ResolvedTrackMeta {
        id,
        platform: "tiktok".to_string(),
        title,
        author,
        music_title,
        music_author,
        duration_sec,
        music_url,
        video_url: video_url.clone(),
        video_has_audio: video_url.is_some(),
        cover_url,
    })
}

fn extract_script_json<'a>(html: &'a str, script_id: &str) -> Option<&'a str> {
    let marker = format!("id=\"{script_id}\"");
    let alt_marker = format!("id='{script_id}'");
    let start_idx = html.find(&marker).or_else(|| html.find(&alt_marker))?;
    let after_tag = &html[start_idx..];
    let gt = after_tag.find('>')?;
    let json_start = &after_tag[gt + 1..];
    let end_idx = json_start.find("</script>")?;
    Some(json_start[..end_idx].trim())
}

fn extract_item_struct(root: &Value) -> Option<&Value> {
    if let Some(item) = root
        .pointer("/__DEFAULT_SCOPE__/webapp.video-detail/itemInfo/itemStruct")
    {
        return Some(item);
    }
    if let Some(item_module) = root.get("ItemModule").and_then(|v| v.as_object()) {
        if let Some((_, first_item)) = item_module.iter().next() {
            return Some(first_item);
        }
    }
    None
}

/// Fallback HTML parser extracting rehydration JSON from TikTok web pages.
pub fn parse_tiktok_html(html: &str) -> Result<ResolvedTrackMeta, String> {
    let script_json = extract_script_json(html, "__UNIVERSAL_DATA_FOR_REHYDRATION__")
        .or_else(|| extract_script_json(html, "SIGI_STATE"))
        .ok_or_else(|| "Could not locate TikTok rehydration JSON in HTML".to_string())?;

    let root: Value =
        serde_json::from_str(script_json).map_err(|e| format!("Invalid HTML script JSON: {e}"))?;

    let item = extract_item_struct(&root)
        .ok_or_else(|| "Video metadata block missing in TikTok HTML".to_string())?;

    let id = non_empty_str(item.get("id")).unwrap_or_else(|| "tiktok".to_string());
    let author_obj = item.get("author");
    let author = author_obj
        .and_then(|a| non_empty_str(a.get("nickname")))
        .or_else(|| author_obj.and_then(|a| non_empty_str(a.get("uniqueId"))))
        .unwrap_or_else(|| "TikTok Creator".to_string());

    let music_obj = item.get("music");
    let music_title = music_obj
        .and_then(|m| non_empty_str(m.get("title")))
        .unwrap_or_else(|| "Original Sound".to_string());
    let music_author = music_obj
        .and_then(|m| non_empty_str(m.get("authorName")))
        .unwrap_or_else(|| author.clone());

    let raw_title = non_empty_str(item.get("desc"))
        .unwrap_or_else(|| format!("{music_title} — {music_author}"));
    let title = sanitize_title(&raw_title);

    let video_obj = item.get("video");
    let duration_sec = music_obj
        .and_then(|m| m.get("duration"))
        .and_then(|v| v.as_u64())
        .filter(|&d| d > 0)
        .or_else(|| {
            video_obj
                .and_then(|v| v.get("duration"))
                .and_then(|v| v.as_u64())
                .filter(|&d| d > 0)
        })
        .unwrap_or(0);

    let is_image_post = item.get("imagePost").is_some();
    let raw_music_url = music_obj.and_then(|m| non_empty_str(m.get("playUrl")));
    let raw_video_url = video_obj
        .and_then(|v| non_empty_str(v.get("playAddr")))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("downloadAddr"))));

    let is_photo_or_audio_only = is_image_post
        || (raw_video_url.is_some() && raw_video_url == raw_music_url)
        || raw_video_url.as_deref().is_some_and(is_audio_only_url);

    let music_url = raw_music_url.or_else(|| {
        if is_photo_or_audio_only {
            raw_video_url.clone()
        } else {
            None
        }
    });
    let video_url = if is_photo_or_audio_only {
        None
    } else {
        raw_video_url
    };
    let cover_url = item
        .pointer("/imagePost/images/0/imageURL/urlList/0")
        .or_else(|| item.pointer("/imagePost/cover/imageURL/urlList/0"))
        .and_then(|v| non_empty_str(Some(v)))
        .or_else(|| music_obj.and_then(|m| non_empty_str(m.get("coverLarge"))))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("cover"))))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("originCover"))));

    if music_url.is_none() && video_url.is_none() {
        return Err("No playable media URL found in TikTok HTML".to_string());
    }

    Ok(ResolvedTrackMeta {
        id,
        platform: "tiktok".to_string(),
        title,
        author,
        music_title,
        music_author,
        duration_sec,
        music_url,
        video_url: video_url.clone(),
        video_has_audio: video_url.is_some(),
        cover_url,
    })
}

/// Parses YouTube Innertube `/youtubei/v1/player` JSON (e.g. `IOS` client).
pub fn parse_youtube_player_json(json: &str) -> Result<ResolvedTrackMeta, String> {
    let root: Value = serde_json::from_str(json).map_err(|e| format!("Invalid YouTube JSON: {e}"))?;
    let status = root
        .pointer("/playabilityStatus/status")
        .and_then(|v| v.as_str())
        .unwrap_or("UNKNOWN");
    if status != "OK" {
        let reason = root
            .pointer("/playabilityStatus/reason")
            .and_then(|v| v.as_str())
            .unwrap_or("Film YouTube niedostępny lub wymaga logowania");
        return Err(format!("{status}: {reason}"));
    }

    let details = root
        .get("videoDetails")
        .ok_or_else(|| "Missing videoDetails in YouTube response".to_string())?;
    let id = non_empty_str(details.get("videoId")).unwrap_or_else(|| "yt".to_string());
    let title = sanitize_title(
        &non_empty_str(details.get("title")).unwrap_or_else(|| "YouTube Shorts".to_string()),
    );
    let author =
        non_empty_str(details.get("author")).unwrap_or_else(|| "YouTube Creator".to_string());
    let duration_sec = details
        .get("lengthSeconds")
        .and_then(|v| {
            v.as_u64()
                .or_else(|| v.as_str().and_then(|s| s.parse::<u64>().ok()))
        })
        .unwrap_or(0);

    let cover_url = details
        .pointer("/thumbnail/thumbnails")
        .and_then(|v| v.as_array())
        .and_then(|arr| arr.last())
        .and_then(|t| non_empty_str(t.get("url")));

    let streaming = root
        .get("streamingData")
        .ok_or_else(|| "Missing streamingData in YouTube response".to_string())?;

    let progressive: Vec<&Value> = streaming
        .get("formats")
        .and_then(|v| v.as_array())
        .map(|a| a.iter().collect())
        .unwrap_or_default();
    let adaptive: Vec<&Value> = streaming
        .get("adaptiveFormats")
        .and_then(|v| v.as_array())
        .map(|a| a.iter().collect())
        .unwrap_or_default();

    // Pick best audio stream (itag 140 m4a preferred -> 139 -> any audio/mp4 -> any audio -> progressive)
    let pick_by_itag = |list: &[&Value], target_itag: i64| -> Option<String> {
        list.iter()
            .find(|f| f.get("itag").and_then(|v| v.as_i64()) == Some(target_itag))
            .and_then(|f| non_empty_str(f.get("url")))
    };

    let music_url = pick_by_itag(&adaptive, 140)
        .or_else(|| pick_by_itag(&adaptive, 139))
        .or_else(|| {
            adaptive
                .iter()
                .find(|f| {
                    f.get("mimeType")
                        .and_then(|m| m.as_str())
                        .map(|m| m.starts_with("audio/mp4"))
                        .unwrap_or(false)
                        && non_empty_str(f.get("url")).is_some()
                })
                .and_then(|f| non_empty_str(f.get("url")))
        })
        .or_else(|| {
            adaptive
                .iter()
                .find(|f| {
                    f.get("mimeType")
                        .and_then(|m| m.as_str())
                        .map(|m| m.starts_with("audio/"))
                        .unwrap_or(false)
                        && non_empty_str(f.get("url")).is_some()
                })
                .and_then(|f| non_empty_str(f.get("url")))
        })
        .or_else(|| {
            progressive
                .iter()
                .find_map(|f| non_empty_str(f.get("url")))
        });

    // Pick low-quality H.264 MP4 video stream (prefer progressive 360p itag 18, otherwise adaptive 240p/144p/360p H.264)
    let mut video_has_audio = false;
    let video_url = if let Some(prog_low) = progressive
        .iter()
        .filter(|f| {
            let mime = f.get("mimeType").and_then(|m| m.as_str()).unwrap_or("");
            mime.starts_with("video/mp4") && non_empty_str(f.get("url")).is_some()
        })
        .min_by_key(|f| f.get("height").and_then(|h| h.as_u64()).unwrap_or(9999))
        .and_then(|f| non_empty_str(f.get("url")))
    {
        video_has_audio = true;
        Some(prog_low)
    } else {
        let mut h264_candidates: Vec<(u64, String)> = adaptive
            .iter()
            .filter_map(|f| {
                let mime = f.get("mimeType").and_then(|m| m.as_str())?;
                if !mime.starts_with("video/mp4") || !mime.contains("avc1") {
                    return None;
                }
                let url = non_empty_str(f.get("url"))?;
                let height = f.get("height").and_then(|h| h.as_u64()).unwrap_or(360);
                // Prefer 240p/360p over tiny 144p or heavy 720p+
                let score = match height {
                    240 => 0,
                    360 => 1,
                    144 => 2,
                    480 => 3,
                    other => 10 + other,
                };
                Some((score, url))
            })
            .collect();
        h264_candidates.sort_by_key(|(score, _)| *score);
        h264_candidates.into_iter().next().map(|(_, u)| u)
    };

    if music_url.is_none() && video_url.is_none() {
        return Err("No direct stream URL found in YouTube streamingData".to_string());
    }

    Ok(ResolvedTrackMeta {
        id,
        platform: "youtube".to_string(),
        title: title.clone(),
        author: author.clone(),
        music_title: title,
        music_author: author,
        duration_sec,
        music_url,
        video_url,
        video_has_audio,
        cover_url,
    })
}

fn has_valid_video_versions(obj: &serde_json::Map<String, Value>) -> bool {
    obj.get("video_versions")
        .and_then(|v| v.as_array())
        .map(|arr| {
            arr.iter().any(|entry| {
                entry
                    .get("url")
                    .and_then(|u| u.as_str())
                    .map(|u| u.starts_with("http"))
                    .unwrap_or(false)
            })
        })
        .unwrap_or(false)
}

fn find_first_http_field_recursive(val: &Value, keys: &[&str]) -> Option<String> {
    match val {
        Value::Object(map) => {
            for k in keys {
                if let Some(raw) = non_empty_str(map.get(*k)) {
                    let clean = unescape_ig_url(&raw);
                    if clean.starts_with("http") {
                        return Some(clean);
                    }
                }
            }
            for (_, v) in map {
                if let Some(found) = find_first_http_field_recursive(v, keys) {
                    return Some(found);
                }
            }
            None
        }
        Value::Array(arr) => {
            for item in arr {
                if let Some(found) = find_first_http_field_recursive(item, keys) {
                    return Some(found);
                }
            }
            None
        }
        _ => None,
    }
}

fn pick_ig_audio_only_url(media: &Value) -> Option<String> {
    const POINTERS: [&str; 9] = [
        "/music_metadata/music_info/music_asset_info/progressive_download_url",
        "/music_metadata/music_info/music_asset_info/fast_start_progressive_download_url",
        "/music_metadata/original_sound_info/progressive_download_url",
        "/clips_metadata/music_info/music_asset_info/progressive_download_url",
        "/clips_metadata/music_info/music_asset_info/fast_start_progressive_download_url",
        "/clips_metadata/original_sound_info/progressive_download_url",
        "/music_info/music_asset_info/progressive_download_url",
        "/music_info/music_asset_info/fast_start_progressive_download_url",
        "/audio_asset_info/progressive_download_url",
    ];
    for ptr in POINTERS {
        if let Some(raw) = media.pointer(ptr).and_then(|v| v.as_str()).map(str::trim).filter(|s| !s.is_empty()) {
            let clean = unescape_ig_url(raw);
            if clean.starts_with("http") {
                return Some(clean);
            }
        }
    }

    for dash_ptr in [
        "/music_metadata/music_info/music_asset_info/dash_manifest",
        "/clips_metadata/music_info/music_asset_info/dash_manifest",
        "/music_info/music_asset_info/dash_manifest",
    ] {
        if let Some(xml) = media.pointer(dash_ptr).and_then(|v| v.as_str()) {
            let (dash_audio, _) = extract_dash_urls(xml);
            if dash_audio.is_some() {
                return dash_audio;
            }
        }
    }

    for sub_key in ["music_metadata", "clips_metadata", "music_info", "audio_asset_info"] {
        if let Some(sub) = media.get(sub_key) {
            if let Some(found) = find_first_http_field_recursive(
                sub,
                &["progressive_download_url", "fast_start_progressive_download_url"],
            ) {
                return Some(found);
            }
        }
    }
    None
}

fn media_object_has_stream(obj: &serde_json::Map<String, Value>) -> bool {
    has_valid_video_versions(obj)
        || non_empty_str(obj.get("video_url")).is_some()
        || non_empty_str(obj.get("video_dash_manifest"))
            .is_some_and(|xml| xml.contains("<BaseURL>"))
}

fn value_has_ig_media_stream(val: &Value) -> bool {
    val.as_object().is_some_and(media_object_has_stream)
        || extract_carousel_video_slide(val).is_some()
        || pick_ig_audio_only_url(val).is_some()
}

fn extract_carousel_video_slide<'a>(media: &'a Value) -> Option<&'a Value> {
    if let Some(arr) = media.get("carousel_media").and_then(|v| v.as_array()) {
        for slide in arr {
            if let Some(obj) = slide.as_object() {
                if media_object_has_stream(obj) {
                    return Some(slide);
                }
            }
        }
    }
    if let Some(edges) = media
        .pointer("/edge_sidecar_to_children/edges")
        .and_then(|v| v.as_array())
    {
        for edge in edges {
            if let Some(node) = edge.get("node") {
                if let Some(obj) = node.as_object() {
                    if media_object_has_stream(obj) {
                        return Some(node);
                    }
                }
            }
        }
    }
    None
}

fn find_instagram_media_object<'a>(val: &'a Value) -> Option<&'a Value> {
    match val {
        Value::Object(map) => {
            if let Some(gated) = map.get("if_not_gated_logged_out") {
                if value_has_ig_media_stream(gated) {
                    return Some(gated);
                }
            }
            if value_has_ig_media_stream(val) {
                return Some(val);
            }
            for (_, v) in map {
                if let Some(found) = find_instagram_media_object(v) {
                    return Some(found);
                }
            }
            None
        }
        Value::Array(arr) => {
            for item in arr {
                if let Some(found) = find_instagram_media_object(item) {
                    return Some(found);
                }
            }
            None
        }
        _ => None,
    }
}

/// Parses Instagram GraphQL, RelayPrefetchedStreamCache (`xig_polaris_media`), or REST JSON.
pub fn parse_instagram_json(json: &str) -> Result<ResolvedTrackMeta, String> {
    let root: Value =
        serde_json::from_str(json).map_err(|e| format!("Invalid Instagram JSON: {e}"))?;

    if let Some(media) = root
        .pointer("/data/xig_polaris_media/if_not_gated_logged_out")
        .or_else(|| root.pointer("/data/xdt_shortcode_media"))
        .or_else(|| root.pointer("/data/shortcode_media"))
    {
        if !media.is_null() {
            if let Ok(parsed) = parse_ig_media_node(media) {
                return Ok(parsed);
            }
        }
    }

    if let Some(item) = root
        .get("items")
        .and_then(|v| v.as_array())
        .and_then(|a| a.first())
    {
        if let Ok(parsed) = parse_ig_media_node(item) {
            return Ok(parsed);
        }
    }

    if let Some(media) = find_instagram_media_object(&root) {
        return parse_ig_media_node(media);
    }

    Err("Instagram response did not include media metadata (może być prywatny lub ograniczony)".to_string())
}

fn pick_lowest_ig_video_url(media: &Value) -> Option<String> {
    if let Some(arr) = media.get("video_versions").and_then(|v| v.as_array()) {
        let mut candidates: Vec<(u64, String)> = arr
            .iter()
            .filter_map(|entry| {
                let raw = non_empty_str(entry.get("url"))?;
                let url = unescape_ig_url(&raw);
                if !url.starts_with("http") {
                    return None;
                }
                let width = entry.get("width").and_then(|w| w.as_u64());
                let vtype = entry.get("type").and_then(|t| t.as_u64()).unwrap_or(999);
                let rank = if let Some(w) = width {
                    w
                } else if vtype == 101 {
                    1
                } else if vtype == 102 {
                    2
                } else {
                    100 + vtype
                };
                Some((rank, url))
            })
            .collect();
        candidates.sort_by_key(|(rank, _)| *rank);
        if let Some((_, url)) = candidates.into_iter().next() {
            return Some(url);
        }
    }
    non_empty_str(media.get("video_url")).map(|u| unescape_ig_url(&u))
}

fn extract_attr_u64(text: &str, attr: &str) -> Option<u64> {
    let needle = format!("{attr}=\"");
    let start = text.rfind(&needle)? + needle.len();
    let rest = &text[start..];
    let end = rest.find('"')?;
    rest[..end].parse::<u64>().ok()
}

fn extract_dash_urls(xml: &str) -> (Option<String>, Option<String>) {
    let mut audio_url: Option<String> = None;
    let mut video_candidates: Vec<(u64, String)> = Vec::new();

    for part in xml.split("<AdaptationSet").skip(1) {
        let block = part.split("</AdaptationSet>").next().unwrap_or(part);
        let is_audio = block.contains("contentType=\"audio\"") || block.contains("mimeType=\"audio/");
        let is_video = block.contains("contentType=\"video\"") || block.contains("mimeType=\"video/");

        let mut cursor = block;
        while let Some(b_start) = cursor.find("<BaseURL>") {
            let prefix = &cursor[..b_start];
            let after_tag = &cursor[b_start + "<BaseURL>".len()..];
            let Some(b_end) = after_tag.find("</BaseURL>") else {
                break;
            };
            let raw_url = after_tag[..b_end].trim();
            let clean = unescape_ig_url(raw_url);
            if clean.starts_with("http") {
                if is_audio && audio_url.is_none() {
                    audio_url = Some(clean);
                } else if is_video {
                    let rank = extract_attr_u64(prefix, "width")
                        .or_else(|| extract_attr_u64(prefix, "height"))
                        .or_else(|| extract_attr_u64(prefix, "bandwidth"))
                        .unwrap_or(10_000);
                    video_candidates.push((rank, clean));
                }
            }
            cursor = &after_tag[b_end + "</BaseURL>".len()..];
        }
    }

    video_candidates.sort_by_key(|(rank, _)| *rank);
    let video_url = video_candidates.into_iter().next().map(|(_, u)| u);
    (audio_url, video_url)
}

fn parse_ig_media_node(media: &Value) -> Result<ResolvedTrackMeta, String> {
    let slide = extract_carousel_video_slide(media);
    let stream_node = if media.as_object().is_some_and(|m| has_valid_video_versions(m) || non_empty_str(m.get("video_url")).is_some()) {
        media
    } else if let Some(s) = slide {
        s
    } else {
        media
    };

    let id = non_empty_str(media.get("code"))
        .or_else(|| non_empty_str(media.get("shortcode")))
        .or_else(|| non_empty_str(media.get("id")))
        .or_else(|| non_empty_str(media.get("pk")))
        .unwrap_or_else(|| "ig_reel".to_string());

    let author = media
        .pointer("/user/username")
        .or_else(|| media.pointer("/owner/username"))
        .or_else(|| media.pointer("/user/full_name"))
        .or_else(|| media.pointer("/owner/full_name"))
        .or_else(|| media.pointer("/clips_metadata/music_info/music_asset_info/display_artist"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
        .unwrap_or_else(|| "Instagram Creator".to_string());

    let caption = media
        .pointer("/caption/text")
        .or_else(|| media.pointer("/edge_media_to_caption/edges/0/node/text"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned);

    let music_title = media
        .pointer("/clips_metadata/music_info/music_asset_info/title")
        .or_else(|| media.pointer("/music_metadata/music_info/music_asset_info/title"))
        .or_else(|| media.pointer("/clips_music_attribution_info/song_name"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
        .unwrap_or_else(|| "Instagram Audio".to_string());

    let music_author = media
        .pointer("/clips_metadata/music_info/music_asset_info/display_artist")
        .or_else(|| media.pointer("/music_metadata/music_info/music_asset_info/display_artist"))
        .or_else(|| media.pointer("/clips_music_attribution_info/artist_name"))
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
        .unwrap_or_else(|| author.clone());

    let title = sanitize_title(
        &caption.unwrap_or_else(|| format!("{music_title} — {music_author}")),
    );

    let duration_sec = media
        .get("video_duration")
        .and_then(|v| v.as_f64())
        .or_else(|| stream_node.get("video_duration").and_then(|v| v.as_f64()))
        .map(|d| d.round().max(0.0) as u64)
        .filter(|&d| d > 0)
        .or_else(|| {
            media
                .pointer("/music_metadata/music_info/music_asset_info/duration_in_ms")
                .or_else(|| media.pointer("/clips_metadata/music_info/music_asset_info/duration_in_ms"))
                .and_then(|v| v.as_u64())
                .map(|ms| (ms / 1000).max(1))
        })
        .unwrap_or(0);

    let cover_url = media
        .pointer("/image_versions2/candidates/0/url")
        .and_then(|v| v.as_str())
        .map(unescape_ig_url)
        .or_else(|| {
            stream_node
                .pointer("/image_versions2/candidates/0/url")
                .and_then(|v| v.as_str())
                .map(unescape_ig_url)
        })
        .or_else(|| {
            media
                .pointer("/carousel_media/0/image_versions2/candidates/0/url")
                .and_then(|v| v.as_str())
                .map(unescape_ig_url)
        })
        .or_else(|| {
            media
                .pointer("/edge_sidecar_to_children/edges/0/node/display_url")
                .and_then(|v| v.as_str())
                .map(unescape_ig_url)
        })
        .or_else(|| non_empty_str(media.get("display_url")).map(|u| unescape_ig_url(&u)))
        .or_else(|| non_empty_str(stream_node.get("display_url")).map(|u| unescape_ig_url(&u)))
        .or_else(|| non_empty_str(media.get("thumbnail_src")).map(|u| unescape_ig_url(&u)));

    let progressive_url = pick_lowest_ig_video_url(stream_node);
    if let Some(vurl) = progressive_url {
        return Ok(ResolvedTrackMeta {
            id,
            platform: "instagram".to_string(),
            title,
            author,
            music_title,
            music_author,
            duration_sec,
            music_url: Some(vurl.clone()),
            video_url: Some(vurl),
            video_has_audio: true,
            cover_url,
        });
    }

    if let Some(dash_xml) = non_empty_str(stream_node.get("video_dash_manifest"))
        .or_else(|| non_empty_str(media.get("video_dash_manifest")))
    {
        let (dash_audio, dash_video) = extract_dash_urls(&dash_xml);
        let music_url = dash_audio.or_else(|| dash_video.clone());
        let video_url = dash_video;
        if music_url.is_some() || video_url.is_some() {
            let video_has_audio = music_url.is_some() && music_url == video_url;
            return Ok(ResolvedTrackMeta {
                id,
                platform: "instagram".to_string(),
                title,
                author,
                music_title,
                music_author,
                duration_sec,
                music_url,
                video_url,
                video_has_audio,
                cover_url,
            });
        }
    }

    if let Some(audio_only_url) = pick_ig_audio_only_url(media)
        .or_else(|| pick_ig_audio_only_url(stream_node))
    {
        return Ok(ResolvedTrackMeta {
            id,
            platform: "instagram".to_string(),
            title,
            author,
            music_title,
            music_author,
            duration_sec,
            music_url: Some(audio_only_url),
            video_url: None,
            video_has_audio: false,
            cover_url,
        });
    }

    Err("Brak strumienia audio ani wideo w odpowiedzi Instagrama".to_string())
}

fn unescape_ig_url(raw: &str) -> String {
    raw.replace("\\/", "/")
        .replace("\\u0026", "&")
        .replace("\\u002F", "/")
        .replace("\\u0025", "%")
        .replace("&amp;", "&")
}

fn find_json_string_field(haystack: &str, key: &str) -> Option<String> {
    let pattern = format!("\"{key}\":\"");
    let start = haystack.find(&pattern)? + pattern.len();
    let rest = &haystack[start..];
    let end = rest.find('"')?;
    let val = unescape_ig_url(&rest[..end]);
    if val.starts_with("http") {
        Some(val)
    } else {
        None
    }
}

fn find_meta_content(html: &str, property: &str) -> Option<String> {
    let needle1 = format!("property=\"{property}\"");
    let needle2 = format!("property='{property}'");
    let idx = html.find(&needle1).or_else(|| html.find(&needle2))?;
    let window = &html[idx..html.len().min(idx + 800)];
    let c_idx = window.find("content=\"").map(|i| i + 9)?;
    let rest = &window[c_idx..];
    let end = rest.find('"')?;
    let val = unescape_ig_url(&rest[..end]);
    if val.is_empty() {
        None
    } else {
        Some(val)
    }
}

/// Fallback Instagram HTML/embed parser looking for Relay `<script type="application/json">` blocks, `video_url`, or OpenGraph tags.
pub fn parse_instagram_html(html: &str) -> Result<ResolvedTrackMeta, String> {
    let mut cursor = html;
    while let Some(tag_start) = cursor.find("<script") {
        let after_script = &cursor[tag_start..];
        let Some(gt) = after_script.find('>') else {
            break;
        };
        let header = &after_script[..gt];
        let body_start = &after_script[gt + 1..];
        let Some(end_script) = body_start.find("</script>") else {
            break;
        };
        let body = body_start[..end_script].trim();
        if header.contains("application/json")
            && (body.contains("video_versions")
                || body.contains("xig_polaris_media")
                || body.contains("progressive_download_url")
                || body.contains("music_asset_info")
                || body.contains("music_metadata"))
        {
            if let Ok(meta) = parse_instagram_json(body) {
                return Ok(meta);
            }
        }
        cursor = &body_start[end_script + 9..];
    }

    let video_url = find_json_string_field(html, "video_url")
        .or_else(|| find_meta_content(html, "og:video"))
        .or_else(|| find_meta_content(html, "og:video:secure_url"));

    let cover_url = find_json_string_field(html, "display_url")
        .or_else(|| find_meta_content(html, "og:image"));

    let title = find_meta_content(html, "og:title")
        .map(|s| sanitize_title(&s))
        .unwrap_or_else(|| "Instagram Reel".to_string());

    if video_url.is_none() {
        if let Some(audio_only) = find_json_string_field(html, "progressive_download_url")
            .or_else(|| find_json_string_field(html, "fast_start_progressive_download_url"))
        {
            return Ok(ResolvedTrackMeta {
                id: "ig_audio".to_string(),
                platform: "instagram".to_string(),
                title,
                author: "Instagram".to_string(),
                music_title: "Instagram Audio".to_string(),
                music_author: "Instagram".to_string(),
                duration_sec: 0,
                music_url: Some(audio_only),
                video_url: None,
                video_has_audio: false,
                cover_url,
            });
        }
        return Err("Nie znaleziono bezpośredniego linku wideo ani audio w stronie Instagrama".to_string());
    }

    Ok(ResolvedTrackMeta {
        id: "ig_reel".to_string(),
        platform: "instagram".to_string(),
        title,
        author: "Instagram".to_string(),
        music_title: "Instagram Audio".to_string(),
        music_author: "Instagram".to_string(),
        duration_sec: 0,
        music_url: video_url.clone(),
        video_url,
        video_has_audio: true,
        cover_url,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_url_from_polish_share_text() {
        let text = "Zobacz ten film na TikToku! https://vm.tiktok.com/ZNe12345/ polecam!";
        assert_eq!(
            extract_tiktok_url(text).as_deref(),
            Some("https://vm.tiktok.com/ZNe12345/")
        );
    }

    #[test]
    fn extracts_youtube_shorts_and_instagram_sources() {
        let yt = extract_media_source("Sprawdź ten edit https://youtube.com/shorts/jNQXAC9IVRw?si=abc!").unwrap();
        assert_eq!(yt.platform, "youtube");
        assert_eq!(yt.item_id, "jNQXAC9IVRw");

        let yt_short_link = extract_media_source("https://youtu.be/dQw4w9WgXcQ").unwrap();
        assert_eq!(yt_short_link.platform, "youtube");
        assert_eq!(yt_short_link.item_id, "dQw4w9WgXcQ");

        let ig = extract_media_source("https://www.instagram.com/reel/C5X2x6QSt5n/?igsh=xyz").unwrap();
        assert_eq!(ig.platform, "instagram");
        assert_eq!(ig.item_id, "C5X2x6QSt5n");
    }

    #[test]
    fn ignores_non_supported_url() {
        assert_eq!(
            extract_media_source("https://example.com/fake-tiktok.com/video/1"),
            None
        );
    }

    #[test]
    fn parses_youtube_innertube_json() {
        let sample = r#"{
            "playabilityStatus": { "status": "OK" },
            "videoDetails": {
                "videoId": "jNQXAC9IVRw",
                "title": "Me at the zoo",
                "author": "jawed",
                "lengthSeconds": "19",
                "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/jNQXAC9IVRw/hqdefault.jpg" }] }
            },
            "streamingData": {
                "adaptiveFormats": [
                    { "itag": 133, "mimeType": "video/mp4; codecs=\"avc1.4D400C\"", "height": 240, "url": "https://rr.googlevideo.com/v240" },
                    { "itag": 137, "mimeType": "video/mp4; codecs=\"avc1.640028\"", "height": 1080, "url": "https://rr.googlevideo.com/v1080" },
                    { "itag": 140, "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "url": "https://rr.googlevideo.com/a140" }
                ]
            }
        }"#;
        let meta = parse_youtube_player_json(sample).unwrap();
        assert_eq!(meta.platform, "youtube");
        assert_eq!(meta.id, "jNQXAC9IVRw");
        assert_eq!(meta.duration_sec, 19);
        assert_eq!(meta.music_url.as_deref(), Some("https://rr.googlevideo.com/a140"));
        assert_eq!(meta.video_url.as_deref(), Some("https://rr.googlevideo.com/v240"));
        assert!(!meta.video_has_audio);
    }

    #[test]
    fn parses_instagram_graphql_and_html() {
        let gql = r#"{
            "data": {
                "xdt_shortcode_media": {
                    "shortcode": "C5X2x6QSt5n",
                    "video_duration": 14.6,
                    "display_url": "https://cdninstagram.com/cover.jpg",
                    "video_versions": [
                        { "width": 720, "url": "https://cdninstagram.com/hd.mp4" },
                        { "width": 360, "url": "https://cdninstagram.com/low.mp4" }
                    ],
                    "owner": { "username": "peak_edits" },
                    "edge_media_to_caption": { "edges": [{ "node": { "text": "Alpine Edit" } }] }
                }
            }
        }"#;
        let meta = parse_instagram_json(gql).unwrap();
        assert_eq!(meta.platform, "instagram");
        assert_eq!(meta.title, "Alpine Edit");
        assert_eq!(meta.video_url.as_deref(), Some("https://cdninstagram.com/low.mp4"));
        assert!(meta.video_has_audio);

        let html = r#"<html><meta property="og:title" content="Test Edit"/><script>{"video_url":"https:\/\/cdninstagram.com\/v.mp4\u0026a=1"}</script></html>"#;
        let hmeta = parse_instagram_html(html).unwrap();
        assert_eq!(hmeta.video_url.as_deref(), Some("https://cdninstagram.com/v.mp4&a=1"));

        let relay = r#"{"require":[["RelayPrefetchedStreamCache","next",[],[],{"__bbox":{"result":{"data":{"xig_polaris_media":{"if_not_gated_logged_out":{"code":"Chunk8-jurw","user":{"username":"instagram"},"caption":{"text":"Reel Relay Edit"},"image_versions2":{"candidates":[{"url":"https://scontent.cdninstagram.com/c.jpg"}]},"video_versions":[{"type":102,"url":"https://instagram.fpoz5-1.fna.fbcdn.net/v2.mp4?efg=ab\u00253D"},{"type":101,"url":"https://instagram.fpoz5-1.fna.fbcdn.net/v1.mp4?efg=ab\u00253D"}]}}}}}}]]}"#;
        let rmeta = parse_instagram_json(relay).unwrap();
        assert_eq!(rmeta.id, "Chunk8-jurw");
        assert_eq!(rmeta.author, "instagram");
        assert_eq!(rmeta.title, "Reel Relay Edit");
        assert_eq!(rmeta.video_url.as_deref(), Some("https://instagram.fpoz5-1.fna.fbcdn.net/v1.mp4?efg=ab%3D"));
        assert_eq!(rmeta.cover_url.as_deref(), Some("https://scontent.cdninstagram.com/c.jpg"));
    }

    #[test]
    fn parses_tikwm_json_successfully() {
        let sample = r#"{
            "code": 0,
            "msg": "success",
            "data": {
                "id": "7106594312292453675",
                "title": "Test audio track",
                "duration": 24,
                "cover": "https://cdn.example/cover.jpg",
                "play": "https://cdn.example/video.mp4",
                "music": "https://cdn.example/music.mp3",
                "music_info": {
                    "title": "Cool Sound",
                    "author": "DJ Peak",
                    "duration": 24,
                    "cover": "https://cdn.example/music_cover.jpg"
                },
                "author": {
                    "unique_id": "djpeak",
                    "nickname": "DJ Peak Official"
                }
            }
        }"#;
        let meta = parse_tikwm_json(sample).expect("parse should succeed");
        assert_eq!(meta.id, "7106594312292453675");
        assert_eq!(meta.platform, "tiktok");
        assert_eq!(meta.music_url.as_deref(), Some("https://cdn.example/music.mp3"));
        assert_eq!(meta.video_url.as_deref(), Some("https://cdn.example/video.mp4"));
        assert!(meta.video_has_audio);
    }

    #[test]
    fn parses_tiktok_rehydration_html() {
        let html = r#"<html><head></head><body>
        <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
        {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"itemInfo":{"itemStruct":{
            "id":"998877",
            "desc":"Night drive phonk",
            "author":{"nickname":"Peak Beats"},
            "music":{"title":"Phonk Loop","authorName":"Peak Beats","playUrl":"https://cdn.example/loop.mp3","coverLarge":"https://cdn.example/c.jpg","duration":18},
            "video":{"playAddr":"https://cdn.example/v.mp4","duration":18}
        }}}}}
        </script></body></html>"#;

        let meta = parse_tiktok_html(html).expect("html parse should succeed");
        assert_eq!(meta.id, "998877");
        assert_eq!(meta.title, "Night drive phonk");
        assert_eq!(meta.music_url.as_deref(), Some("https://cdn.example/loop.mp3"));
        assert_eq!(meta.duration_sec, 18);
    }

    #[test]
    fn extracts_instagram_username_in_path_and_glued_urls() {
        let ig = extract_media_source("https://www.instagram.com/creator_name/reel/C5X2x6QSt5n/?igsh=1").unwrap();
        assert_eq!(ig.platform, "instagram");
        assert_eq!(ig.item_id, "C5X2x6QSt5n");

        let glued = extract_media_source("Sprawdź:https://vm.tiktok.com/ZNe999/!").unwrap();
        assert_eq!(glued.platform, "tiktok");
        assert_eq!(glued.url, "https://vm.tiktok.com/ZNe999/");
    }

    #[test]
    fn extracts_youtube_attribution_link() {
        let yt = extract_media_source("https://www.youtube.com/attribution_link?u=%2Fwatch%3Fv%3DjNQXAC9IVRw%26feature%3Dshare").unwrap();
        assert_eq!(yt.platform, "youtube");
        assert_eq!(yt.item_id, "jNQXAC9IVRw");
    }

    #[test]
    fn parses_instagram_carousel_and_dash_manifest() {
        let carousel = r#"{
            "items": [{
                "code": "Caro123",
                "user": { "username": "peak_creator" },
                "carousel_media": [
                    { "image_versions2": { "candidates": [{ "url": "https://cdninstagram.com/photo.jpg" }] } },
                    { "video_versions": [{ "width": 480, "url": "https://cdninstagram.com/slide2.mp4" }] }
                ]
            }]
        }"#;
        let meta = parse_instagram_json(carousel).unwrap();
        assert_eq!(meta.id, "Caro123");
        assert_eq!(meta.video_url.as_deref(), Some("https://cdninstagram.com/slide2.mp4"));
        assert!(meta.video_has_audio);

        let dash = r#"{
            "data": {
                "xdt_shortcode_media": {
                    "shortcode": "Dash999",
                    "owner": { "username": "dash_artist" },
                    "display_url": "https://cdninstagram.com/cover.jpg",
                    "video_dash_manifest": "<MPD><Period><AdaptationSet contentType=\"video\"><Representation width=\"720\"><BaseURL>https://cdninstagram.com/v720.mp4&amp;k=1</BaseURL></Representation><Representation width=\"360\"><BaseURL>https://cdninstagram.com/v360.mp4&amp;k=1</BaseURL></Representation></AdaptationSet><AdaptationSet contentType=\"audio\"><Representation><BaseURL>https://cdninstagram.com/a128.m4a&amp;k=1</BaseURL></Representation></AdaptationSet></Period></MPD>"
                }
            }
        }"#;
        let dmeta = parse_instagram_json(dash).unwrap();
        assert_eq!(dmeta.id, "Dash999");
        assert_eq!(dmeta.music_url.as_deref(), Some("https://cdninstagram.com/a128.m4a&k=1"));
        assert_eq!(dmeta.video_url.as_deref(), Some("https://cdninstagram.com/v360.mp4&k=1"));
        assert!(!dmeta.video_has_audio);
    }

    #[test]
    fn normalizes_relative_tikwm_urls() {
        let sample = r#"{
            "code": 0,
            "data": {
                "id": "123",
                "title": "Relative paths",
                "play": "/video/media/play/123.mp4",
                "music": "/video/media/music/123.mp3",
                "images": ["/video/media/cover/123.jpg"]
            }
        }"#;
        let meta = parse_tikwm_json(sample).unwrap();
        assert_eq!(meta.video_url.as_deref(), Some("https://www.tikwm.com/video/media/play/123.mp4"));
        assert_eq!(meta.music_url.as_deref(), Some("https://www.tikwm.com/video/media/music/123.mp3"));
        assert_eq!(meta.cover_url.as_deref(), Some("https://www.tikwm.com/video/media/cover/123.jpg"));
    }

    #[test]
    fn parses_tikwm_photo_slideshow_where_play_equals_music() {
        let sample = r#"{
            "code": 0,
            "data": {
                "id": "741234567890",
                "title": "Mountain photo slideshow",
                "duration": 0,
                "play": "https://sf16-ies-music-va.tiktokcdn.com/obj/ies-music-tx/741234.mp3",
                "music": "https://sf16-ies-music-va.tiktokcdn.com/obj/ies-music-tx/741234.mp3",
                "music_info": {
                    "title": "Alpine Synth",
                    "author": "DJ Photo",
                    "duration": 22
                },
                "images": [
                    "https://p16-sign-va.tiktokcdn.com/slide1.jpg",
                    "https://p16-sign-va.tiktokcdn.com/slide2.jpg"
                ],
                "author": { "nickname": "Photo Creator" }
            }
        }"#;
        let meta = parse_tikwm_json(sample).expect("photo slideshow should parse cleanly");
        assert!(meta.video_url.is_none());
        assert!(!meta.video_has_audio);
        assert_eq!(
            meta.music_url.as_deref(),
            Some("https://sf16-ies-music-va.tiktokcdn.com/obj/ies-music-tx/741234.mp3")
        );
        assert_eq!(meta.duration_sec, 22);
        assert_eq!(
            meta.cover_url.as_deref(),
            Some("https://p16-sign-va.tiktokcdn.com/slide1.jpg")
        );
    }

    #[test]
    fn parses_tiktok_html_photo_post() {
        let html = r#"<html><body>
        <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
        {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"itemInfo":{"itemStruct":{
            "id":"555666",
            "desc":"Photo dump edit",
            "author":{"nickname":"PhotoUser"},
            "music":{"title":"Slide Audio","authorName":"PhotoUser","playUrl":"https://cdn.example/slide.mp3","duration":15},
            "imagePost":{"images":[{"imageURL":{"urlList":["https://cdn.example/photo1.jpg"]}}]}
        }}}}}
        </script></body></html>"#;
        let meta = parse_tiktok_html(html).expect("photo HTML should parse");
        assert!(meta.video_url.is_none());
        assert!(!meta.video_has_audio);
        assert_eq!(meta.music_url.as_deref(), Some("https://cdn.example/slide.mp3"));
        assert_eq!(meta.cover_url.as_deref(), Some("https://cdn.example/photo1.jpg"));
        assert_eq!(meta.duration_sec, 15);
    }

    #[test]
    fn parses_instagram_photo_post_with_music() {
        let ig_photo = r#"{
            "data": {
                "xig_polaris_media": {
                    "if_not_gated_logged_out": {
                        "code": "PhotoMusic1",
                        "user": { "username": "photo_artist" },
                        "caption": { "text": "Only photo + music" },
                        "image_versions2": { "candidates": [{ "url": "https://cdninstagram.com/pic1.jpg" }] },
                        "music_metadata": {
                            "music_info": {
                                "music_asset_info": {
                                    "title": "Midnight Song",
                                    "display_artist": "Sound Artist",
                                    "duration_in_ms": 27000,
                                    "progressive_download_url": "https://scontent.cdninstagram.com/song.m4a?efg=ab\u0026_nc=1"
                                }
                            }
                        }
                    }
                }
            }
        }"#;
        let meta = parse_instagram_json(ig_photo).expect("IG photo with music should parse");
        assert!(meta.video_url.is_none());
        assert!(!meta.video_has_audio);
        assert_eq!(
            meta.music_url.as_deref(),
            Some("https://scontent.cdninstagram.com/song.m4a?efg=ab&_nc=1")
        );
        assert_eq!(meta.cover_url.as_deref(), Some("https://cdninstagram.com/pic1.jpg"));
        assert_eq!(meta.duration_sec, 27);
    }
}
