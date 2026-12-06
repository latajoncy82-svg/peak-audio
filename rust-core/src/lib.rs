pub mod audio;
pub mod store;
pub mod tiktok;

use jni::objects::{JClass, JString};
use jni::sys::{jint, jstring};
use jni::JNIEnv;
use serde::Serialize;

#[derive(Serialize)]
struct Envelope<T: Serialize> {
    ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    data: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<String>,
}

fn ok_json<T: Serialize>(data: T) -> String {
    serde_json::to_string(&Envelope {
        ok: true,
        data: Some(data),
        error: None,
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"Serialization failed"}"#.to_string())
}

fn err_json(msg: impl Into<String>) -> String {
    serde_json::to_string(&Envelope::<serde_json::Value> {
        ok: false,
        data: None,
        error: Some(msg.into()),
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"Unknown error"}"#.to_string())
}

fn get_string(env: &mut JNIEnv, input: &JString) -> Result<String, String> {
    env.get_string(input)
        .map(|s| s.into())
        .map_err(|e| format!("JNI string error: {e}"))
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_nativeCoreVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let info = format!(
        "peak_audio_core v{} ({})",
        env!("CARGO_PKG_VERSION"),
        std::env::consts::ARCH
    );
    to_jstring(&mut env, &info)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_extractTikTokUrl(
    mut env: JNIEnv,
    _class: JClass,
    raw_input: JString,
) -> jstring {
    let res = match get_string(&mut env, &raw_input) {
        Ok(text) => tiktok::extract_tiktok_url(&text).unwrap_or_default(),
        Err(_) => String::new(),
    };
    to_jstring(&mut env, &res)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_extractMediaSource(
    mut env: JNIEnv,
    _class: JClass,
    raw_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &raw_input) {
        Ok(text) => match tiktok::extract_media_source(&text) {
            Some(src) => ok_json(src),
            None => err_json("Nie rozpoznano obsługiwanego linku (TikTok, Instagram Reels, YouTube Shorts)"),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_parseYouTubePlayerJson(
    mut env: JNIEnv,
    _class: JClass,
    json_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &json_input) {
        Ok(json) => match tiktok::parse_youtube_player_json(&json) {
            Ok(meta) => ok_json(meta),
            Err(err) => err_json(err),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_parseInstagramJson(
    mut env: JNIEnv,
    _class: JClass,
    json_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &json_input) {
        Ok(json) => match tiktok::parse_instagram_json(&json) {
            Ok(meta) => ok_json(meta),
            Err(err) => err_json(err),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_parseInstagramHtml(
    mut env: JNIEnv,
    _class: JClass,
    html_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &html_input) {
        Ok(html) => match tiktok::parse_instagram_html(&html) {
            Ok(meta) => ok_json(meta),
            Err(err) => err_json(err),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_parseTikWmJson(
    mut env: JNIEnv,
    _class: JClass,
    json_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &json_input) {
        Ok(json) => match tiktok::parse_tikwm_json(&json) {
            Ok(meta) => ok_json(meta),
            Err(err) => err_json(err),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_parseTikTokHtml(
    mut env: JNIEnv,
    _class: JClass,
    html_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &html_input) {
        Ok(html) => match tiktok::parse_tiktok_html(&html) {
            Ok(meta) => ok_json(meta),
            Err(err) => err_json(err),
        },
        Err(err) => err_json(err),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_sniffAudioFile(
    mut env: JNIEnv,
    _class: JClass,
    path_input: JString,
) -> jstring {
    let out = match get_string(&mut env, &path_input) {
        Ok(path) => audio::sniff_audio_file(&path).to_string(),
        Err(_) => "invalid".to_string(),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_computeWaveform(
    mut env: JNIEnv,
    _class: JClass,
    path_input: JString,
    bars: jint,
) -> jstring {
    let out = match get_string(&mut env, &path_input) {
        Ok(path) => {
            let peaks = audio::compute_waveform_peaks(&path, bars.max(8) as usize);
            serde_json::to_string(&peaks).unwrap_or_else(|_| "[]".to_string())
        }
        Err(_) => "[]".to_string(),
    };
    to_jstring(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_peakaudio_mobile_nativecore_RustCoreBridge_storeCommand(
    mut env: JNIEnv,
    _class: JClass,
    db_path_input: JString,
    command_json_input: JString,
) -> jstring {
    let out = match (
        get_string(&mut env, &db_path_input),
        get_string(&mut env, &command_json_input),
    ) {
        (Ok(db_path), Ok(cmd_json)) => match store::execute_command(&db_path, &cmd_json) {
            Ok(val) => ok_json(val),
            Err(err) => err_json(err),
        },
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &out)
}
