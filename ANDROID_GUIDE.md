# Hướng Dẫn Sử Dụng LiveSub Trên Thiết Bị Android 📱

Tài liệu này hướng dẫn cách kết nối và sử dụng **LiveSub Studio** trên điện thoại, máy tính bảng Android ở nhánh `feature/android`.

---

## 💡 1. Cơ Chế Hoạt Động

LiveSub Studio vận hành các mô hình trí tuệ nhân tạo thần kinh chuyên sâu:
- **Whisper C++/CUDA**: Nhận dạng giọng nói đa ngôn ngữ siêu tốc.
- **VieNeu-TTS**: Giọng đọc thuyết minh tiếng Việt tự nhiên thời gian thực chạy trên GPU.
- **OCR Engine**: Nhận diện phụ đề cứng bằng Deep Learning.

Do yêu cầu năng lực phần cứng GPU để đạt độ trễ thời gian thực (<0.5 giây), kiến trúc trên Android được thiết kế theo mô hình **Client - Host**:
- **PC (Windows/Linux)**: Đóng vai trò máy chủ trung tâm (**AI Hub**), gánh toàn bộ tải xử lý AI, mô hình và âm thanh.
- **Android**: Đóng vai trò **Studio Client** siêu nhẹ, cho phép điều khiển từ xa, theo dõi phụ đề và nghe âm thanh lồng tiếng trực tiếp ngay trên điện thoại hoặc máy tính bảng.

---

## 🚀 2. Cách 1: Sử Dụng Ngay Qua PWA / Web (Khuyên Dùng - Nhanh Nhất)

Bạn **không cần phải build APK** phức tạp mà vẫn có trải nghiệm mượt mà toàn màn hình y hệt ứng dụng gốc nhờ công nghệ Progressive Web App (PWA).

### Các bước thực hiện:
1. **Khởi động LiveSub trên PC**:
   - Mở ứng dụng LiveSub trên máy tính (chạy `livesub.exe` hoặc bản cài đặt `setup.exe`).
   - Máy chủ nội bộ sẽ tự động lắng nghe tại cổng `3000` trên toàn bộ dải mạng LAN (`0.0.0.0:3000`).

2. **Lấy địa chỉ IP của máy tính**:
   - Mở Terminal hoặc PowerShell trên PC, gõ lệnh:
     ```powershell
     ipconfig
     ```
   - Tìm dòng **IPv4 Address** của card mạng Wi-Fi (ví dụ: `192.168.1.15`).

3. **Mở trên điện thoại Android**:
   - Đảm bảo điện thoại Android kết nối **chung mạng Wi-Fi** với PC.
   - Mở trình duyệt Chrome trên Android và truy cập:
     ```text
     http://192.168.1.15:3000
     ```
   - Bấm vào menu **⋮ (3 chấm)** ở góc trên bên phải Chrome -> Chọn **"Thêm vào màn hình chính"** (hoặc **"Cài đặt ứng dụng"**).
   - Biểu tượng **LiveSub Studio** sẽ xuất hiện trên màn hình điện thoại. Khi mở lên, app sẽ chạy ở chế độ **Toàn màn hình (Standalone)** độc lập không có thanh điều hướng trình duyệt.

---

## 🛠️ 3. Cách 2: Tải Hoặc Tự Build File Cài Đặt Native APK

### 📥 Tải File APK Sẵn Dùng (Khuyên dùng)
Bạn có thể tải ngay file cài đặt APK release siêu gọn nhẹ (~11 MB) được build sẵn:
* 📱 **[Tải LiveSub-Studio.apk (Release v1.0.5)](https://github.com/khang2309/LiveSub_VoiceDub_Kyouma/releases/download/v1.0.5/LiveSub-Studio.apk)** *(~11.07 MB - Đã ký sẵn, cài đặt trực tiếp trên Android 7.0+)*

Sau khi cài đặt APK trên điện thoại:
1. Mở app **LiveSub Studio**.
2. Nhấn vào nút **"Máy chủ"** trên thanh tiêu đề góc trên bên phải.
3. Nhập IP máy tính LiveSub của bạn (VD: `http://192.168.1.15:3000`).

---

### 💻 Tự Build APK Bằng Dòng Lệnh (Dành Cho Developer)
Nếu bạn muốn tự biên dịch file `.apk` từ mã nguồn:

#### Yêu cầu môi trường:
- Đã cài đặt **Android Studio** cùng **Android SDK** (API 24+) và **Android NDK**.
- Đã cài đặt Rust với target kiến trúc Android:
  ```powershell
  rustup target add aarch64-linux-android
  ```

#### Các bước Build APK:
1. **Build qua dòng lệnh Tauri CLI**:
   ```powershell
   npx @tauri-apps/cli android build --apk --target aarch64
   ```
   File APK hoàn tất sẽ nằm tại:
   `src-tauri/gen/android/app/build/outputs/apk/universal/release/app-universal-release.apk` (~11 MB).

2. **Hoặc mở bằng Android Studio**:
   - Mở thư mục `src-tauri/gen/android` trực tiếp bằng **Android Studio**.
   - Chọn menu **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.

---

## 🌐 4. Kết Nối Từ Xa Ngoài Mạng Wi-Fi (Dùng 4G/5G Hoặc Khi Đi Ra Ngoài)

Nếu bạn muốn dùng điện thoại ngoài đường (qua 4G/5G) kết nối về PC ở nhà để xem phim/nghe thuyết minh:

### Lựa chọn A: Dùng Tailscale (Miễn phí, Bảo mật cao)
1. Cài đặt [Tailscale](https://tailscale.com/) trên cả PC và điện thoại Android.
2. Đăng nhập cùng một tài khoản.
3. PC sẽ có một IP Tailscale cố định (dạng `100.x.y.z`).
4. Trên điện thoại Android, truy cập `http://100.x.y.z:3000` (hoặc nhập vào mục "Máy chủ" trong App).

### Lựa chọn B: Dùng Cloudflare Tunnel
1. Cài đặt `cloudflared` trên PC và chạy lệnh:
   ```powershell
   cloudflared tunnel --url http://localhost:3000
   ```
2. Cloudflare sẽ cấp cho bạn một đường dẫn HTTPS miễn phí (ví dụ: `https://ten-ngau-nhien.trycloudflare.com`).
3. Mở đường dẫn này trên điện thoại ở bất kỳ đâu có mạng internet!
