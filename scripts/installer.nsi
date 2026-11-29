; ============================================================================
; LiveSub Studio v1.0.5 - Modern NSIS Installer Script
; Pure Native Rust Desktop Edition (Zero React, Zero Node.js)
; ============================================================================

!include "MUI2.nsh"
!include "FileFunc.nsh"

; General Definitions
Name "LiveSub Studio"
OutFile "..\setup.exe"
InstallDir "$LOCALAPPDATA\Programs\LiveSub Studio"
InstallDirRegKey HKCU "Software\LiveSubStudio" "InstallDir"
RequestExecutionLevel user
SetCompressor /SOLID lzma

; Interface Configuration
!define MUI_ICON "..\public\icon.ico"
!define MUI_UNICON "..\public\icon.ico"
!define MUI_HEADERIMAGE
!define MUI_ABORTWARNING

; Pages
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES

; Finish Page with Run Application option
!define MUI_FINISHPAGE_RUN "$INSTDIR\LiveSub-Desktop.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Khởi chạy LiveSub Studio ngay bây giờ"
!insertmacro MUI_PAGE_FINISH

; Uninstaller Pages
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

; Languages
!insertmacro MUI_LANGUAGE "Vietnamese"
!insertmacro MUI_LANGUAGE "English"

; ============================================================================
; Installation Section
; ============================================================================
Section "MainSection" SEC01
    SetOutPath "$INSTDIR"
    SetOverwrite on

    ; 1. Copy Application Executable
    File "..\LiveSub-Desktop.exe"
    File "..\public\icon.ico"

    ; 2. Copy supporting assets if present
    SetOutPath "$INSTDIR\public"
    File /r /x *.crx /x *.zip "..\public\*.*"

    SetOutPath "$INSTDIR"

    ; 3. Create Shortcuts
    CreateDirectory "$SMPROGRAMS\LiveSub Studio"
    CreateShortcut "$SMPROGRAMS\LiveSub Studio\LiveSub Studio.lnk" "$INSTDIR\LiveSub-Desktop.exe" "" "$INSTDIR\icon.ico" 0
    CreateShortcut "$SMPROGRAMS\LiveSub Studio\Gỡ cài đặt LiveSub Studio.lnk" "$INSTDIR\uninstall.exe" "" "$INSTDIR\icon.ico" 0
    CreateShortcut "$DESKTOP\LiveSub Studio.lnk" "$INSTDIR\LiveSub-Desktop.exe" "" "$INSTDIR\icon.ico" 0

    ; 4. Write Registry Keys for Windows Add/Remove Programs
    WriteRegStr HKCU "Software\LiveSubStudio" "InstallDir" "$INSTDIR"
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "DisplayName" "LiveSub Studio v1.0.5"
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "DisplayIcon" "$INSTDIR\icon.ico"
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "DisplayVersion" "1.0.5"
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "Publisher" "LiveSub AI Studio"
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "UninstallString" '"$INSTDIR\uninstall.exe"'
    WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "NoModify" 1
    WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "NoRepair" 1

    ; Estimate installed size
    ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
    IntFmt $0 "0x%08X" $0
    WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio" "EstimatedSize" "$0"

    ; 5. Create Uninstaller
    WriteUninstaller "$INSTDIR\uninstall.exe"
SectionEnd

; ============================================================================
; Uninstallation Section
; ============================================================================
Section "Uninstall"
    ; Remove Shortcuts
    Delete "$DESKTOP\LiveSub Studio.lnk"
    Delete "$SMPROGRAMS\LiveSub Studio\LiveSub Studio.lnk"
    Delete "$SMPROGRAMS\LiveSub Studio\Gỡ cài đặt LiveSub Studio.lnk"
    RMDir "$SMPROGRAMS\LiveSub Studio"

    ; Remove Files
    Delete "$INSTDIR\LiveSub-Desktop.exe"
    Delete "$INSTDIR\icon.ico"
    Delete "$INSTDIR\uninstall.exe"
    Delete "$INSTDIR\livesub_settings.json"
    Delete "$INSTDIR\subtitles_export.srt"
    Delete "$INSTDIR\subtitles_export.txt"

    RMDir /r "$INSTDIR\public"
    RMDir "$INSTDIR"

    ; Remove Registry Keys
    DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveSubStudio"
    DeleteRegKey HKCU "Software\LiveSubStudio"
SectionEnd
