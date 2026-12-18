# Installation — Minecraft: Marvel AI V0.1.1 (Windows 10/11, 64-bit)

## What you need
- A Microsoft account that owns **Minecraft: Java Edition**.
- The **official Minecraft Launcher** (from minecraft.net or the Microsoft Store). Open it once and sign in.
- About 1 GB of free disk space: roughly 300 MB for this app and its Java runtime, plus Minecraft 26.4, which the official launcher downloads.
- No administrator rights are needed.

## Install (Setup.exe)
1. Download `Minecraft-Marvel-AI-V0.1.1-Windows-x64-Setup.exe` from the project's GitHub Releases (or the Actions run artifacts) and check its SHA-256 against `SHA256SUMS.txt`.
2. Run it. The installer and the app are **not code-signed**, so Windows SmartScreen may say *"Windows protected your PC"*. Choose **More info → Run anyway** only if the checksum matches. Windows security features don't need to be turned off.
3. The app installs per-user to `%LOCALAPPDATA%\Programs\Minecraft Marvel AI` and adds Start-menu and desktop shortcuts.

## Portable version
Unzip `Minecraft-Marvel-AI-V0.1.1-Windows-x64-Portable.zip` anywhere and run `Minecraft Marvel AI.exe`. The included `portable.txt` keeps all launcher data in the `data\` folder next to the exe. The Minecraft game files still come from the official launcher.

## First start
1. Open **Minecraft: Marvel AI** and press **PLAY** on Home, or create a universe in **Create AI SMP**.
2. The app:
   - adds the Fabric Loader 0.20.1 profile for Minecraft 26.4 to the official launcher (`%APPDATA%\.minecraft\versions\fabric-loader-0.20.1-26.4`). This is Fabric's own profile JSON from meta.fabricmc.net;
   - creates the launcher profile **"Minecraft: Marvel AI"** with its own game folder `%APPDATA%\ZMF Marvel AI\instances\default`, so your vanilla worlds stay untouched. A backup of `launcher_profiles.json` is kept as `launcher_profiles.json.marvel-ai-backup`;
   - copies `ZMF-Marvel-Runtime-0.1.1.jar` and Fabric API into that folder's `mods`;
   - opens the official Minecraft Launcher.
3. In the official launcher, select **Minecraft: Marvel AI** next to Play and press **Play**. Sign-in, ownership checks and the Minecraft 26.4 download all happen there.

## Manual install (without the Windows app)
For any launcher that supports Fabric, such as Prism Launcher or the official launcher with the Fabric installer:
1. Create a Minecraft **26.4** instance with **Fabric Loader 0.20.1** or newer.
2. Put `ZMF-Marvel-Runtime-V0.1.1.jar` and **Fabric API 0.169.4+26.4** into its `mods` folder.
3. Start the game. The in-game Command Center is on **K**.

## Dedicated server (optional; not tested in this release)
Fabric server for 26.4 + Fabric API + the runtime jar in `mods`. Every human player needs their own Minecraft account; AI players don't. Operators (permission level 2) can use `/marvel`.

## Uninstall
Use Windows *Installed apps* or the Start-menu uninstaller. Your worlds, characters and settings in `%APPDATA%\ZMF Marvel AI` are kept. Delete that folder yourself if you want them gone. Remove the "Minecraft: Marvel AI" profile in the official launcher's *Installations* tab.
