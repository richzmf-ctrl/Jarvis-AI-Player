# Installing JARVIS with Signulous (no macOS)

## 1. Get the IPA
- **Releases → v0.1.0** → `JARVIS-Minecraft-SMP-Studio-V0.1.0.ipa` (built by GitHub Actions on macOS with Xcode 16).
- Or **Actions → Build JARVIS IPA → latest run → Artifacts → JARVIS-V0.1.0** (zip containing the IPA).
- `SHA256.txt` next to it lets you verify the download.

The IPA is a real compiled app: `Payload/JARVIS.app` with an arm64 executable, bundle id `com.jarvis.smpstudio.app`,
iOS 17.0+. It is **unsigned** — Signulous re-signs it with your certificate.

## 2. Sign & install
1. Open Signulous, go to the app upload/import section and choose the IPA (Files app → Downloads).
2. Sign with your registered device certificate and install.
3. Settings › General › VPN & Device Management: trust the profile if iOS asks.
4. Open **J.A.R.V.I.S.** Allow *Local Network* when prompted (needed to reach servers on your Wi-Fi).

If Signulous changes the bundle id, that's fine; app data is local to the installed copy.

## 3. First run
1. **More › Settings**: enter your Minecraft username (AI players treat you as their owner).
2. **SMP Servers › +**: add a Java 1.21.4 server you administer with `online-mode=false` (protect it with a whitelist).
   Tip: Paper 1.21.4 on a PC/Raspberry Pi/VPS. Use *Generate package* to get `server.properties`, whitelist with AI UUIDs, Geyser config, etc.
3. **AI Players › + › Randomize** (or create one), then **Join now**.
4. Watch them in **More › Live POV Monitor**; talk to them in Minecraft chat: `Ava follow me`, `everyone explore`, `Ava mine`, `Ava status`, `Ava set base here`, `Ava leave`.
5. Recordings land in **YouTube Studio › Recording Library** → *Auto-edit* → episode with video, thumbnail, titles, chapters, captions → Save to Photos / share to YouTube.

## Build it yourself
Fork the repo → Actions run automatically on push (or *Run workflow*). With a Mac: `brew install xcodegen && xcodegen generate && open JARVIS.xcodeproj`.

## EULA note
The CI integration test downloads the official Minecraft 1.21.4 server from Mojang and runs it briefly with
`eula=true`. By running the workflow you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). No Mojang files are shipped in the app.
