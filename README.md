# 🎬 LiveSub & VoiceDub AI Studio

**Hệ Thống Phụ Đề & Thuyết Minh / Lồng Tiếng AI Thời Gian Thực Đa Nguồn (100% Pure Rust & Universal Chrome Extension)**  
*(NVIDIA RTX CUDA / DirectML | Faster-Whisper + VinAI Translate + VieNeu-TTS Turbo Chunk-Streaming + RapidOCR Diacritics)*

---

## 🚀 Tải Về & Cài Đặt (Zero-Setup)

Bạn không cần cài đặt Python, Node.js hay Rust/Cargo để sử dụng ứng dụng. Toàn bộ hệ thống hỗ trợ trọng tâm **6 ngôn ngữ** (**Tiếng Việt, Tiếng Nhật, Tiếng Anh, Tiếng Trung, Tiếng Hàn, Tiếng Thái**):

### 📦 1. Ứng Dụng Windows Desktop (NSIS Installer)
Tải trực tiếp bản cài đặt hoặc bản chạy ngay từ GitHub Releases chính thức:

* 🚀 **[Tải setup.exe (Bộ Cài Đặt Tự Động)](https://github.com/khang2309/LiveSub_VoiceDub_Kyouma/releases/download/v1.0.5/setup.exe)** *(~157.9 MB - Đã đóng gói sẵn, tự tạo shortcut Desktop)*
* ⚡ **[Tải livesub.exe (Bản Chạy Trực Tiếp Portable)](https://github.com/khang2309/LiveSub_VoiceDub_Kyouma/releases/download/v1.0.5/livesub.exe)** *(~79.4 MB - Không cần cài đặt)*
* 🏷️ Xem chi tiết các bản phát hành: **[GitHub Releases Trang Tải Về](https://github.com/khang2309/LiveSub_VoiceDub_Kyouma/releases/latest)**

1. **Cài đặt:** Nhấp đúp vào `setup.exe` để cài đặt. Trình cài đặt sẽ tự động tạo lối tắt **LiveSub Studio** ngoài màn hình Desktop.
2. **Mở ứng dụng:** Khởi động từ Desktop và bắt đầu xem phim, anime hoặc video YouTube.

### 🛠️ 2. Dành Cho Developer (Tự Build & Đóng Gói Từ Source)
Mã nguồn trên Git giữ đầy đủ source Rust, React UI, OCR và các script tự động:
```powershell
git clone https://github.com/khang2309/LiveSub_VoiceDub_Kyouma.git
cd LiveSub_VoiceDub_Kyouma

# Cài đặt model AI & build livesub.exe:
.\scripts\setup.bat

# Hoặc đóng gói ra file setup.exe mới:
.\scripts\Dong-Goi-Installer.bat
```
Script `scripts\setup.bat` (và `rust\setup-models.ps1`) sẽ tự động tải về và giải nén các trọng số AI lớn (`Whisper Large-v3-Turbo CUDA`, `VieNeu-TTS v3 Turbo ONNX`, `MOSS Codec`, `PP-OCR`) mà không làm phình dung lượng git repo.

---

### 🌐 3. Tiện Ích Trình Duyệt Chrome Extension (Manifest V3)
Tiện ích mở rộng chạy trực tiếp trên Google Chrome, Microsoft Edge, Brave, Cốc Cốc:
1. Mở trình duyệt và truy cập `chrome://extensions/`
2. Bật công tắc **Chế độ dành cho nhà phát triển** (**Developer mode**).
3. Bấm **Tải tiện ích đã giải nén** (**Load unpacked**) và chọn thư mục:
   ```
   C:\dich\extension
   ```
4. Xem video trên bất kỳ trang web nào (YouTube, AnimeVietsub, AnimeHay, Netflix, Bilibili...) — tiện ích sẽ tự động đồng bộ và thuyết minh! Bấm **`Alt + D`** để bật/tắt nhanh.

---

## 📖 Hướng Dẫn Sử Dụng & Các Tính Năng Mới

### Bước 1: Chọn Nguồn Phát Video
* 🌐 **Link YouTube:** Dán link video YouTube (hỗ trợ dịch phụ đề gốc CC, tự động lồng tiếng giọng Việt).
* 💻 **Màn Hình / Tab Phim:** Xem phim trên **Netflix, Bilibili, AnimeHay, AnimeVietsub, WeTV, VLC Player, PotPlayer**... Bấm *"Bắt Đầu Đọc & Lồng Tiếng"* và chia sẻ Tab hoặc Cửa sổ phim (nhớ tích chọn *"Chia sẻ âm thanh / Share system audio"*).

### Bước 2: Tùy Chỉnh Âm Thanh & Vùng Quét Phụ Đề
* 🔊 **Âm lượng (Volume):** Kéo thanh trượt âm lượng (0% – 100%) phù hợp với tai nghe / loa ngoài.
* ⏩ **Tốc độ đọc (Rate):** Điều chỉnh tốc độ giọng đọc linh hoạt từ `0.80x` đến `1.75x`.
* ⚡ **Thích ứng video (Adaptive Speed):**
  * **BẬT (Khuyên dùng):** AI tự động điều chỉnh tốc độ nói vừa khít với thời lượng xuất hiện của phụ đề trên màn hình, giúp video luôn phát liên tục mượt mà.
  * **TẮT:** Cố định tốc độ đọc theo đúng giá trị thanh trượt.
* ✂️ **Vùng quét OCR tùy chỉnh kiểu Snipping Tool (Custom Region):**
  - **Kéo khoanh vùng trực quan:** Mở bảng chọn vùng quét với giao diện tựa như Windows Snipping Tool. Kèm thước ngắm Laser chữ thập (Laser Crosshairs) và tọa độ thời gian thực để căn chuẩn theo mép video.
  - **Hiệu ứng khoét sáng (Cutout Masking):** Toàn bộ khung cảnh bên ngoài được phủ lớp tối mờ, khu vực chọn sáng rõ trong suốt 100%.
  - **8 điểm neo co giãn & Kéo di chuyển:** Vừa thả chuột xong, khung hiện 8 điểm neo tròn ở 4 góc và 4 cạnh để co giãn linh hoạt, nút kéo di chuyển ở giữa khung cùng các nút vi chỉnh 1%, co giãn 2%.
  - **Lưu trữ tự động:** Vùng quét được lưu vĩnh viễn vào bộ nhớ máy, mở lại ứng dụng tự nạp lại ngay lập tức.
* 🪟 **Độ trong suốt nền phụ đề (Đồng bộ 2 chiều):**
  - Hỗ trợ 3 chế độ nền: **Trong** (không nền, chỉ giữ chữ viền đen), **Mờ** (kính mờ), **Đậm** (nền tối rõ nhất).
  - Cả giao diện chính và thanh công cụ cửa sổ **Ghim PiP (Picture-in-Picture)** đều có bộ 3 nút `[Trong] [Mờ] [Đậm]`, đổi một bên thì bên kia đổi đồng bộ tức thì.
* 📝 **Chế độ hiển thị phụ đề đa dạng & Cỡ chữ 30px to rõ:**
  - **Song ngữ:** Hiển thị trọn vẹn cả dòng gốc và dòng dịch tiếng Việt, cỡ chữ to rõ ràng.
  - **Chỉ Tiếng Anh (hoặc Chỉ Tiếng Gốc):** Dòng tiếng Anh tự động phóng to thành dòng phụ đề chính (30px+, in đậm 800) trong khi tai bạn vẫn nghe thuyết minh tiếng Việt chuẩn xác.
  - **Chỉ Tiếng Việt / Không Sub:** Tùy chọn xem thuần Vietsub hoặc ẩn toàn bộ chữ để tập trung nghe âm thanh.
  - **Phím chỉnh cỡ chữ `A-` / `A+`:** Phóng to / thu nhỏ phụ đề từ 18px đến 54px, đồng bộ ngay lập tức giữa màn hình chính, in-video player và Ghim PiP.

### Bước 3: Chọn Giọng Lồng Tiếng
* Chọn 1 trong các giọng đọc AI truyền cảm, tự nhiên:
  * 🎙️ **Trúc Ly (Nữ Hà Nội - Truyền Cảm, Dịu Dàng)** *(Mặc định khuyên dùng)*
  * 🎙️ **Hải Đăng (Nam Hà Nội - Trầm Ấm, Chững Chạc)**
  * 🎙️ **Thiện Minh (Nam Kể Chuyện - Lôi Cuốn)**
  * 🎙️ **Mai Anh, Thùy Dung, Thái Sơn, Ngọc Huyền, Quỳnh Anh, Đức Trí, Minh Đức, Kim Thanh...**
* Bấm nút **"Nghe Thử"** để kiểm tra chất giọng.

---

## 💾 Tự Động Lưu Cấu Hình Toàn Diện (Settings Persistence)

Ứng dụng được tích hợp cơ chế lưu trữ bền vững hai lớp (**Dual-Layer Persistence**), đảm bảo **mọi tùy chọn của bạn đều được ghi nhớ tự động khi tắt/mở lại ứng dụng**:
1. **Client-Side Cache (`localStorage`):** Khôi phục giao diện người dùng tức thì (**0ms delay**), không bị giật hay nhảy giao diện khi khởi động.
2. **On-Disk Authority (`livesub_settings.json`):** Tự động đồng bộ và lưu trữ tại `%LOCALAPPDATA%\LiveSub Studio\livesub_settings.json`. Dù người dùng xóa cache trình duyệt, đổi màn hình hay chạy ở chế độ ẩn danh, cấu hình vẫn được bảo toàn nguyên vẹn.

**Các thông số được tự động lưu gồm có:**
- 🔊 **Âm lượng giọng đọc** (`volume`)
- ⏩ **Tốc độ phát âm thanh** (`playback_rate`)
- ⚡ **Bật/Tắt thích ứng video** (`adaptive_speed`)
- ✂️ **Vùng quét OCR** (`ocr_zone`) & **Tọa độ khung tùy chỉnh** (`ocr_custom_region`)
- 🎙️ **Giọng đọc đã chọn** (`voice`)
- 🌐 **Ngôn ngữ gốc** (`source_lang`)
- 📝 **Chế độ phụ đề** (`sub_mode`: Song ngữ, Chỉ Tiếng Việt, Chỉ Tiếng Gốc, Tắt Sub)
- 🪟 **Độ trong suốt nền phụ đề** (`transparency`: Trong suốt, Kính mờ, Nền đậm)
- ⚙️ **Chế độ nhận diện hệ thống & YouTube** (`system_mode`, `yt_mode`, `active_source`)

---

## ⚡ Các Tính Năng Công Nghệ Nổi Bật

### 1. True Progressive Chunk Streaming (VieNeu-TTS)
* **Loại bỏ hoàn toàn độ trễ câu:** Thay vì chờ GPU tạo xong toàn bộ câu âm thanh (~2.9s) mới bắt đầu phát, hệ thống phát luồng âm thanh lũy tiến (**progressive chunk streaming**) ngay từ frame đầu tiên với **TTFA ~150ms**.
* **Ngữ điệu tự nhiên trọn vẹn:** Không cắt nhỏ câu làm đứt gãy cao độ hoặc mất dấu tiếng Việt; thuật toán giữ nguyên câu gốc và dùng micro-ramp 3ms chuyển tiếp êm ái chống giật/bụp méo tiếng (anti-pop).

### 2. 100% Pure Rust Native Engine (Zero GIL, Siêu Nhẹ & Ổn Định)
* Backend hoàn toàn không dùng Python runtime cồng kềnh, loại bỏ 100% hiện tượng nghẽn GIL (Global Interpreter Lock).
* Tiêu thụ RAM cực thấp, khởi động tức thì chỉ trong 0.2 giây.

### 3. Tối Ưu Nhận Diện Dấu Phụ Đề Anime & Tiếng Việt (OCR Engine)
* Thuật toán giải mã Viterbi kết hợp từ điển ngữ cảnh chuyên sâu:
  - Phân biệt chính xác nguyên âm có dấu mũ (`ô`, `ê`, `â`) với nguyên âm dấu sắc (`ó`, `é`, `á`).
  - Tự động sửa lỗi quang học trong anime: `rễ ô đầu` (thay vì nhầm thành `rê ở đâu`), `phơi khô` (thay vì `phơi khó`), `mỗi năm` (thay vì `môi năm`), `một nửa` (thay vì `môt nữa`), `trả được` (thay vì `tra được`).
  - Tự động lọc sạch rác nút tua `Dù 10`, `10`, `:59` của trình phát video web.
  - Cửa sổ PiP thông minh: Tự động ẩn dòng nguồn khi xem phim Vietsub, không bao giờ hiển thị 2 dòng chữ Tiếng Việt đè lên nhau.

---

## ⌨️ Bảng Phím Tắt Nhanh

| Phím tắt | Chức năng |
| :--- | :--- |
| **`M`** | Bật / Tắt âm lồng tiếng tức thì (**Mute / Unmute**) |
| **`P`** | Tạm dừng / Tiếp tục quét phụ đề (**Pause / Resume Scanning**) |
| **`Alt + D`** | Bật / Tắt nhanh thuyết minh trong Chrome Extension |
| **`T`** | Đổi nhanh độ trong suốt nền phụ đề (Trong suốt / Mờ / Đậm) |
| **`+` / `=`** | Tăng cỡ chữ phụ đề (+2px) |
| **`-` / `_`** | Giảm cỡ chữ phụ đề (-2px) |
| **`Escape`** | Đóng hộp thoại chọn vùng OCR tùy chỉnh |
| **`Enter`** | Áp dụng vùng quét OCR vừa vẽ |

---

## 🛠️ Cấu Trúc Thư Mục Dự Án

```
LiveSub_VoiceDub_Kyouma/
├── setup.exe                    # Bộ cài đặt Windows Setup chuẩn NSIS
├── livesub.exe                  # Ứng dụng Desktop Portable chạy trực tiếp
├── extension/                   # Tiện ích mở rộng Chrome Extension (Manifest V3)
│   ├── manifest.json            # Cấu hình tiện ích
│   ├── popup.html / popup.js    # Giao diện điều khiển lồng tiếng
│   ├── content.js / style.css   # Script đồng bộ video, audio ducking & phụ đề
│   └── background.js            # Service worker kết nối TTS engine
├── public/                      # Giao diện người dùng Web & Desktop Studio (Vite + React)
│   ├── index.html               # Dashboard Studio chính (v1.0.5)
│   ├── loader.html              # Màn hình Splash tải hệ thống
│   └── overlay.html             # Cửa sổ phụ đề nổi Always-on-Top PiP
├── rust/                        # Mã nguồn Pure Rust Workspace
│   ├── livesub-app/             # Axum HTTP/WS Server binary & REST API Settings
│   ├── vieneu-tts-rs/           # Native VieNeu Neural TTS Inference Engine
│   ├── ocr-engine-rs/           # Engine OCR nhận diện phụ đề thời gian thực
│   └── translation-router-rs/   # Bộ định tuyến dịch thuật offline & online
├── src-tauri/                   # Mã nguồn ứng dụng Desktop Tauri v2 & NSIS Installer
├── scripts/                     # Các script bảo trì, đóng gói và shortcut
├── PRIVACY_POLICY.md            # Chính sách quyền riêng tư
├── REGRESSION.md                # Quy chuẩn kiểm thử hồi quy
└── README.md                    # Tài liệu hướng dẫn sử dụng
```

---

## 📜 Giấy Phép & Bản Quyền

Dự án phát triển bởi **khang2309**.  
Mọi đóng góp (Pull Request), phản hồi lỗi (Issue) đều được hoan nghênh!
