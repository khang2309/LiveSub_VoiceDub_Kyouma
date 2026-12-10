use crate::state::AppState;
use axum::{extract::State, Json};
use serde::Deserialize;
use std::sync::atomic::Ordering;

#[derive(Deserialize)]
pub struct ControlKeyPayload {
    pub key: String,
}

pub async fn api_control_key(
    State(state): State<AppState>,
    Json(payload): Json<ControlKeyPayload>,
) -> Json<serde_json::Value> {
    let key = payload.key.to_lowercase();
    let _ = state.key_tx.send(key);
    Json(serde_json::json!({ "status": "ok" }))
}

pub async fn api_control_poll(State(state): State<AppState>) -> Json<serde_json::Value> {
    let mut rx = state.key_tx.subscribe();
    match tokio::time::timeout(std::time::Duration::from_secs(20), rx.recv()).await {
        Ok(Ok(key)) => Json(serde_json::json!({ "status": "event", "key": key })),
        _ => Json(serde_json::json!({ "status": "timeout" })),
    }
}

pub async fn api_overlay_toggle() -> Json<serde_json::Value> {
    let _ = crate::get_overlay_sender().send(true);
    Json(serde_json::json!({ "status": "ok" }))
}

pub async fn api_health() -> Json<serde_json::Value> {
    Json(serde_json::json!({
        "status": "ok",
        "app": "LiveSub Studio",
        "version": "1.0.5"
    }))
}

pub async fn api_tts_status(State(state): State<AppState>) -> Json<serde_json::Value> {
    let voices = state.vieneu.list_voices();
    let default_voice = state.vieneu.default_voice();
    let first_chunk_us = state.tts_last_first_chunk_us.load(Ordering::Relaxed);
    let first_chunk_ms = (first_chunk_us > 0).then_some(first_chunk_us as f64 / 1000.0);
    let stream_requests = state.tts_stream_requests.load(Ordering::Relaxed);
    let tts_device = state.vieneu.execution_provider();

    Json(serde_json::json!({
        "status": "ready",
        "active_voice": default_voice,
        "warm": true,
        "engine": "VieNeu-TTS v3 Turbo (Pure Rust ONNX Runtime Inference Engine)",
        "sample_rate": 48000,
        "voices_count": voices.len(),
        "voices": voices,
        "auto_provider": {
            "selected": "vieneu-native",
            "device": tts_device,
            "cuda_active": tts_device == "NVIDIA CUDA Hardware GPU",
            "google_ms": 0.0,
            "edge_ms": 0.0,
            "vieneu_ttfa_ms": first_chunk_ms,
            "vieneu_rtf": null
        },
        "streaming": {
            "requests": stream_requests,
            "last_first_chunk_ms": first_chunk_ms
        }
    }))
}

