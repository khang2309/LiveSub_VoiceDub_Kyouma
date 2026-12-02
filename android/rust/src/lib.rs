use jni::objects::{JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jobjectArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use ocr_engine_rs::OcrEngine;
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use vieneu_tts_rs::{VieneuEngine, VieneuEngineConfig};

static OCR_ENGINE: OnceLock<Mutex<Option<OcrEngine>>> = OnceLock::new();
static TTS_ENGINE: OnceLock<Mutex<Option<VieneuEngine>>> = OnceLock::new();

fn engine_slot() -> &'static Mutex<Option<OcrEngine>> {
    OCR_ENGINE.get_or_init(|| Mutex::new(None))
}

fn tts_slot() -> &'static Mutex<Option<VieneuEngine>> {
    TTS_ENGINE.get_or_init(|| Mutex::new(None))
}

fn jni_error(env: &mut JNIEnv, message: impl ToString) -> jstring {
    env.new_string(message.to_string())
        .map(|value| value.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_kyouma_livesubandroid_RustTextEngine_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    lexicon_json: JString,
) -> jboolean {
    let json: String = match env.get_string(&lexicon_json) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };
    let engine = OcrEngine::with_lexicon_json(&json);
    match engine_slot().lock() {
        Ok(mut slot) => {
            *slot = Some(engine);
            JNI_TRUE
        }
        Err(_) => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kyouma_livesubandroid_RustTextEngine_nativeRestoreText(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let text: String = match env.get_string(&input) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let restored = match engine_slot().lock() {
        Ok(slot) => slot
            .as_ref()
            .map(|engine| engine.restore_vietnamese(&text))
            .unwrap_or(text),
        Err(_) => text,
    };
    match env.new_string(restored) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Loads VieNeu and MOSS once from the validated app-private model directory.
/// Returns an empty string on success or a diagnostic message on failure.
#[no_mangle]
pub extern "system" fn Java_com_kyouma_livesubandroid_RustTextEngine_nativeTtsInit(
    mut env: JNIEnv,
    _class: JClass,
    models_root: JString,
    runtime_library_path: JString,
) -> jstring {
    let root: String = match env.get_string(&models_root) {
        Ok(value) => value.into(),
        Err(error) => return jni_error(&mut env, error),
    };
    let runtime_path: String = match env.get_string(&runtime_library_path) {
        Ok(value) => value.into(),
        Err(error) => return jni_error(&mut env, error),
    };
    let root = PathBuf::from(root);
    let config = VieneuEngineConfig {
        onnx_dir: root.join("vieneu"),
        codec_onnx_path: root.join("moss_codec/moss_audio_tokenizer_decode_full.onnx"),
        tokenizer_path: root.join("vieneu/tokenizer.json"),
        heads_dir: root.join("vieneu_heads"),
        dict_path: root.join("vieneu/sea_g2p.bin"),
        runtime_library_path: Some(PathBuf::from(runtime_path)),
    };

    match VieneuEngine::new(config) {
        Ok(engine) => match tts_slot().lock() {
            Ok(mut slot) => {
                *slot = Some(engine);
                jni_error(&mut env, "")
            }
            Err(_) => jni_error(&mut env, "Không khóa được VieNeu engine"),
        },
        Err(error) => jni_error(&mut env, error),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kyouma_livesubandroid_RustTextEngine_nativeTtsListVoices(
    mut env: JNIEnv,
    _class: JClass,
) -> jobjectArray {
    let voices = match tts_slot().lock() {
        Ok(slot) => match slot.as_ref() {
            Some(engine) => engine.list_voices(),
            None => return std::ptr::null_mut(),
        },
        Err(_) => return std::ptr::null_mut(),
    };
    let string_class = match env.find_class("java/lang/String") {
        Ok(class) => class,
        Err(_) => return std::ptr::null_mut(),
    };
    let array = match env.new_object_array(voices.len() as i32, string_class, JObject::null()) {
        Ok(array) => array,
        Err(_) => return std::ptr::null_mut(),
    };
    for (index, voice) in voices.iter().enumerate() {
        let value = match env.new_string(voice) {
            Ok(value) => value,
            Err(_) => return std::ptr::null_mut(),
        };
        if env
            .set_object_array_element(&array, index as i32, value)
            .is_err()
        {
            return std::ptr::null_mut();
        }
    }
    array.into_raw()
}

/// Runs the original autoregressive engine and sends each MOSS-decoded PCM chunk
/// to Kotlin. The same KV cache and codec state are retained for the whole utterance.
#[no_mangle]
pub extern "system" fn Java_com_kyouma_livesubandroid_RustTextEngine_nativeTtsSpeak(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
    voice: JString,
    callback: JObject,
) -> jstring {
    let text: String = match env.get_string(&text) {
        Ok(value) => value.into(),
        Err(error) => return jni_error(&mut env, error),
    };
    let voice: String = match env.get_string(&voice) {
        Ok(value) => value.into(),
        Err(error) => return jni_error(&mut env, error),
    };
    let mut slot = match tts_slot().lock() {
        Ok(slot) => slot,
        Err(_) => return jni_error(&mut env, "VieNeu engine đang bận hoặc bị lỗi khóa"),
    };
    let Some(engine) = slot.as_mut() else {
        return jni_error(&mut env, "VieNeu chưa được khởi tạo");
    };

    let result = engine.infer_stream(&text, &voice, |pcm| {
        let array = env
            .new_short_array(pcm.len() as i32)
            .map_err(|error| vieneu_tts_rs::VieneuError::Ort(error.to_string()))?;
        env.set_short_array_region(&array, 0, pcm)
            .map_err(|error| vieneu_tts_rs::VieneuError::Ort(error.to_string()))?;
        let array_object = JObject::from(array);
        let callback_result = env
            .call_method(
                &callback,
                "onPcmChunk",
                "([S)V",
                &[JValue::Object(&array_object)],
            )
            .map_err(|error| vieneu_tts_rs::VieneuError::Ort(error.to_string()));
        let _ = env.delete_local_ref(array_object);
        callback_result?;
        Ok(())
    });

    match result {
        Ok(()) => jni_error(&mut env, ""),
        Err(error) => jni_error(&mut env, error),
    }
}
