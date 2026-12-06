use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ResolvedTrackMeta {
    pub id: String,
    pub title: String,
    pub author: String,
    pub music_title: String,
    pub music_author: String,
    pub duration_sec: u64,
    pub music_url: Option<String>,
    pub video_url: Option<String>,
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

fn is_valid_tiktok_host(host: &str) -> bool {
    let lower = host.to_ascii_lowercase();
    TIKTOK_HOSTS.iter().any(|h| lower == *h) || lower.ends_with(".tiktok.com")
}

/// Extracts the first TikTok URL from arbitrary share-sheet text.
pub fn extract_tiktok_url(raw: &str) -> Option<String> {
    for token in raw.split_whitespace() {
        let trimmed = token.trim_matches(|c: char| {
            matches!(
                c,
                '"' | '\'' | '<' | '>' | '(' | ')' | '[' | ']' | '{' | '}' | ',' | '.' | ';' | '!' | '?'
            )
        });
        let candidate = if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
            trimmed.to_string()
        } else if trimmed.starts_with("vm.tiktok.com/")
            || trimmed.starts_with("vt.tiktok.com/")
            || trimmed.starts_with("www.tiktok.com/")
            || trimmed.starts_with("tiktok.com/")
            || trimmed.starts_with("m.tiktok.com/")
        {
            format!("https://{trimmed}")
        } else {
            continue;
        };

        let after_scheme = candidate
            .strip_prefix("https://")
            .or_else(|| candidate.strip_prefix("http://"))?;
        let host_port = after_scheme.split(['/', '?', '#']).next().unwrap_or("");
        let host = host_port.split(':').next().unwrap_or("");
        if is_valid_tiktok_host(host) {
            // Strip trailing punctuation again after any query string
            let clean = candidate.trim_end_matches(|c: char| matches!(c, '.' | ',' | ';' | ')' | ']' | '}'));
            return Some(clean.to_string());
        }
    }
    None
}

fn non_empty_str(val: Option<&Value>) -> Option<String> {
    val.and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn sanitize_title(raw: &str) -> String {
    let single_line: String = raw
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ");
    let trimmed = single_line.trim();
    if trimmed.is_empty() {
        "TikTok Audio".to_string()
    } else if trimmed.chars().count() > 140 {
        let truncated: String = trimmed.chars().take(137).collect();
        format!("{truncated}...")
    } else {
        trimmed.to_string()
    }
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
        .or_else(|| {
            music_info
                .and_then(|m| m.get("duration"))
                .and_then(|v| v.as_u64())
        })
        .unwrap_or(0);

    let music_url = non_empty_str(data.get("music"))
        .or_else(|| music_info.and_then(|m| non_empty_str(m.get("play"))));
    let video_url = non_empty_str(data.get("play"))
        .or_else(|| non_empty_str(data.get("hdplay")))
        .or_else(|| non_empty_str(data.get("wmplay")));
    let cover_url = non_empty_str(data.get("cover"))
        .or_else(|| non_empty_str(data.get("origin_cover")))
        .or_else(|| music_info.and_then(|m| non_empty_str(m.get("cover"))));

    if music_url.is_none() && video_url.is_none() {
        return Err("No audio or video stream URL found in TikWM response".to_string());
    }

    Ok(ResolvedTrackMeta {
        id,
        title,
        author,
        music_title,
        music_author,
        duration_sec,
        music_url,
        video_url,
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
    // __UNIVERSAL_DATA_FOR_REHYDRATION__ layout
    if let Some(item) = root
        .pointer("/__DEFAULT_SCOPE__/webapp.video-detail/itemInfo/itemStruct")
    {
        return Some(item);
    }
    // SIGI_STATE layout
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
        .or_else(|| {
            video_obj
                .and_then(|v| v.get("duration"))
                .and_then(|v| v.as_u64())
        })
        .unwrap_or(0);

    let music_url = music_obj.and_then(|m| non_empty_str(m.get("playUrl")));
    let video_url = video_obj
        .and_then(|v| non_empty_str(v.get("playAddr")))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("downloadAddr"))));
    let cover_url = music_obj
        .and_then(|m| non_empty_str(m.get("coverLarge")))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("cover"))))
        .or_else(|| video_obj.and_then(|v| non_empty_str(v.get("originCover"))));

    if music_url.is_none() && video_url.is_none() {
        return Err("No playable media URL found in TikTok HTML".to_string());
    }

    Ok(ResolvedTrackMeta {
        id,
        title,
        author,
        music_title,
        music_author,
        duration_sec,
        music_url,
        video_url,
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
    fn extracts_full_tiktok_url_with_punctuation() {
        let text = "Link: (https://www.tiktok.com/@creator/video/7106594312292453675?is_from_webapp=1).";
        assert_eq!(
            extract_tiktok_url(text).as_deref(),
            Some("https://www.tiktok.com/@creator/video/7106594312292453675?is_from_webapp=1")
        );
    }

    #[test]
    fn ignores_non_tiktok_url() {
        assert_eq!(
            extract_tiktok_url("https://example.com/fake-tiktok.com/video/1"),
            None
        );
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
        assert_eq!(meta.title, "Test audio track");
        assert_eq!(meta.author, "DJ Peak Official");
        assert_eq!(meta.music_title, "Cool Sound");
        assert_eq!(meta.duration_sec, 24);
        assert_eq!(meta.music_url.as_deref(), Some("https://cdn.example/music.mp3"));
        assert_eq!(meta.video_url.as_deref(), Some("https://cdn.example/video.mp4"));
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
}
