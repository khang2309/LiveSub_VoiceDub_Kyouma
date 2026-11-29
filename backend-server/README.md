# 🖥️ LiveSub Backend Server Package

Thư mục này chứa các kịch bản chạy máy chủ AI Backend cho **LiveSub Studio**, cho phép bạn bật server trên máy tính bất cứ khi nào cần xử lý thuyết minh, dịch thuật và OCR cho web Vercel hoặc thiết bị di động.

---

## 🚀 1. Cách Chạy Backend Server

### Lựa chọn A: Dành cho Web Vercel (`start-server-tunnel.bat`) - KHUYÊN DÙNG
Vì website triển khai trên Vercel chạy giao thức bảo mật `https://`, trình duyệt sẽ chặn các kết nối HTTP không an toàn (Mixed Content).  
File `start-server-tunnel.bat` sẽ tự động:
1. Bật máy chủ AI `livesub.exe` tại cổng `3000`.
2. Tạo ngay một đường hầm HTTPS công khai miễn phí (qua Cloudflare Tunnel hoặc Localtunnel).
3. Hiển thị đường dẫn dạng: `https://ten-mien.loca.lt` hoặc `https://xxx.trycloudflare.com`.

👉 **Cách kết nối với Vercel:**
- Copy đường dẫn `https://...` được tạo ra.
- Truy cập vào trang web LiveSub trên Vercel của bạn.
- Bấm vào nút **"Máy chủ"** ở góc trên bên phải thanh tiêu đề.
- Dán đường dẫn vào và bấm OK. Toàn bộ tính năng AI sẽ được kết nối trực tiếp với GPU của bạn!

---

### Lựa chọn B: Dành cho Mạng LAN / Nội Bộ (`start-server.bat`)
Sử dụng khi bạn xem trực tiếp trên máy tính hoặc điện thoại Android cùng kết nối Wi-Fi ở nhà:
- Nhấp đúp vào `start-server.bat`.
- Máy chủ sẽ lắng nghe tại `http://localhost:3000` và `http://<IP-May-Tinh>:3000`.

---

## 📡 2. Kiểm Tra Hoạt Động (Health Check)

Bạn có thể kiểm tra nhanh máy chủ bằng trình duyệt hoặc lệnh:
- `http://localhost:3000/api/health` ➡️ Trả về trạng thái hoạt động của engine.
- `http://localhost:3000/api/tts-status` ➡️ Trả về trạng thái mô hình VieNeu-TTS và các giọng đọc.
- `http://localhost:3000/api/pipeline-status` ➡️ Trả về trạng thái các module Whisper, OCR, Translator.
