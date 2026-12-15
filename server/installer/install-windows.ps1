<#
ZMF One Block Earth - server installer for Windows 10/11 (Minecraft Java Edition 26.4).

Downloads the OFFICIAL Minecraft server from Mojang (it is never bundled), verifies its SHA-1,
asks you to accept the Minecraft EULA, writes a void-world server.properties and installs the
ZMF One Block Earth datapack. It does not install Java, change the firewall, or set up
automatic restarts.

  powershell -ExecutionPolicy Bypass -File install-windows.ps1 [-Dir .\zmf-oneblock-earth]
      [-Port 25565] [-Memory 4G] [-AcceptEula] [-OfflineLanTest]
#>
param(
  [string]$Dir = ".\zmf-oneblock-earth",
  [int]$Port = 25565,
  [string]$Memory = "4G",
  [switch]$AcceptEula,
  [switch]$OfflineLanTest,
  [string]$Java = "java"
)
$ErrorActionPreference = "Stop"
$McVersion = "26.4"
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
function Say($m) { Write-Host "[ZMF] $m" -ForegroundColor Yellow }
function Die($m) { Write-Host "[ZMF] $m" -ForegroundColor Red; exit 1 }

# 1. Java 25 or newer.
try { $jv = & $Java -version 2>&1 | Out-String } catch { Die "Java not found. Install Java 25 or newer (https://adoptium.net) and run again." }
if ($jv -notmatch 'version "(\d+)') { Die "Could not read the Java version." }
if ([int]$Matches[1] -lt 25) { Die "Java $($Matches[1]) found; Minecraft $McVersion needs Java 25 or newer." }

# 2. Minecraft EULA.
if (-not $AcceptEula) {
  Write-Host "Running a Minecraft server requires accepting the Minecraft End User License Agreement:"
  Write-Host "  https://aka.ms/MinecraftEULA"
  $ans = Read-Host "Do you accept the Minecraft EULA? [y/N]"
  if ($ans -notmatch '^(y|yes)$') { Die "EULA not accepted - nothing installed." }
}

New-Item -ItemType Directory -Force -Path $Dir | Out-Null
Set-Location $Dir

# 3. Official server jar from Mojang's launcher manifest, verified by SHA-1.
Say "Looking up Minecraft $McVersion in Mojang's version manifest..."
$manifest = Invoke-RestMethod "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
$entry = $manifest.versions | Where-Object { $_.id -eq $McVersion } | Select-Object -First 1
if (-not $entry) { Die "Minecraft $McVersion is not in Mojang's manifest." }
$meta = Invoke-RestMethod $entry.url
$server = $meta.downloads.server
$needs = -not (Test-Path server.jar) -or ((Get-FileHash server.jar -Algorithm SHA1).Hash.ToLower() -ne $server.sha1)
if ($needs) { Say "Downloading the official server jar..."; Invoke-WebRequest $server.url -OutFile server.jar.part; Move-Item -Force server.jar.part server.jar }
if ((Get-FileHash server.jar -Algorithm SHA1).Hash.ToLower() -ne $server.sha1) { Die "SHA-1 check failed for server.jar" }
Set-Content -Path eula.txt -Value "eula=true" -Encoding ascii

# 4. server.properties (kept if it already exists).
if (-not (Test-Path server.properties)) {
  $online = "true"; $ip = ""
  if ($OfflineLanTest) { $online = "false"; $ip = "127.0.0.1"; Say "TEST MODE: offline, loopback only. Never use this for a real server." }
  @(
    "motd=ZMF One Block Earth (Minecraft $McVersion)",
    "online-mode=$online",
    "server-ip=$ip",
    "server-port=$Port",
    'level-type=minecraft\:flat',
    'generator-settings={"layers"\:[{"block"\:"minecraft\:air","height"\:1}],"biome"\:"minecraft\:the_void"}',
    "spawn-protection=0",
    "white-list=true",
    "enforce-whitelist=true",
    "max-players=32",
    "difficulty=normal",
    "view-distance=8",
    "simulation-distance=6"
  ) | Set-Content -Path server.properties -Encoding ascii
} else { Say "Keeping your existing server.properties." }

# 5. Datapack (back up the world before replacing an older ZMF datapack).
$src = Join-Path $Here "datapack\zmf_one_block_earth"
if (-not (Test-Path $src)) { $src = Join-Path $Here "..\dist\datapack\zmf_one_block_earth" }
if (-not (Test-Path $src)) { Die "ZMF datapack not found next to the installer." }
$dst = "world\datapacks\zmf_one_block_earth"
if (Test-Path $dst) {
  New-Item -ItemType Directory -Force -Path backups | Out-Null
  $b = "backups\world-$(Get-Date -Format yyyyMMdd-HHmmss).zip"
  Say "Backing up the world to $b before updating the datapack..."
  Compress-Archive -Path world -DestinationPath $b
  Remove-Item -Recurse -Force $dst
}
New-Item -ItemType Directory -Force -Path "world\datapacks" | Out-Null
Copy-Item -Recurse $src "world\datapacks\"
$rp = Join-Path $Here "resourcepack"
if (Test-Path $rp) { New-Item -ItemType Directory -Force -Path resourcepack | Out-Null; Copy-Item -Recurse -Force (Join-Path $rp "*") resourcepack }

"@echo off`r`ncd /d %~dp0`r`n`"$Java`" -Xmx$Memory -jar server.jar nogui`r`npause" | Set-Content -Path start.cmd -Encoding ascii
Say "Installed in $(Get-Location)"
Write-Host @"

Next steps
  1. Start the server:            start.cmd
  2. Allow each player (the five AI accounts and your own) in the server console:
       whitelist add <MinecraftName>
  3. In ZMF MindCraft, add this server with this PC's address and port $Port, and confirm that
     you own it and allow AI players on it. Windows may ask to allow Java through the firewall.
  4. Optional: give players the resource pack in resourcepack\ (coin icons).
The server does not restart itself and is not kept awake by the app.
"@
