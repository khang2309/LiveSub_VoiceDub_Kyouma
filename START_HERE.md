# Bắt đầu từ máy Windows trắng

## Nếu chỉ muốn sử dụng

1. Cài driver GPU NVIDIA mới nhất nếu máy có NVIDIA GPU. Nếu không có, ứng dụng vẫn có thể chạy OCR bằng CPU/DirectML nhưng chậm hơn.
2. Tải `LiveSub-Studio-1.0.5-debug-log-setup.exe` từ repository bằng Git LFS hoặc bản phát hành được cung cấp.
3. Nhấp đúp installer và giữ tùy chọn mặc định. Installer đã kèm WebView2 offline.
4. Mở **LiveSub Studio** từ shortcut Desktop.
5. Lần chạy đầu cần Internet để tải các model lớn còn thiếu. Chờ màn hình tiến trình đạt 100%; không tắt ứng dụng giữa chừng.
6. Chọn **Màn hình / Tab Phim** → **Đọc Sub OCR** → **Chỉnh vùng** → kéo vùng quanh phụ đề → **Áp dụng vùng quét** → bắt đầu đọc.

Nếu cần xem lý do không nhận OCR, bấm nút **🧾 Log**, chạy OCR 5–10 giây rồi xuất file log.

## Nếu muốn tiếp tục lập trình

Cài Git, Git LFS, Rust stable và Node.js LTS. Sau đó mở PowerShell:

```powershell
git clone https://github.com/khang2309/LiveSub_VoiceDub_Kyouma.git
cd LiveSub_VoiceDub_Kyouma
git lfs install
git lfs pull
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\setup.bat
```

`setup.bat` sẽ:

- tải Whisper CUDA runtime/model;
- tải VieNeu-TTS, MOSS codec và tách các head cần thiết;
- kiểm tra/tải các model VietOCR và PP-OCR;
- cài dependency frontend;
- build binary Rust release.

Sau khi hoàn tất, chạy `livesub.exe` hoặc `bin\livesub.exe`.

## Kiểm tra cài đặt

```powershell
npm --prefix frontend test -- --runInBand
cargo test --manifest-path rust/livesub-app/Cargo.toml --lib
cargo check --manifest-path rust/Cargo.toml
```

Trong app, trạng thái backend phải báo OCR `ready`. Nếu GPU inference lỗi, engine tự chuyển OCR sang CPU; nếu model thiếu, chạy lại `.\scripts\setup.bat`.

## Lưu ý quan trọng

- Luôn chạy `git lfs pull`; nếu bỏ qua, các model lớn chỉ là file pointer vài trăm byte và app sẽ không hoạt động.
- Không đổi thư mục `models` sang đường dẫn tuyệt đối. Ứng dụng tự tìm model cạnh executable, trong `resources`, hoặc `%LOCALAPPDATA%\LiveSub Studio`.
- Không commit `.env`, API key, `livesub_settings.json`, `node_modules`, `target` hoặc log cá nhân.
