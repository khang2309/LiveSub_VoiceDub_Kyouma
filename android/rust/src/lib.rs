use jni::objects::{JClass, JString};
use jni::sys::{jboolean, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use ocr_engine_rs::OcrEngine;
use std::sync::{Mutex, OnceLock};

static OCR_ENGINE: OnceLock<Mutex<Option<OcrEngine>>> = OnceLock::new();

fn engine_slot() -> &'static Mutex<Option<OcrEngine>> {
    OCR_ENGINE.get_or_init(|| Mutex::new(None))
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
) -> jni::sys::jstring {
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
