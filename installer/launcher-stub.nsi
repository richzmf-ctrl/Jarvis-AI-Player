; Minecraft: Marvel AI — application executable.
; A tiny native launcher: starts the bundled Java runtime (runtime\bin\javaw.exe) with app\marvel-ai-launcher.jar.
; Falls back to a Java 25+ found through JAVA_HOME or PATH. Runs without administrator rights.
Unicode true
!ifndef OUTFILE
  !define OUTFILE "Minecraft Marvel AI.exe"
!endif
!ifndef VERSION
  !define VERSION "0.1.1"
!endif
Name "Minecraft: Marvel AI"
OutFile "${OUTFILE}"
Icon "..\branding\marvel-ai.ico"
RequestExecutionLevel user
SilentInstall silent
AutoCloseWindow true
ShowInstDetails nevershow
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "Minecraft: Marvel AI"
VIAddVersionKey "CompanyName" "ZMF Technologies"
VIAddVersionKey "FileDescription" "Minecraft: Marvel AI Launcher"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "LegalCopyright" "ZMF Technologies. Minecraft is a trademark of Mojang AB; not affiliated."

Section
  StrCpy $0 "$EXEDIR\app\marvel-ai-launcher.jar"
  IfFileExists $0 +3
    MessageBox MB_ICONSTOP "app\marvel-ai-launcher.jar is missing. Please reinstall Minecraft: Marvel AI."
    Quit
  StrCpy $1 "$EXEDIR\runtime\bin\javaw.exe"
  IfFileExists $1 run
  ReadEnvStr $2 JAVA_HOME
  StrCmp $2 "" path
  StrCpy $1 "$2\bin\javaw.exe"
  IfFileExists $1 run
path:
  SearchPath $1 "javaw.exe"
  StrCmp $1 "" 0 run
  MessageBox MB_ICONSTOP|MB_OK "Java 25 was not found.$\r$\n$\r$\nThis copy of Minecraft: Marvel AI has no bundled Java runtime. Install a Java 25 runtime (for example Eclipse Temurin 25 from adoptium.net) or use the official Setup.exe, which includes one."
  Quit
run:
  SetOutPath "$EXEDIR"
  Exec '"$1" -Dfile.encoding=UTF-8 -jar "$0"'
SectionEnd
