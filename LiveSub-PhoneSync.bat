@echo off
chcp 65001 >nul
title LiveSub - PhoneSync (Dong Bo Dien Thoai 1-Cham)
color 0b

echo ===============================================================================
echo            🎬 LIVESUB PHONESYNC - BỘ ĐỒNG BỘ ĐIỆN THOẠI 1-CHẠM
echo   (Chieu Man Hinh Do Tre Thap Nhat 30ms - Xu Ly AI OCR & Long Tieng Tren PC)
echo ===============================================================================
echo.

cd /d "%~dp0"
set "SCRCPY_DIR=%~dp0tools\scrcpy"
set "ADB=%SCRCPY_DIR%\adb.exe"
set "SCRCPY=%SCRCPY_DIR%\scrcpy.exe"

:: 1. Kiem tra va tu dong tai bo cong cu neu chua co
if not exist "%SCRCPY%" (
    echo [1/3] Dang khoi tao cong cu dong bo sieu toc Scrcpy...
    powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup_scrcpy.ps1"
    if not exist "%SCRCPY%" (
        echo [LOI] Khong the tai bo cong cu. Vui long kiem tra ket noi mang!
        pause
        exit /b 1
    )
)

echo [1/3] Bo cong cu phan cung Scrcpy & ADB: SAN SANG!
echo.

:: 2. Kiem tra ket noi thiet bi dien thoai
:CHECK_DEVICE
echo [2/3] Dang tim kiem thiet bi dien thoai Android...
"%ADB%" start-server >nul 2>&1

for /f "tokens=1,2" %%A in ('"%ADB%" devices ^| findstr /v "List of devices attached" ^| findstr /r "[a-zA-Z0-9]"') do (
    if "%%B"=="device" (
        set "DEVICE_ID=%%A"
        goto :DEVICE_FOUND
    )
    if "%%B"=="unauthorized" (
        echo.
        echo [!] DIEN THOAI DANG CHO XAC NHAN:
        echo     Vui long nhin vao man hinh dien thoai va bam "CHO PHEP GO LOI USB" (Allow USB Debugging).
        echo.
        timeout /t 3 >nul
        goto :CHECK_DEVICE
    )
)

echo.
echo ===============================================================================
echo  ⚠️  CHUA TIM THAY DIEN THOAI NOI VOI MAY TINH!
echo ===============================================================================
echo  👉 HUONG DAN KET NOI 1 LAN DUY NHAT:
echo   1. Cam cap USB ket noi dien thoai vao may tinh.
echo   2. Tren dien thoai: Vao Cai Dat ^> Thong tin dien thoai ^> Nhan 7 lan vao
echo      "So ban dung" (Build Number) de mo Che do Nha phat trien.
echo   3. Vao "Tuy chon nha phat trien" ^> Bat "Go loi USB" (USB Debugging).
echo   4. Man hinh dien thoai hien thong bao ^> Tich "Luon cho phep" ^> Bam OK.
echo ===============================================================================
echo.
set /p RETRY="Bam Enter de thu lai (hoac go 'q' de thoat): "
if /i "%RETRY%"=="q" exit /b 0
goto :CHECK_DEVICE

:DEVICE_FOUND
echo.
echo  ✅ PHAT HIEN DIEN THOAI: %DEVICE_ID%
echo.
echo ===============================================================================
echo  CHON CHE DO KET NOI:
echo    [1] Cap USB - Do tre cuc thap 30ms, 60fps (KHUYEN DUNG KHI XEM PHIM / ANIME)
echo    [2] Khong Day Wi-Fi - Tu do khong vuong vieng cap sac
echo ===============================================================================
set /p MODE="Nhap lua chon (1 hoac 2) [Mac dinh: 1]: "
if "%MODE%"=="" set MODE=1

if "%MODE%"=="2" (
    echo.
    echo Dang thiet lap che do khong day qua Wi-Fi (cong 5555)...
    "%ADB%" -s %DEVICE_ID% tcpip 5555
    echo.
    set /p PHONE_IP="Nhap dia chi IP Wi-Fi cua dien thoai (VD: 192.168.1.5): "
    if not "%PHONE_IP%"=="" (
        "%ADB%" connect %PHONE_IP%:5555
        set "DEVICE_TARGET=%PHONE_IP%:5555"
    ) else (
        set "DEVICE_TARGET=%DEVICE_ID%"
    )
) else (
    set "DEVICE_TARGET=%DEVICE_ID%"
)

:: 3. Khoi dong LiveSub Studio tren PC neu chua mo
tasklist /fi "imagename eq livesub.exe" 2>nul | find /i "livesub.exe" >nul
if errorlevel 1 (
    tasklist /fi "imagename eq LiveSub-Desktop.exe" 2>nul | find /i "LiveSub-Desktop.exe" >nul
    if errorlevel 1 (
        echo.
        echo [3/3] Dang khoi dong LiveSub Studio tren PC...
        if exist "%~dp0livesub.exe" (
            start "" "%~dp0livesub.exe"
        ) else if exist "%LOCALAPPDATA%\LiveSub Studio\livesub.exe" (
            start "" "%LOCALAPPDATA%\LiveSub Studio\livesub.exe"
        )
    )
)

echo.
echo ===============================================================================
echo  🚀 DANG KICH HOAT CHIẾU MÀN HÌNH SIÊU TỐC...
echo  👉 Cua so "LiveSub - Man Hinh Dien Thoai" se xuat hien ngay bay gio.
echo  👉 Tren LiveSub Studio: Bam "Man Hinh / Tab Phim" ^> Chon cua so dien thoai nay!
echo ===============================================================================
echo.

start "" "%SCRCPY%" -s %DEVICE_TARGET% --window-title="LiveSub - Man Hinh Dien Thoai" --max-size=1280 --video-bit-rate=8M --max-fps=60 --stay-awake --power-off-on-close=false

echo Hoan tat! Ban co the de cua so nay chay an trong khi xem phim.
timeout /t 5 >nul
exit /b 0