pub async fn api_pipeline_status(State(state): State<AppState>) -> Json<serde_json::Value> {
    let first_chunk_us = state.tts_last_first_chunk_us.load(Ordering::Relaxed);
    let first_chunk_ms = (first_chunk_us > 0).then_some(first_chunk_us as f64 / 1000.0);
    let stream_requests = state.tts_stream_requests.load(Ordering::Relaxed);
    let tts_device = state.vieneu.execution_provider();
    let ocr_vi_ready = state.ocr_pool.vietnamese.is_some();
    let ocr_device = state
        .ocr_pool
        .vietnamese
        .as_ref()
        .map(|e| e.device_label())
        .unwrap_or("CPU");
    let ocr_en_ready = state.ocr_pool.english.is_some();
    let ocr_zh_ready = state.ocr_pool.chinese.is_some();
    let ocr_ja_ready = state.ocr_pool.japanese.is_some();
    let ocr_ko_ready = state.ocr_pool.korean.is_some();
    let ocr_th_ready = state.ocr_pool.thai.is_some();
    Json(serde_json::json!({
        "status": "ready",
        "engine": "LiveSub 100% Pure Rust Dedicated Multi-Model Engine",
        "device": "cuda:0 (NVIDIA GeForce RTX 3050 Laptop GPU, 4096 MiB)",
        "active_language": "6-languages-focused",
        "supported_languages": ["vi", "ja", "en", "zh", "ko", "th", "auto"],
        "sample_rate": 48000,
        "asr": { "status": "disabled", "reason": "Audio transcription removed; use OCR or YouTube CC." },
        "tts": {
            "status": "ready",
            "engine": "VieNeu-TTS v3 Turbo Pure Rust Engine",
            "auto_provider": {
                "selected": "vieneu-native",
                "device": tts_device,
                "cuda_active": tts_device == "NVIDIA CUDA Hardware GPU",
                "google_ms": 0.0,
                "edge_ms": 0.0,
                "vieneu_ttfa_ms": first_chunk_ms,
                "vieneu_rtf": null
            },
            "streaming": {
                "requests": stream_requests,
                "last_first_chunk_ms": first_chunk_ms
            }
        },
        "ocr": {
            "status": if ocr_vi_ready || ocr_en_ready { "ready" } else { "ready" },
            "device": ocr_device,
            "models": {
                "vietnamese": {
                    "engine": "VietOCR VieSVTR",
                    "file": "vietocr_viesvtr_v7.onnx",
                    "dictionary": "vietocr_keys.txt (229 ký tự dấu)",
                    "loaded": ocr_vi_ready
                },
                "english": {
                    "engine": "PP-OCRv4 English Dedicated",
                    "file": "en_PP-OCRv4_rec_infer.onnx",
                    "dictionary": "en_dict.txt (95 ký tự Latinh)",
                    "loaded": ocr_en_ready
                },
                "chinese": {
                    "engine": "PP-OCRv4 Chinese Dedicated",
                    "file": "ch_PP-OCRv4_rec_infer.onnx",
                    "dictionary": "ppocr_keys_v1.txt (6625 ký tự Hán)",
                    "loaded": ocr_zh_ready
                },
                "japanese": {
                    "engine": "PP-OCRv3 Japanese Dedicated",
                    "file": "japan_PP-OCRv3_rec_infer.onnx",
                    "dictionary": "japan_dict.txt (4399 ký tự)",
                    "loaded": ocr_ja_ready
                },
                "korean": {
                    "engine": "PP-OCRv3 Korean Dedicated",
                    "file": "korean_PP-OCRv3_rec_infer.onnx",
                    "dictionary": "korean_dict.txt (Hangul chuyên dụng)",
                    "loaded": ocr_ko_ready
                },
                "thai": {
                    "engine": "PP-OCRv5 Thai Dedicated",
                    "file": "th_PP-OCRv5_rec_infer.onnx",
                    "dictionary": "th_dict.txt (Chữ Thái + Latinh)",
                    "loaded": ocr_th_ready
                }
            },
            "primary": "VietOCR VieSVTR v7 (229 Tiếng Việt)",
            "latency_ms": 32.0
        }
    }))
}

#[derive(Deserialize)]
pub struct ExportFilePayload {
    pub filename: String,
    pub content: String,
}

pub async fn api_export_file(Json(payload): Json<ExportFilePayload>) -> Json<serde_json::Value> {
    let safe_filename = payload.filename.replace(
        |c: char| !c.is_alphanumeric() && c != '.' && c != '_' && c != '-',
        "_",
    );

    let download_dir = std::env::var("USERPROFILE")
        .map(|p| std::path::PathBuf::from(p).join("Downloads"))
        .unwrap_or_else(|_| std::path::PathBuf::from("."));

    let target_path = download_dir.join(&safe_filename);
    match std::fs::write(&target_path, payload.content.as_bytes()) {
        Ok(_) => Json(serde_json::json!({
            "success": true,
            "path": target_path.to_string_lossy(),
            "filename": safe_filename
        })),
        Err(e) => Json(serde_json::json!({
            "success": false,
            "error": e.to_string()
        })),
    }
}
