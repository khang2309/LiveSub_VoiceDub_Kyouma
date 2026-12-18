# LiveSub Studio – tiếp tục phát triển trên máy Windows mới

Tài liệu này mô tả cách khôi phục dự án sau khi cài lại Windows. Mã nguồn Rust, frontend, cấu hình Tauri, model OCR và từ điển tiếng Việt được lưu trong repository. Các model lớn còn lại được tải bằng script có URL cố định; không dùng đường dẫn tuyệt đối của máy cũ.

## 1. Chuẩn bị

Cài các thành phần sau:

1. Git for Windows
2. Rust stable từ <https://rustup.rs/>
3. Node.js LTS (kèm npm)
4. NVIDIA driver nếu máy có GPU NVIDIA. Không cần cài Python.

Sau đó mở PowerShell:

```powershell
git clone https://github.com/khang2309/LiveSub_VoiceDub_Kyouma.git
Set-Location LiveSub_VoiceDub_Kyouma
git lfs install
git lfs pull
```

## 2. Tải model và build

Chạy đúng script từ thư mục repository:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\setup.bat
```

Script dùng thư mục repository làm gốc, tự tạo `models/`, tải Whisper/VieNeu/MOSS/OCR và build `livesub.exe`. Chạy lại an toàn: file đã đủ sẽ được bỏ qua. Không sửa các đường dẫn model thành `C:\dich` hoặc đường dẫn của máy khác.

Nếu chỉ muốn tải model:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\rust\setup-models.ps1
```

Frontend và backend:

```powershell
npm install
npm --prefix frontend install
npm --prefix frontend run build
cargo build --release --manifest-path rust/livesub-app/Cargo.toml
```

## 3. Chạy kiểm thử

```powershell
npm --prefix frontend test -- --runInBand
cargo test --manifest-path rust/livesub-app/Cargo.toml --lib
cargo check --manifest-path rust/livesub-app/Cargo.toml
```

Frontend build được chép vào `public/`; binary release nằm tại `rust/target/release/livesub.exe` và bản tiện dụng ở `bin/livesub.exe` sau khi chạy script.

## 4. Đóng gói Windows

Tauri cần `cargo tauri`/CLI tương ứng. Build NSIS từ root:

```powershell
cargo tauri build --config src-tauri/tauri.conf.json
```

Installer được tạo trong `src-tauri/target/release/bundle/nsis/`. Cấu hình `offlineInstaller` của WebView2 đã nằm trong `src-tauri/tauri.conf.json`; vì vậy máy trắng tinh không cần WebView2 cài sẵn. Bản installer debug-log hiện được lưu bằng Git LFS tại `LiveSub-Studio-1.0.5-debug-log-setup.exe`; sau `git lfs pull` có thể dùng ngay. SHA-256 hiện tại: `246CD65719DE887C9FF497E743D4FA272E755A36BF54B52254179AF9D0918245`.

## 5. OCR trên máy mới

Trong app, chọn **Màn hình / Tab Phim**, bấm **Đọc Sub OCR**, chọn vùng phụ đề rồi bấm bắt đầu. Vùng đã chọn không bị tự đổi. Nếu không nhận chữ:

1. Bấm nút **🧾 Log** ở thanh tiêu đề.
2. Bắt đầu OCR và chờ 5–10 giây.
3. Xuất file `.log` rồi kiểm tra các dòng `OCR=...`, `device=...`, `OCR GPU inference failed`.
4. Kiểm tra `models/ocr/` có detector, recognizer và `vietocr_viesvtr_v7.onnx`.

GPU OCR dùng DirectML khi có thể; nếu inference GPU trả lỗi, engine tự chuyển sang CPU để không làm mất chức năng. Đây là fallback runtime, không phải đường dẫn tuyệt đối.

## 6. Nút Log và chẩn đoán

Nút **🧾 Log** hiển thị console/error/unhandled rejection của frontend và trạng thái pipeline backend định kỳ. Có thể sao chép hoặc xuất `.log` để gửi khi báo lỗi. Không đưa `.env`, API key, token hay file cấu hình cá nhân vào commit.

## 7. Quy tắc phát triển

- Chỉ commit source, test, script tải model và tài liệu.
- Không commit `node_modules`, `target`, log, cache, `.env`, settings cá nhân.
- Mỗi thay đổi phải chạy test frontend và `cargo check` trước khi push.
- Giữ `main` ở trạng thái build được; tạo branch ngắn hạn cho thay đổi lớn.

## 8. Thành phần model

Danh sách URL và đích tải được định nghĩa tập trung trong `rust/setup-models.ps1`. Không cần chép model từ máy cũ nếu có mạng; script sẽ tải đúng phiên bản vào thư mục tương đối `models/`.
