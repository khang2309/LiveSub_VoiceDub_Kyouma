# 🚀 Hướng Dẫn Triển Khai LiveSub Lên Vercel & Kết Nối Backend

Tài liệu này hướng dẫn cách triển khai giao diện **LiveSub Studio** lên nền tảng đám mây **Vercel** ở nhánh `feature/vercel` và kết nối với máy chủ AI Backend chạy trên máy tính của bạn.

---

## 🌐 1. Cách Triển Khai Lên Vercel

### Cách A: Qua Giao Diện Web Vercel (Khuyên Dùng - Tự Động Triển Khai)

1. Truy cập [vercel.com](https://vercel.com) và đăng nhập tài khoản.
2. Bấm nút **"Add New..."** ➡️ Chọn **"Project"**.
3. Chọn kho lưu trữ GitHub của bạn: `khang2309/LiveSub_VoiceDub_Kyouma`.
4. Trong phần cấu hình dự án:
   - **Production Branch:** Chọn nhánh **`feature/vercel`** (hoặc tạo Preview Deployment từ nhánh này).
   - **Framework Preset:** Vercel sẽ tự động nhận diện `Vite`.
   - **Build and Output Settings:** Đã được cấu hình tự động trong file `vercel.json`:
     - *Build Command:* `npm run build:frontend`
     - *Output Directory:* `public`
5. Bấm **"Deploy"**. Vercel sẽ tiến hành build và cấp cho bạn một tên miền miễn phí dạng:  
   `https://livesub-studio.vercel.app`

---

### Cách B: Bằng Dòng Lệnh Vercel CLI

Nếu bạn muốn deploy trực tiếp từ Terminal trên máy tính:
```powershell
# 1. Đăng nhập Vercel:
vercel login

# 2. Triển khai nhánh hiện tại:
vercel
```

---

## 🖥️ 2. Kết Nối Web Vercel Với Máy Chủ AI Backend

Giao diện LiveSub trên Vercel chạy giao thức bảo mật `https://`. Để sử dụng các tính năng AI chuyên sâu (Whisper nhận diện giọng nói, VieNeu-TTS lồng tiếng GPU, OCR phụ đề), bạn chỉ cần bật máy chủ trên máy tính:

1. Vào thư mục:
   ```text
   c:\dich\backend-server
   ```
2. Nhấp đúp vào file:
   ```text
   start-server-tunnel.bat
   ```
3. File này sẽ:
   - Khởi động LiveSub Engine tại cổng `3000`.
   - Mở một đường hầm an toàn HTTPS miễn phí (qua Cloudflare Tunnel hoặc Localtunnel).
   - Hiển thị đường dẫn HTTPS công khai, ví dụ:  
     `https://quick-rabbit-42.trycloudflare.com` (hoặc `https://xyz.loca.lt`)
4. **Kết nối trên web Vercel**:
   - Mở trang web Vercel của bạn (ví dụ: `https://livesub-studio.vercel.app`).
   - Bấm vào nút **"Máy chủ"** ở góc trên bên phải thanh tiêu đề.
   - Dán đường dẫn HTTPS ở Bước 3 vào và bấm **OK**.
5. Đèn trạng thái sẽ báo **"Sẵn sàng"** và bạn có thể sử dụng đầy đủ toàn bộ tính năng thuyết minh thời gian thực!

---

## 📁 3. Cấu Trúc Nhánh `feature/vercel`

- `vercel.json`: Tệp tin cấu hình triển khai, header CORS, caching và định tuyến cho Vercel.
- `package.json`: Cung cấp script `npm run build:frontend` cho Vercel CI/CD pipeline.
- `backend-server/`:
  - `start-server-tunnel.bat`: Kịch bản 1-click khởi động server + tạo đường hầm HTTPS cho Vercel.
  - `start-server.bat`: Kịch bản khởi động server cho mạng LAN cục bộ.
  - `server-config.json`: Cấu hình danh sách endpoint và cổng lắng nghe.
  - `README.md`: Hướng dẫn vận hành server backend.
- `VERCEL_GUIDE.md`: Tài liệu hướng dẫn này.
