# Installing Minecraft: Marvel AI V0.1.0

Release page: https://github.com/richzmf-ctrl/Jarvis-AI-Player/releases/tag/marvel-ai-v0.1.0

| File | What it is |
|---|---|
| `Minecraft-Avengers-AI-V0.1.0.ipa` | iOS/iPadOS launcher, not signed with any developer certificate. Must be signed when sideloading. |
| `Minecraft-Avengers-AI-V0.1.0-TrollStore.tipa` | Same app with the extra JIT entitlements TrollStore can grant. |
| `ZMF-LivingPlayer-AI-V0.1.0.jar` | The AI as a Fabric mod (already inside the IPA; also usable on desktop Minecraft 26.4). |
| `Avengers-Presets-V0.1.0.zip` | Hero presets and blueprints as JSON (already inside the IPA). |

Requirements: iOS/iPadOS 16 or newer (target device iPhone 16 Pro), a Microsoft
account that **owns Minecraft: Java Edition**, ~2 GB free storage. No Minecraft game files are
included in the IPA: the launcher downloads them from Mojang after you sign in.

## 1. Sign and install the IPA

Apple only runs apps signed for your device. Pick one supported method:

* **AltStore / SideStore** (free Apple ID): open the `.ipa` in AltStore/SideStore and install.
  Free accounts re-sign every 7 days. SideStore can also enable JIT on device.
* **Paid Apple Developer account**: re-sign with your certificate and a provisioning
  profile for an App ID of your own (e.g. with Sideloadly, `codesign`, or Xcode's
  "Re-sign"), then install. The bundle id `com.zmftechnologies.marvelai` may be changed.
* **TrollStore** (only on iOS versions TrollStore supports): install the `.tipa`.
  JIT is then available without a computer.

The app uses the entitlements in `launcher-ios/entitlements*.xml` (increased memory limit,
JIT-related). A free account cannot grant `increased-memory-limit`; the game still runs but
with less memory.

## 2. Enable JIT

Java needs JIT to run at a playable speed. iOS does not allow it by default:

* TrollStore: enabled automatically.
* iOS 17.4+ with SideStore: use SideStore's "Enable JIT", or StikDebug / a similar tool,
  each time the app is launched.
* Older iOS with AltStore: AltServer "Enable JIT" from a computer on the same network.

Without JIT the launcher shows a warning; the game is very slow or will not start.

## 3. First launch

1. Open **Minecraft: Marvel AI** and sign in with Microsoft (Accounts).
2. In **Profiles** create a Fabric profile for **Minecraft 26.4** (Fabric loader 0.20.1+).
3. Install **Fabric API** for 26.4 into that profile: Marvel AI dashboard -> Mod Manager ->
   "Download Fabric API" (fetches from Modrinth), or the launcher's own mod installer.
4. Press Play. At launch the launcher copies `ZMF-LivingPlayer-AI-V0.1.0.jar` into the
   profile's `mods` folder (Fabric profiles only).

## 4. Using the AI in game

* Open the **Marvel AI** dashboard from the launcher's side menu, or from the in-game menu.
* Chat `@ai get me a stone pickaxe`, `/zmf become iron man`, or press **K** to type a prompt.
* **N** cycles modes (Manual, AI Assistant, Shared Control, Autonomous, Cinematic Observer).
* **J** is the emergency stop. Touching the movement joystick or moving the camera takes over
  instantly; the AI resumes after 5 s without input in Shared Control.
* **H** toggles the HUD. `/zmf help` lists all commands.
* Automation is enabled in single-player worlds. On a server it only runs after you allow it
  with `/zmf permit` for that server, and only where the server's rules allow automation.

iOS suspends apps in the background. The AI (and the game) stop when the app is not in the
foreground; nothing continues while suspended.

## Desktop use of the mod

The jar works on desktop Minecraft Java 26.4 with Fabric loader 0.20.1+ and Fabric API
0.169.4+26.4. Put it into `.minecraft/mods`.
