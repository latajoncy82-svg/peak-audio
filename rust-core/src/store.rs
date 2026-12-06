use serde::{Deserialize, Serialize};
use std::fs;
use std::path::Path;

fn default_platform() -> String {
    "tiktok".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Track {
    pub id: String,
    pub tiktok_id: String,
    #[serde(default = "default_platform")]
    pub platform: String,
    pub title: String,
    pub author: String,
    pub source_url: String,
    pub audio_path: String,
    #[serde(default)]
    pub video_path: Option<String>,
    pub cover_path: Option<String>,
    #[serde(default)]
    pub cover_frame_ms: Option<u64>,
    pub format: String,
    pub duration_ms: u64,
    pub file_size_bytes: u64,
    pub added_at_ms: u64,
    #[serde(default)]
    pub waveform: Vec<f32>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct Playlist {
    pub id: String,
    pub name: String,
    pub accent_hex: String,
    #[serde(default)]
    pub track_ids: Vec<String>,
    pub created_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct AppSettings {
    #[serde(default = "default_repeat_mode")]
    pub default_repeat_mode: String,
    #[serde(default = "default_download_mode")]
    pub default_download_mode: String,
    #[serde(default = "default_speed")]
    pub playback_speed: f32,
    #[serde(default = "default_true")]
    pub save_edit_video: bool,
    #[serde(default = "default_player_visual_mode")]
    pub player_visual_mode: String,
    #[serde(default = "default_true")]
    pub auto_check_updates: bool,
}

fn default_repeat_mode() -> String {
    "ONE".to_string()
}

fn default_download_mode() -> String {
    "MUSIC".to_string()
}

fn default_speed() -> f32 {
    1.0
}

fn default_true() -> bool {
    true
}

fn default_player_visual_mode() -> String {
    "FULL_EDIT".to_string()
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            default_repeat_mode: default_repeat_mode(),
            default_download_mode: default_download_mode(),
            playback_speed: default_speed(),
            save_edit_video: default_true(),
            player_visual_mode: default_player_visual_mode(),
            auto_check_updates: default_true(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq)]
pub struct LibraryState {
    #[serde(default)]
    pub tracks: Vec<Track>,
    #[serde(default)]
    pub playlists: Vec<Playlist>,
    #[serde(default)]
    pub settings: AppSettings,
}

#[derive(Debug, Deserialize)]
#[serde(tag = "op", rename_all = "snake_case")]
pub enum StoreCommand {
    LoadState,
    UpsertTrack {
        track: Track,
        #[serde(default)]
        playlist_id: Option<String>,
    },
    RenameTrack {
        track_id: String,
        title: String,
    },
    DeleteTrack {
        track_id: String,
    },
    CreatePlaylist {
        id: String,
        name: String,
        accent_hex: String,
        created_at_ms: u64,
    },
    RenamePlaylist {
        playlist_id: String,
        name: String,
    },
    DeletePlaylist {
        playlist_id: String,
    },
    AddTrackToPlaylist {
        playlist_id: String,
        track_id: String,
    },
    RemoveTrackFromPlaylist {
        playlist_id: String,
        track_id: String,
    },
    MoveTrackInPlaylist {
        playlist_id: String,
        from_index: usize,
        to_index: usize,
    },
    SearchTracks {
        query: String,
    },
    UpdateSettings {
        settings: AppSettings,
    },
    UpdateTrackCover {
        track_id: String,
        cover_path: String,
        #[serde(default)]
        cover_frame_ms: Option<u64>,
    },
    ClearTrackVideo {
        track_id: String,
    },
}

fn fold_polish_diacritics(s: &str) -> String {
    s.chars()
        .flat_map(|c| match c {
            'ą' | 'Ą' => vec!['a'],
            'ć' | 'Ć' => vec!['c'],
            'ę' | 'Ę' => vec!['e'],
            'ł' | 'Ł' => vec!['l'],
            'ń' | 'Ń' => vec!['n'],
            'ó' | 'Ó' => vec!['o'],
            'ś' | 'Ś' => vec!['s'],
            'ź' | 'Ź' | 'ż' | 'Ż' => vec!['z'],
            other => other.to_lowercase().collect(),
        })
        .collect()
}

pub fn load_state(db_path: &str) -> LibraryState {
    let path = Path::new(db_path);
    if !path.exists() {
        return LibraryState::default();
    }
    let Ok(raw) = fs::read_to_string(path) else {
        return LibraryState::default();
    };
    serde_json::from_str::<LibraryState>(&raw).unwrap_or_default()
}

pub fn save_state_atomic(db_path: &str, state: &LibraryState) -> Result<(), String> {
    let path = Path::new(db_path);
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Failed creating db dir: {e}"))?;
    }
    let tmp_path = format!("{db_path}.tmp");
    let json = serde_json::to_string(state).map_err(|e| format!("Serialize error: {e}"))?;
    fs::write(&tmp_path, json).map_err(|e| format!("Write tmp error: {e}"))?;
    fs::rename(&tmp_path, path).map_err(|e| format!("Atomic rename error: {e}"))?;
    Ok(())
}

pub fn execute_command(db_path: &str, cmd_json: &str) -> Result<serde_json::Value, String> {
    let cmd: StoreCommand =
        serde_json::from_str(cmd_json).map_err(|e| format!("Invalid store command: {e}"))?;

    let mut state = load_state(db_path);
    let mut dirty = false;

    let result_value = match cmd {
        StoreCommand::LoadState => serde_json::to_value(&state).map_err(|e| e.to_string())?,
        StoreCommand::UpsertTrack { track, playlist_id } => {
            if let Some(existing) = state.tracks.iter_mut().find(|t| t.id == track.id) {
                *existing = track.clone();
            } else {
                state.tracks.insert(0, track.clone());
            }
            if let Some(pid) = playlist_id {
                if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == pid) {
                    if !pl.track_ids.iter().any(|id| id == &track.id) {
                        pl.track_ids.push(track.id.clone());
                    }
                }
            }
            dirty = true;
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::RenameTrack { track_id, title } => {
            let trimmed = title.trim();
            if !trimmed.is_empty() {
                if let Some(t) = state.tracks.iter_mut().find(|t| t.id == track_id) {
                    t.title = trimmed.to_string();
                    dirty = true;
                }
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::DeleteTrack { track_id } => {
            let before = state.tracks.len();
            state.tracks.retain(|t| t.id != track_id);
            for pl in &mut state.playlists {
                pl.track_ids.retain(|id| id != &track_id);
            }
            if state.tracks.len() != before {
                dirty = true;
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::CreatePlaylist {
            id,
            name,
            accent_hex,
            created_at_ms,
        } => {
            let clean_name = name.trim();
            if clean_name.is_empty() {
                return Err("Playlist name cannot be empty".to_string());
            }
            state.playlists.push(Playlist {
                id,
                name: clean_name.to_string(),
                accent_hex,
                track_ids: Vec::new(),
                created_at_ms,
            });
            dirty = true;
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::RenamePlaylist { playlist_id, name } => {
            let clean_name = name.trim();
            if !clean_name.is_empty() {
                if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                    pl.name = clean_name.to_string();
                    dirty = true;
                }
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::DeletePlaylist { playlist_id } => {
            let before = state.playlists.len();
            state.playlists.retain(|p| p.id != playlist_id);
            if state.playlists.len() != before {
                dirty = true;
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::AddTrackToPlaylist {
            playlist_id,
            track_id,
        } => {
            if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                if !pl.track_ids.iter().any(|id| id == &track_id) {
                    pl.track_ids.push(track_id);
                    dirty = true;
                }
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::RemoveTrackFromPlaylist {
            playlist_id,
            track_id,
        } => {
            if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                let before = pl.track_ids.len();
                pl.track_ids.retain(|id| id != &track_id);
                if pl.track_ids.len() != before {
                    dirty = true;
                }
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::MoveTrackInPlaylist {
            playlist_id,
            from_index,
            to_index,
        } => {
            if let Some(pl) = state.playlists.iter_mut().find(|p| p.id == playlist_id) {
                if from_index < pl.track_ids.len() && to_index < pl.track_ids.len() && from_index != to_index {
                    let item = pl.track_ids.remove(from_index);
                    pl.track_ids.insert(to_index, item);
                    dirty = true;
                }
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::SearchTracks { query } => {
            let needle = fold_polish_diacritics(query.trim());
            let matched: Vec<&Track> = if needle.is_empty() {
                state.tracks.iter().collect()
            } else {
                let tokens: Vec<&str> = needle.split_whitespace().collect();
                state
                    .tracks
                    .iter()
                    .filter(|t| {
                        let hay = fold_polish_diacritics(&format!("{} {}", t.title, t.author));
                        tokens.iter().all(|tok| hay.contains(tok))
                    })
                    .collect()
            };
            serde_json::to_value(matched).map_err(|e| e.to_string())?
        }
        StoreCommand::UpdateSettings { settings } => {
            state.settings = settings;
            dirty = true;
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::UpdateTrackCover {
            track_id,
            cover_path,
            cover_frame_ms,
        } => {
            if let Some(t) = state.tracks.iter_mut().find(|t| t.id == track_id) {
                t.cover_path = Some(cover_path);
                t.cover_frame_ms = cover_frame_ms;
                dirty = true;
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
        StoreCommand::ClearTrackVideo { track_id } => {
            if let Some(t) = state.tracks.iter_mut().find(|t| t.id == track_id) {
                t.video_path = None;
                dirty = true;
            }
            serde_json::to_value(&state).map_err(|e| e.to_string())?
        }
    };

    if dirty {
        save_state_atomic(db_path, &state)?;
    }

    Ok(result_value)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_db(name: &str) -> String {
        std::env::temp_dir()
            .join(format!("peak_audio_test_{name}.json"))
            .to_string_lossy()
            .to_string()
    }

    #[test]
    fn store_crud_playlist_and_search_polish_diacritics() {
        let db = temp_db("crud");
        let _ = fs::remove_file(&db);

        let create_pl = r##"{"op":"create_playlist","id":"pl1","name":"Nocna Jazda","accent_hex":"#38BDF8","created_at_ms":1000}"##;
        execute_command(&db, create_pl).unwrap();

        let upsert = r#"{
            "op":"upsert_track",
            "playlist_id":"pl1",
            "track":{
                "id":"tr1",
                "tiktok_id":"123",
                "title":"Żółty Świt (Slowed)",
                "author":"Łukasz Beat",
                "source_url":"https://www.tiktok.com/@x/video/123",
                "audio_path":"/data/tr1.mp3",
                "cover_path":null,
                "format":"mp3",
                "duration_ms":21000,
                "file_size_bytes":336000,
                "added_at_ms":2000,
                "waveform":[0.5,0.8]
            }
        }"#;
        execute_command(&db, upsert).unwrap();

        let search_res = execute_command(&db, r#"{"op":"search_tracks","query":"zolty lukasz"}"#).unwrap();
        let arr = search_res.as_array().unwrap();
        assert_eq!(arr.len(), 1);
        assert_eq!(arr[0]["id"], "tr1");

        let loaded = load_state(&db);
        assert_eq!(loaded.tracks.len(), 1);
        assert_eq!(loaded.tracks[0].platform, "tiktok");
        assert!(loaded.settings.save_edit_video);
        assert_eq!(loaded.settings.player_visual_mode, "FULL_EDIT");
        assert_eq!(loaded.playlists.len(), 1);
        assert_eq!(loaded.playlists[0].track_ids, vec!["tr1".to_string()]);

        execute_command(
            &db,
            r#"{"op":"update_track_cover","track_id":"tr1","cover_path":"/data/c1.jpg","cover_frame_ms":4200}"#,
        )
        .unwrap();
        let after_cover = load_state(&db);
        assert_eq!(after_cover.tracks[0].cover_path.as_deref(), Some("/data/c1.jpg"));
        assert_eq!(after_cover.tracks[0].cover_frame_ms, Some(4200));

        execute_command(&db, r#"{"op":"delete_track","track_id":"tr1"}"#).unwrap();
        let after_delete = load_state(&db);
        assert!(after_delete.tracks.is_empty());
        assert!(after_delete.playlists[0].track_ids.is_empty());

        let _ = fs::remove_file(&db);
    }
}
