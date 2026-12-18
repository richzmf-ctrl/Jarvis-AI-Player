; Minecraft: Marvel AI — Windows installer (per-user, no administrator rights).
; Build: makensis /DSTAGE=<app-image folder> /DVERSION=0.1.1 /DOUTFILE=<Setup.exe> setup.nsi
Unicode true
!include "MUI2.nsh"
!include "FileFunc.nsh"

!ifndef VERSION
  !define VERSION "0.1.1"
!endif
!ifndef STAGE
  !error "Pass /DSTAGE=<folder containing app\, mods\, runtime\ and Minecraft Marvel AI.exe>"
!endif
!ifndef OUTFILE
  !define OUTFILE "Minecraft-Marvel-AI-V${VERSION}-Windows-x64-Setup.exe"
!endif
!define APPNAME "Minecraft Marvel AI"
!define PRODUCT "Minecraft: Marvel AI"
!define UNINSTKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\ZMFMarvelAI"

Name "${PRODUCT} ${VERSION}"
OutFile "${OUTFILE}"
InstallDir "$LOCALAPPDATA\Programs\${APPNAME}"
InstallDirRegKey HKCU "Software\ZMF Technologies\Marvel AI" "InstallDir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
BrandingText "ZMF Technologies"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "${PRODUCT}"
VIAddVersionKey "CompanyName" "ZMF Technologies"
VIAddVersionKey "FileDescription" "${PRODUCT} Setup"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "LegalCopyright" "ZMF Technologies. Minecraft is a trademark of Mojang AB; not affiliated."

!define MUI_ICON "..\branding\marvel-ai.ico"
!define MUI_UNICON "..\branding\marvel-ai.ico"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "${PRODUCT} ${VERSION}"
!define MUI_WELCOMEPAGE_TEXT "Setup will install the Minecraft: Marvel AI launcher for your Windows account.$\r$\n$\r$\nYou need your own Minecraft: Java Edition account and the official Minecraft Launcher. Minecraft itself is downloaded by the official launcher after you sign in with Microsoft; it is not included here.$\r$\n$\r$\nNo administrator rights are needed."
!define MUI_FINISHPAGE_RUN "$INSTDIR\${APPNAME}.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Start ${PRODUCT}"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_LICENSE "${STAGE}\LICENSE"
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"

Section "Install"
  SetOutPath "$INSTDIR"
  ; Replace program files only; user data (%APPDATA%\ZMF Marvel AI, worlds, characters) lives elsewhere and is kept.
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\mods"
  RMDir /r "$INSTDIR\runtime"
  File /r "${STAGE}\*.*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\${PRODUCT}"
  CreateShortcut "$SMPROGRAMS\${PRODUCT}\${PRODUCT}.lnk" "$INSTDIR\${APPNAME}.exe" "" "$INSTDIR\branding\marvel-ai.ico"
  CreateShortcut "$SMPROGRAMS\${PRODUCT}\Uninstall ${PRODUCT}.lnk" "$INSTDIR\Uninstall.exe"
  CreateShortcut "$DESKTOP\${PRODUCT}.lnk" "$INSTDIR\${APPNAME}.exe" "" "$INSTDIR\branding\marvel-ai.ico"
  WriteRegStr HKCU "Software\ZMF Technologies\Marvel AI" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "${UNINSTKEY}" "DisplayName" "${PRODUCT}"
  WriteRegStr HKCU "${UNINSTKEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNINSTKEY}" "Publisher" "ZMF Technologies"
  WriteRegStr HKCU "${UNINSTKEY}" "DisplayIcon" "$INSTDIR\branding\marvel-ai.ico"
  WriteRegStr HKCU "${UNINSTKEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UNINSTKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKCU "${UNINSTKEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNINSTKEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UNINSTKEY}" "EstimatedSize" $0
SectionEnd

Section "Uninstall"
  Delete "$DESKTOP\${PRODUCT}.lnk"
  RMDir /r "$SMPROGRAMS\${PRODUCT}"
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\mods"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\branding"
  RMDir /r "$INSTDIR\docs"
  Delete "$INSTDIR\${APPNAME}.exe"
  Delete "$INSTDIR\*.md"
  Delete "$INSTDIR\LICENSE"
  Delete "$INSTDIR\SHA256SUMS.txt"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "${UNINSTKEY}"
  DeleteRegKey HKCU "Software\ZMF Technologies\Marvel AI"
  MessageBox MB_OK "${PRODUCT} was removed.$\r$\n$\r$\nYour worlds, characters and settings were kept in %APPDATA%\ZMF Marvel AI. Delete that folder yourself if you no longer need them. The Marvel AI profile in the official Minecraft Launcher can be removed from its Installations tab."
SectionEnd
