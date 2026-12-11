!macro NSIS_HOOK_PREINSTALL
  ; Stop the old engine and remove stale model/config data before copying.
  nsExec::ExecToLog 'taskkill /F /IM "LiveSub Studio.exe"'
  RMDir /r "$LOCALAPPDATA\LiveSub Studio"
!macroend
