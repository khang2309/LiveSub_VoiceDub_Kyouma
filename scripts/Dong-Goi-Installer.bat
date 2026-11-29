@echo off
setlocal
cd /d "%~dp0.."
title Dong Goi LiveSub Studio Native Rust Installer
color 0A

echo ========================================================
echo       DONG GOI CAI DAT LIVESUB STUDIO (NATIVE RUST)
echo   Tao file setup.exe 1-Click (100%% Rust - Slint GUI)
echo ========================================================
echo.

echo [1/3] Biên dịch LiveSub Desktop Native Rust (--release)...
cargo build --release --manifest-path rust\Cargo.toml -p livesub-desktop
if errorlevel 1 (
    echo [LOI] Biên dịch LiveSub Desktop thất bại!
    pause
    exit /b 1
)

echo.
echo [2/3] Cập nhật file thực thi LiveSub-Desktop.exe...
copy /y "rust\target\release\livesub-desktop.exe" "LiveSub-Desktop.exe" >nul

echo.
echo [3/3] Đóng gói bộ cài đặt setup.exe bằng NSIS...
set "MAKENSIS=%LOCALAPPDATA%\tauri\NSIS-3.13\makensis.exe"
if not exist "%MAKENSIS%" (
    set "MAKENSIS=%LOCALAPPDATA%\tauri\NSIS\makensis.exe"
)

"%MAKENSIS%" "scripts\installer.nsi"
if errorlevel 1 (
    echo [LOI] Quá trình đóng gói NSIS gặp lỗi!
    pause
    exit /b 1
)

echo.
echo ========================================================
echo [THANH CONG] File cài đặt mới đã sẵn sàng:
echo - C:\dich\setup.exe
echo - C:\dich\LiveSub-Desktop.exe
echo ========================================================
echo.
pause
