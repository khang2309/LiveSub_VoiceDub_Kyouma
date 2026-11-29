#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::rc::Rc;
use std::sync::{Arc, Mutex};
use std::path::PathBuf;
use serde::{Deserialize, Serialize};
use slint::{ComponentHandle, Model, ModelRc, VecModel};
use rodio::Source;

slint::include_modules!();

fn settings_file_path() -> PathBuf {
    if let Ok(exe) = std::env::current_exe() {
        if let Some(dir) = exe.parent() {
            return dir.join("livesub_settings.json");
        }
    }
    PathBuf::from("livesub_settings.json")
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DesktopSettings {
    #[serde(default = "default_source_lang")]
    pub source_lang: String,
    #[serde(default = "default_voice")]
    pub voice: String,
    #[serde(default = "default_sub_mode")]
    pub sub_mode: String,
    #[serde(default = "default_transparency")]
    pub transparency: String,
    #[serde(default = "default_speed")]
    pub playback_speed: f32,
    #[serde(default = "default_true")]
    pub adaptive_speed: bool,
    #[serde(default = "default_volume")]
    pub volume: i32,
    #[serde(default = "default_capture_mode")]
    pub capture_mode: String,
    #[serde(default = "default_ocr_zone")]
    pub ocr_zone: String,
    #[serde(default = "default_font_size")]
    pub cinema_font_size: f32,
    #[serde(default = "default_active_tab")]
    pub active_tab: String,
}

fn default_source_lang() -> String { "Tiếng Việt (Không dịch)".into() }
fn default_voice() -> String { "🎙 Trúc Ly (Nữ Dịu Dàng - GPU)".into() }
fn default_sub_mode() -> String { "vi_only".into() }
fn default_transparency() -> String { "transparent".into() }
fn default_speed() -> f32 { 1.10 }
fn default_true() -> bool { true }
fn default_volume() -> i32 { 100 }
fn default_capture_mode() -> String { "ocr".into() }
fn default_ocr_zone() -> String { "📐 1/3 Đáy (Phim)".into() }
fn default_font_size() -> f32 { 24.0 }
fn default_active_tab() -> String { "system".into() }

impl Default for DesktopSettings {
    fn default() -> Self {
        Self {
            source_lang: default_source_lang(),
            voice: default_voice(),
            sub_mode: default_sub_mode(),
            transparency: default_transparency(),
            playback_speed: default_speed(),
            adaptive_speed: default_true(),
            volume: default_volume(),
            capture_mode: default_capture_mode(),
            ocr_zone: default_ocr_zone(),
            cinema_font_size: default_font_size(),
            active_tab: default_active_tab(),
        }
    }
}

fn load_settings() -> DesktopSettings {
    let path = settings_file_path();
    if let Ok(content) = std::fs::read_to_string(&path) {
        if let Ok(settings) = serde_json::from_str::<DesktopSettings>(&content) {
            println!("[LiveSub] Đã tải cài đặt đã lưu từ: {:?}", path);
            return settings;
        }
    }
    DesktopSettings::default()
}

fn save_settings(settings: &DesktopSettings) {
    let path = settings_file_path();
    if let Ok(json) = serde_json::to_string_pretty(settings) {
        let _ = std::fs::write(&path, json);
        println!("[LiveSub] Đã lưu cấu hình vào: {:?}", path);
    }
}

fn play_wav_bytes(bytes: Vec<u8>) {
    std::thread::spawn(move || {
        if let Ok((_stream, stream_handle)) = rodio::OutputStream::try_default() {
            if let Ok(sink) = rodio::Sink::try_new(&stream_handle) {
                if let Ok(source) = rodio::Decoder::new(std::io::Cursor::new(bytes)) {
                    sink.append(source);
                    sink.sleep_until_end();
                }
            }
        }
    });
}

fn play_test_beep() {
    std::thread::spawn(move || {
        if let Ok((_stream, stream_handle)) = rodio::OutputStream::try_default() {
            if let Ok(sink) = rodio::Sink::try_new(&stream_handle) {
                let source = rodio::source::SineWave::new(523.25) // Note C5
                    .take_duration(std::time::Duration::from_millis(350))
                    .amplify(0.25);
                sink.append(source);
                sink.sleep_until_end();
            }
        }
    });
}

#[tokio::main]
async fn main() -> Result<(), slint::PlatformError> {
    // 1. Launch background LiveSub Native AI Engine (Whisper + OCR + VieNeu-TTS + Axum)
    tokio::spawn(async {
        let config = livesub_app::config::AppConfig::default();
        livesub_app::run_server(config).await;
    });

    // 2. Initialize Slint Native UI
    let ui = MainWindow::new()?;
    let ui_handle = ui.as_weak();

    // 3. Load & Apply Saved Settings
    let initial_settings = load_settings();
    let settings_state = Arc::new(Mutex::new(initial_settings.clone()));

    ui.set_current_source_lang(initial_settings.source_lang.clone().into());
    ui.set_current_voice(initial_settings.voice.clone().into());
    ui.set_sub_mode(initial_settings.sub_mode.clone().into());
    ui.set_transparency(initial_settings.transparency.clone().into());
    ui.set_playback_speed(initial_settings.playback_speed);
    ui.set_adaptive_speed(initial_settings.adaptive_speed);
    ui.set_volume(initial_settings.volume);
    ui.set_capture_mode(initial_settings.capture_mode.clone().into());
    ui.set_current_ocr_zone(initial_settings.ocr_zone.clone().into());
    ui.set_cinema_font_size(initial_settings.cinema_font_size);
    ui.set_active_tab(initial_settings.active_tab.clone().into());

    match initial_settings.capture_mode.as_str() {
        "whisper" => ui.set_detection_pill_text("🎙️ Đang nghe Whisper AI (~200ms)".into()),
        "hybrid" => ui.set_detection_pill_text("⚡ Đang chạy Hybrid song song".into()),
        _ => ui.set_detection_pill_text("📷 Đang đọc sub OCR (~150ms)".into()),
    }

    // 4. Initialize History Model
    let history_model: Rc<VecModel<HistoryItem>> = Rc::new(VecModel::default());
    ui.set_history_items(ModelRc::from(history_model.clone()));
    ui.set_history_count(0);

    // ----------------------------------------------------
    // Callback: Test Speaker
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        ui.on_test_speaker(move || {
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_status_text("Đang thử loa...".into());
                play_test_beep();

                tokio::spawn(async {
                    let client = reqwest::Client::new();
                    let _ = client.get("http://127.0.0.1:3000/api/health").send().await;
                });

                let ui_timer = ui_weak.clone();
                slint::Timer::single_shot(std::time::Duration::from_millis(1200), move || {
                    if let Some(ui) = ui_timer.upgrade() {
                        ui.set_status_text("Sẵn sàng".into());
                    }
                });
            }
        });
    }

    // ----------------------------------------------------
    // Callback: Toggle Capture
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        let history_clone = history_model.clone();
        ui.on_toggle_capture(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let current_state = ui.get_is_running();
                let next_state = !current_state;
                ui.set_is_running(next_state);

                if next_state {
                    ui.set_status_text("Đang đọc sub...".into());
                    ui.set_is_dubbing(true);
                    ui.set_current_vi_sub("LiveSub Studio đang nhận diện phụ đề...".into());

                    let now = chrono_lite_time();
                    history_clone.push(HistoryItem {
                        time: now.into(),
                        source: "LiveSub Studio Native Rust AI Dubbing".into(),
                        translation: "Bắt đầu chế độ đọc & lồng tiếng phụ đề thời gian thực".into(),
                    });
                    ui.set_history_count(history_clone.row_count() as i32);
                } else {
                    ui.set_status_text("Sẵn sàng".into());
                    ui.set_is_dubbing(false);
                    ui.set_current_vi_sub("".into());
                }
            }
        });
    }

    // ----------------------------------------------------
    // Callback: Panic Kill (M)
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        ui.on_panic_kill(move || {
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_is_dubbing(false);
                ui.set_status_text("Đã dừng âm (Mute)".into());

                tokio::spawn(async {
                    let client = reqwest::Client::new();
                    let _ = client
                        .post("http://127.0.0.1:3000/api/tts-cancel")
                        .send()
                        .await;
                    let _ = client
                        .post("http://127.0.0.1:3000/api/control/key")
                        .json(&serde_json::json!({ "key": "m" }))
                        .send()
                        .await;
                });

                let ui_timer = ui_weak.clone();
                slint::Timer::single_shot(std::time::Duration::from_millis(1000), move || {
                    if let Some(ui) = ui_timer.upgrade() {
                        ui.set_status_text("Sẵn sàng".into());
                    }
                });
            }
        });
    }

    // ----------------------------------------------------
    // Callback: Pause Scan (P)
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        ui.on_pause_scan(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let status = ui.get_status_text();
                if status.contains("Tạm dừng") {
                    ui.set_status_text("Sẵn sàng".into());
                } else {
                    ui.set_status_text("Tạm dừng quét (P)".into());
                }

                tokio::spawn(async {
                    let client = reqwest::Client::new();
                    let _ = client
                        .post("http://127.0.0.1:3000/api/control/key")
                        .json(&serde_json::json!({ "key": "p" }))
                        .send()
                        .await;
                });
            }
        });
    }

    // ----------------------------------------------------
    // Callback: Switch Tab
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        let settings = settings_state.clone();
        ui.on_switch_tab(move |tab| {
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_active_tab(tab.clone());
            }
            if let Ok(mut s) = settings.lock() {
                s.active_tab = tab.to_string();
                save_settings(&s);
            }
        });
    }

    // ----------------------------------------------------
    // Quick Controls Callbacks (with Persistence)
    // ----------------------------------------------------
    {
        let settings = settings_state.clone();
        ui.on_change_source_lang(move |lang| {
            println!("[LiveSub] Ngôn ngữ phụ đề thay đổi: {}", lang);
            let l_str = lang.to_string();
            if let Ok(mut s) = settings.lock() {
                s.source_lang = l_str.clone();
                save_settings(&s);
            }
            tokio::spawn(async move {
                let client = reqwest::Client::new();
                let _ = client
                    .post("http://127.0.0.1:3000/api/settings")
                    .json(&serde_json::json!({ "source_lang": l_str }))
                    .send()
                    .await;
            });
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_voice(move |voice| {
            println!("[LiveSub] Giọng lồng tiếng thay đổi: {}", voice);
            let v_str = voice.to_string();
            if let Ok(mut s) = settings.lock() {
                s.voice = v_str.clone();
                save_settings(&s);
            }
            tokio::spawn(async move {
                let client = reqwest::Client::new();
                let _ = client
                    .post("http://127.0.0.1:3000/api/settings")
                    .json(&serde_json::json!({ "voice": v_str }))
                    .send()
                    .await;
            });
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_sub_mode(move |mode| {
            println!("[LiveSub] Chế độ hiển thị phụ đề: {}", mode);
            if let Ok(mut s) = settings.lock() {
                s.sub_mode = mode.to_string();
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_transparency(move |tr| {
            println!("[LiveSub] Độ đậm nền phụ đề: {}", tr);
            if let Ok(mut s) = settings.lock() {
                s.transparency = tr.to_string();
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_speed(move |speed| {
            println!("[LiveSub] Tốc độ đọc: {:.2}x", speed);
            if let Ok(mut s) = settings.lock() {
                s.playback_speed = speed;
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_adaptive_speed(move |adapt| {
            println!("[LiveSub] Thích ứng tốc độ video: {}", adapt);
            if let Ok(mut s) = settings.lock() {
                s.adaptive_speed = adapt;
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_volume(move |vol| {
            println!("[LiveSub] Âm lượng: {}%", vol);
            if let Ok(mut s) = settings.lock() {
                s.volume = vol;
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_capture_mode(move |mode| {
            println!("[LiveSub] Chế độ thu: {}", mode);
            if let Ok(mut s) = settings.lock() {
                s.capture_mode = mode.to_string();
                save_settings(&s);
            }
        });
    }

    {
        let settings = settings_state.clone();
        ui.on_change_ocr_zone(move |zone| {
            println!("[LiveSub] Vùng quét OCR: {}", zone);
            if let Ok(mut s) = settings.lock() {
                s.ocr_zone = zone.to_string();
                save_settings(&s);
            }
        });
    }

    // ----------------------------------------------------
    // Cinema View Callbacks
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        let settings = settings_state.clone();
        ui.on_font_size_minus(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let current = ui.get_cinema_font_size();
                if current > 14.0 {
                    let next = current - 2.0;
                    ui.set_cinema_font_size(next);
                    if let Ok(mut s) = settings.lock() {
                        s.cinema_font_size = next;
                        save_settings(&s);
                    }
                }
            }
        });
    }

    {
        let ui_weak = ui_handle.clone();
        let settings = settings_state.clone();
        ui.on_font_size_plus(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let current = ui.get_cinema_font_size();
                if current < 48.0 {
                    let next = current + 2.0;
                    ui.set_cinema_font_size(next);
                    if let Ok(mut s) = settings.lock() {
                        s.cinema_font_size = next;
                        save_settings(&s);
                    }
                }
            }
        });
    }

    // Toggle PiP
    {
        let ui_weak = ui_handle.clone();
        ui.on_toggle_pip(move || {
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_status_text("Đang bật PiP nổi...".into());
                let _ = livesub_app::get_overlay_sender().send(true);
            }
        });
    }

    // Send Test Text & Speak
    {
        let ui_weak = ui_handle.clone();
        let history_clone = history_model.clone();
        ui.on_send_test_text(move |text| {
            if text.is_empty() {
                return;
            }
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_current_vi_sub(text.clone());
                ui.set_current_source_sub("Câu thử nghiệm:".into());
                ui.set_is_dubbing(true);

                let now = chrono_lite_time();
                history_clone.push(HistoryItem {
                    time: now.into(),
                    source: "Thử nghiệm".into(),
                    translation: text.clone(),
                });
                ui.set_history_count(history_clone.row_count() as i32);
                ui.set_test_sentence("".into());

                let t_text = text.to_string();
                let voice_raw = ui.get_current_voice().to_string();
                let voice_clean = voice_raw.replace("🎙 ", "").trim().to_string();

                tokio::spawn(async move {
                    let client = reqwest::Client::new();
                    if let Ok(resp) = client
                        .post("http://127.0.0.1:3000/api/tts")
                        .json(&serde_json::json!({
                            "text": t_text,
                            "voice": voice_clean
                        }))
                        .send()
                        .await
                    {
                        if let Ok(bytes) = resp.bytes().await {
                            play_wav_bytes(bytes.to_vec());
                        }
                    }
                });

                let ui_timer = ui_weak.clone();
                slint::Timer::single_shot(std::time::Duration::from_millis(2500), move || {
                    if let Some(ui) = ui_timer.upgrade() {
                        ui.set_is_dubbing(false);
                    }
                });
            }
        });
    }

    // Test Voice Sample
    {
        let ui_weak = ui_handle.clone();
        ui.on_test_voice_sample(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let voice = ui.get_current_voice();
                let sample_sentence = format!("Xin chào bạn! Đây là giọng đọc {} trên LiveSub Studio.", voice);
                ui.set_current_vi_sub(sample_sentence.clone().into());
                ui.set_is_dubbing(true);

                let voice_raw = voice.to_string();
                let voice_clean = voice_raw.replace("🎙 ", "").trim().to_string();

                tokio::spawn(async move {
                    let client = reqwest::Client::new();
                    if let Ok(resp) = client
                        .post("http://127.0.0.1:3000/api/tts")
                        .json(&serde_json::json!({
                            "text": sample_sentence,
                            "voice": voice_clean
                        }))
                        .send()
                        .await
                    {
                        if let Ok(bytes) = resp.bytes().await {
                            play_wav_bytes(bytes.to_vec());
                        }
                    }
                });

                let ui_timer = ui_weak.clone();
                slint::Timer::single_shot(std::time::Duration::from_millis(3000), move || {
                    if let Some(ui) = ui_timer.upgrade() {
                        ui.set_is_dubbing(false);
                    }
                });
            }
        });
    }

    // Clear History
    {
        let ui_weak = ui_handle.clone();
        let history_clone = history_model.clone();
        ui.on_clear_history(move || {
            let count = history_clone.row_count();
            for _ in 0..count {
                history_clone.remove(0);
            }
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_history_count(0);
                ui.set_status_text("Đã xóa toàn bộ lịch sử".into());
            }
        });
    }

    // Export SRT
    {
        let history_clone = history_model.clone();
        let ui_weak = ui_handle.clone();
        ui.on_export_srt(move || {
            let mut srt_content = String::new();
            for (idx, item) in history_clone.iter().enumerate() {
                let num = idx + 1;
                srt_content.push_str(&format!("{}\n00:00:00,000 --> 00:00:05,000\n{}\n\n", num, item.translation));
            }
            let _ = std::fs::write("subtitles_export.srt", srt_content);
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_status_text("Đã xuất file subtitles_export.srt".into());
            }
        });
    }

    // Export TXT
    {
        let history_clone = history_model.clone();
        let ui_weak = ui_handle.clone();
        ui.on_export_txt(move || {
            let mut txt_content = String::new();
            for item in history_clone.iter() {
                txt_content.push_str(&format!("[{}] {}\n", item.time, item.translation));
            }
            let _ = std::fs::write("subtitles_export.txt", txt_content);
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_status_text("Đã xuất file subtitles_export.txt".into());
            }
        });
    }

    // YouTube Load Video
    {
        let ui_weak = ui_handle.clone();
        ui.on_load_youtube_video(move |url| {
            if url.is_empty() {
                if let Some(ui) = ui_weak.upgrade() {
                    ui.set_status_text("Vui lòng nhập link YouTube hợp lệ".into());
                }
                return;
            }

            if let Some(ui) = ui_weak.upgrade() {
                ui.set_status_text("Đang tải phụ đề YouTube...".into());
            }

            let u_str = url.to_string();
            let ui_bg = ui_weak.clone();

            tokio::spawn(async move {
                let ui_weak2 = ui_bg.clone();
                let ui_weak3 = ui_bg.clone();
                let client = reqwest::Client::new();
                if let Ok(resp) = client
                    .post("http://127.0.0.1:3000/api/youtube-subtitles")
                    .json(&serde_json::json!({
                        "url": u_str,
                        "target_lang": "vi"
                    }))
                    .send()
                    .await
                {
                    if let Ok(data) = resp.json::<serde_json::Value>().await {
                        if let Some(segments) = data.get("segments").and_then(|s| s.as_array()) {
                            let mut list = Vec::new();
                            for seg in segments {
                                let orig = seg.get("text").and_then(|t| t.as_str()).unwrap_or("").to_string();
                                let trans = seg.get("translated_text").and_then(|t| t.as_str()).unwrap_or(&orig).to_string();
                                list.push((orig, trans));
                            }

                            let _ = slint::invoke_from_event_loop(move || {
                                if let Some(ui) = ui_weak2.upgrade() {
                                    let mut first_line = String::new();
                                    let mut items: Vec<HistoryItem> = Vec::new();
                                    for (orig, trans) in list {
                                        if first_line.is_empty() && !trans.is_empty() {
                                            first_line = trans.clone();
                                        }
                                        items.push(HistoryItem {
                                            time: "YT".into(),
                                            source: orig.into(),
                                            translation: trans.into(),
                                        });
                                    }
                                    let count = items.len() as i32;
                                    let model = std::rc::Rc::new(slint::VecModel::from(items));
                                    ui.set_history_items(slint::ModelRc::from(model));
                                    ui.set_history_count(count);
                                    if !first_line.is_empty() {
                                        ui.set_current_vi_sub(first_line.into());
                                    }
                                    ui.set_status_text("Đã nạp phụ đề YouTube thành công!".into());
                                }
                            });
                            return;
                        }
                    }
                }

                let _ = slint::invoke_from_event_loop(move || {
                    if let Some(ui) = ui_weak3.upgrade() {
                        ui.set_status_text("Không tìm thấy CC YouTube. Hãy dùng Quét OCR hoặc Nghe Whisper!".into());
                    }
                });
            });
        });
    }

    ui.on_edit_ocr_zone(|| {
        println!("[LiveSub] Mở trình chỉnh vùng quét OCR...");
    });

    println!("============================================================");
    println!("✨ LiveSub Studio v1.0.5 Native Rust Desktop Started Successfully!");
    println!("   GUI Engine: Slint 100% Native Rust (Zero React, Zero Node.js)");
    println!("============================================================");

    ui.run()
}

fn chrono_lite_time() -> String {
    use std::time::SystemTime;
    let now = SystemTime::now()
        .duration_since(SystemTime::UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs();
    let seconds = now % 60;
    let minutes = (now / 60) % 60;
    let hours = (now / 3600 + 7) % 24; // UTC+7
    format!("{:02}:{:02}:{:02}", hours, minutes, seconds)
}
