@echo off
chcp 65001 >nul
title LiveSub AI Backend Server + HTTPS Tunnel (Cho Vercel)

echo ======================================================================
echo    LIVESUB STUDIO - AI BACKEND SERVER KÈM HTTPS TUNNEL CHO VERCEL
echo ======================================================================
echo.
echo Khi mở web trên Vercel (https://xxx.vercel.app), trình duyệt yêu cầu
echo địa chỉ máy chủ backend phải có HTTPS.
echo Script này sẽ chạy LiveSub Backend (Port 3000) và mở đường hầm HTTPS miễn phí.
echo.

cd /d "%~dp0.."

:: 1. Khởi chạy LiveSub Backend Server ngầm ở một cửa sổ mới
echo [1/2] Đang khởi động LiveSub Engine Backend...
if exist "livesub.exe" (
    start "LiveSub Engine Backend (Port 3000)" cmd /k "chcp 65001 >nul & livesub.exe"
) else (
    start "LiveSub Engine Backend (Port 3000)" cmd /k "chcp 65001 >nul & cargo run --manifest-path rust/livesub-app/Cargo.toml --release"
)

:: Chờ 3 giây để server backend sẵn sàng
timeout /t 3 /nobreak >nul

:: 2. Khởi tạo HTTPS Tunnel
echo [2/2] Đang tạo đường hầm HTTPS công khai...
echo.
echo ======================================================================
echo   HƯỚNG DẪN KẾT NỐI VỚI VERCEL:
echo   1. Copy đường dẫn https://... hiển thị bên dưới.
echo   2. Mở trang web LiveSub trên Vercel của bạn.
echo   3. Bấm nút [Máy chủ] ở góc trên bên phải.
echo   4. Dán link https://... vào và bấm OK!
echo ======================================================================
echo.

:: Kiểm tra nếu có cloudflared thì ưu tiên dùng cloudflared, nếu không thì dùng npx localtunnel
where cloudflared >nul 2>nul
if %ERRORLEVEL% equ 0 (
    echo [INFO] Sử dụng Cloudflare Tunnel:
    cloudflared tunnel --url http://localhost:3000
) else (
    echo [INFO] Sử dụng Localtunnel (HTTPS):
    npx --yes localtunnel --port 3000
)

pause
