@echo off
chcp 65001 >nul
title LiveSub AI Backend Server (Port 3000)

echo ======================================================================
echo          LIVESUB STUDIO - AI BACKEND SERVER (LOCAL/LAN)
echo ======================================================================
echo.

cd /d "%~dp0.."

if exist "livesub.exe" (
    echo [INFO] Phát hiện livesub.exe. Đang khởi chạy máy chủ...
    echo [INFO] Máy chủ đang lắng nghe tại: http://localhost:3000
    echo [INFO] Trong mạng LAN: Sử dụng địa chỉ IP máy tính cổng 3000
    echo [INFO] Bấm Ctrl+C để dừng máy chủ.
    echo.
    livesub.exe
) else (
    echo [WARN] Không tìm thấy livesub.exe. Tiến hành chạy bằng Cargo Rust...
    cargo run --manifest-path rust/livesub-app/Cargo.toml --release
)

pause
