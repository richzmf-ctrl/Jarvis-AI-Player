# Installing Minecraft: Marvel AI V0.1.1 — Avengers Evolved

Release page: https://github.com/richzmf-ctrl/Jarvis-AI-Player/releases/tag/marvel-ai-v0.1.1

| File | What it is |
|---|---|
| `Minecraft-Marvel-AI-V0.1.1.ipa` | iOS/iPadOS launcher. It is not signed with any developer certificate, so you sign it when you sideload. |
| `Minecraft-Marvel-AI-V0.1.1-TrollStore.tipa` | The same app with the extra JIT entitlements that TrollStore can grant. |
| `ZMF-Marvel-Runtime-V0.1.1.jar` | The Fabric mod: AI SMP, powers, LivingPlayer AI. It is already inside the IPA, and it also works on desktop Minecraft 26.4.1. |
| `Avengers-Presets-V0.1.1.zip` | Hero, power, universe presets and blueprints as JSON. These are already inside the IPA. |

You need:
- iOS/iPadOS 16 or newer.
- A Microsoft account that **owns Minecraft: Java Edition**.
- About 2 GB of free storage.

No Minecraft game files are included. The launcher downloads them from Mojang after you sign in, and account ownership is checked as normal.

## 1. Sign and install the IPA

* **SideStore / AltStore** (free Apple ID): open the `.ipa` in SideStore/AltStore. Free accounts must re-sign every 7 days.
* **Paid developer account**: re-sign with your certificate (Sideloadly, Xcode, `codesign`). You may change the bundle id `com.zmftechnologies.marvelai`.
* **TrollStore** (only on the iOS versions it supports): install the `.tipa`. JIT is then fully automatic.

## 2. JIT is requested automatically

Java needs JIT to run at a playable speed. **iOS does not let any app switch JIT on for itself.** A helper app has to attach to the game. V0.1.1 does that step for you when you tap Play:

| You have | What happens when you tap Play |
|---|---|
| TrollStore (`.tipa`) | JIT is enabled automatically, with nothing to do. |
| **StikDebug** (iOS 17.4 and later, including iOS 26) | The launcher opens StikDebug with the game's process id. StikDebug attaches, and the game starts by itself within a few seconds. Import StikDebug's pairing file **once**, and keep its connection on. |
| SideStore with JIT support | The launcher asks SideStore to enable JIT for the game's process. |
| None of these | The launcher explains which helper to install. It never pretends that JIT is on. |

If the helper shows an error, open it once and check its pairing file and VPN/connection. Then tap **Ask again** in the launcher. Without JIT the game is very slow or does not start.

## 3. One-tap setup

1. Open **Minecraft: Marvel AI** and sign in with Microsoft (Accounts).
2. Open the **Marvel AI** dashboard and tap **Set up Marvel AI (one tap)**. It does the following:
   - Installs the Fabric loader profile for **Minecraft 26.4.1** (from meta.fabricmc.net).
   - Creates a **Marvel AI** profile with its own game folder, so your other profiles and worlds are untouched.
   - Downloads **Fabric API** for 26.4.1 from Modrinth.
   - Copies the ZMF Marvel Runtime into that profile's `mods` folder.
3. Press Play.

### "Failed to download 26.4.1.jar: A TLS error…"

V0.1.1 retries a failed secure download with back-off. If Mojang's server still cannot be reached securely from your network, the launcher tries the BMCLAPI mirror. A file from the mirror is **kept only if its SHA-1 matches the hash in Mojang's official manifest**; otherwise it is discarded. You can switch this off in Settings → General → "Mirror fallback (verified)". If every attempt fails, check the date and time on the device, any VPN or content filter, and Wi-Fi.

## 4. Playing

| Key / control | Action |
|---|---|
| **M** | Marvel menu: Continue Universe, Create AI SMP, My Universes, Character Creator, AI Players, Hero Presets, Power Command Center, Sacrifice Chamber, XP Reactor, Character Collection, RealitySKIN, AI Controller, Cinematic Observer, Universe History, Multiplayer, Settings, and BECOME GOD EMPEROR DOOM (it asks for confirmation). |
| **R** | Power wheel (pick the selected power) |
| **V** | Use the selected power |
| **K** / `@ai …` | Prompt the LivingPlayer AI that drives *your* player, for example `@ai ascend` or `@ai get me a stone pickaxe` |
| **N** / **J** | Change the AI control mode / emergency stop |
| Chat | Talk to the AI players: `Thor, follow me`, `Hulk, gather wood`, `everyone status`, `stop` |

On iPhone, the AI players' chat lines are also **spoken aloud** with the device's built-in voices (AVSpeechSynthesizer). This happens on the device, with no internet or subscription.

iOS suspends apps in the background. The game, the AI players and the speech all stop while the app is not in the foreground, and nothing continues while it is suspended.

## Desktop use

The jar runs on desktop Minecraft Java 26.4.1 with Fabric loader 0.20.1+ and Fabric API 0.169.5+26.4.1. Put it in `.minecraft/mods`.
