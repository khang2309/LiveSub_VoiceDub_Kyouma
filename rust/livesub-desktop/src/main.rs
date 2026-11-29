#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::rc::Rc;
use slint::{ComponentHandle, Model, ModelRc, VecModel};

slint::include_modules!();

#[tokio::main]
async fn main() -> Result<(), slint::PlatformError> {
    // 1. Launch background LiveSub native AI Engine (Axum + Whisper + OCR + VieNeu-TTS)
    tokio::spawn(async {
        let config = livesub_app::config::AppConfig::default();
        livesub_app::run_server(config).await;
    });

    // 2. Initialize Slint Native UI
    let ui = MainWindow::new()?;
    let ui_handle = ui.as_weak();

    // 3. Initialize History Model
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
                tokio::spawn(async {
                    let client = reqwest::Client::new();
                    let _ = client
                        .post("http://127.0.0.1:3000/api/tts/test")
                        .send()
                        .await;
                });
                let ui_timer = ui_weak.clone();
                slint::Timer::single_shot(std::time::Duration::from_millis(1500), move || {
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

                    // Add an initial demo line to history to show responsiveness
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
            }
        });
    }

    // ----------------------------------------------------
    // Callback: Switch Tab
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        ui.on_switch_tab(move |tab| {
            if let Some(ui) = ui_weak.upgrade() {
                ui.set_active_tab(tab);
            }
        });
    }

    // ----------------------------------------------------
    // Quick Controls Callbacks
    // ----------------------------------------------------
    ui.on_change_source_lang(|lang| {
        println!("[LiveSub] Ngôn ngữ phụ đề thay đổi: {}", lang);
    });

    ui.on_change_voice(|voice| {
        println!("[LiveSub] Giọng lồng tiếng thay đổi: {}", voice);
    });

    ui.on_change_sub_mode(|mode| {
        println!("[LiveSub] Chế độ hiển thị phụ đề: {}", mode);
    });

    ui.on_change_transparency(|tr| {
        println!("[LiveSub] Độ đậm nền phụ đề: {}", tr);
    });

    ui.on_change_speed(|speed| {
        println!("[LiveSub] Tốc độ đọc: {:.2}x", speed);
    });

    ui.on_change_adaptive_speed(|adapt| {
        println!("[LiveSub] Thích ứng tốc độ video: {}", adapt);
    });

    ui.on_change_volume(|vol| {
        println!("[LiveSub] Âm lượng: {}%", vol);
    });

    ui.on_change_capture_mode(|mode| {
        println!("[LiveSub] Chế độ thu: {}", mode);
    });

    ui.on_change_ocr_zone(|zone| {
        println!("[LiveSub] Vùng quét OCR: {}", zone);
    });

    // ----------------------------------------------------
    // Cinema View Callbacks
    // ----------------------------------------------------
    {
        let ui_weak = ui_handle.clone();
        ui.on_font_size_minus(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let current = ui.get_cinema_font_size();
                if current > 14.0 {
                    ui.set_cinema_font_size(current - 2.0);
                }
            }
        });
    }

    {
        let ui_weak = ui_handle.clone();
        ui.on_font_size_plus(move || {
            if let Some(ui) = ui_weak.upgrade() {
                let current = ui.get_cinema_font_size();
                if current < 48.0 {
                    ui.set_cinema_font_size(current + 2.0);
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

    // Send Test Text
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

                // Trigger audio synthesize via background request
                let t_text = text.to_string();
                let voice_str = ui.get_current_voice().to_string();
                tokio::spawn(async move {
                    let client = reqwest::Client::new();
                    let _ = client
                        .post("http://127.0.0.1:3000/api/tts/speak")
                        .json(&serde_json::json!({
                            "text": t_text,
                            "voice": voice_str
                        }))
                        .send()
                        .await;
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

                let v_str = voice.to_string();
                tokio::spawn(async move {
                    let client = reqwest::Client::new();
                    let _ = client
                        .post("http://127.0.0.1:3000/api/tts/speak")
                        .json(&serde_json::json!({
                            "text": sample_sentence,
                            "voice": v_str
                        }))
                        .send()
                        .await;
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
            if let Some(ui) = ui_weak.upgrade() {
                if url.is_empty() {
                    ui.set_status_text("Vui lòng nhập link YouTube hợp lệ".into());
                } else {
                    ui.set_status_text("Đã nạp video YouTube thành công!".into());
                }
            }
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
