# Jarvis AI Player: ZMF Director 0.4.1 + ZMF Companion

**The iPhone does the recording.** The PC only streams its screen and sound live. The iPhone encodes the video
with its own hardware encoder, keeps the MP4 on the phone, and saves it to Photos for CapCut. Through **Tailscale** it works anywhere.

| Part | Runs on | What it does |
|---|---|---|
| **ZMF Director** (`ios/`) | iPhone | Companion app for the ZMF Omniverse AI 0.4.0 "Real Players" mod: globe, live cameras, 3D builds, **Autopilot**. Records live from the PC or any Minecraft camera. |
| **ZMF Companion** (`companion/`) | Windows PC | Streams the screen (JPEG frames) and PC sound (PCM) to the iPhone. It doesn't record or store anything. |

```
PC (ZMF Companion :8766) ──live screen + sound──Tailscale──► iPhone: H.264 encode → MP4 → Photos → CapCut
```

## Downloads (direct links, from GitHub Releases)
- iPhone: `ZMF-Director-0.4.1.ipa` under the **director-v0.4.1** release. Sideload it with Signulous.
- PC: `ZMF-Companion-Windows.zip` under the **companion-v0.4.1** release. Unzip it and run `ZMF-Companion.exe` (ffmpeg is included).

## Set up (once)
1. Install **Tailscale** on the PC and iPhone and sign in to the same account on both.
2. Run `ZMF-Companion.exe`. A QR code appears (also at `http://localhost:8766/pair`).
3. Scan it with the iPhone **Camera** and tap the link. The app fills in the address and key.

## Record
- **PC screen:** tap ⏺ on the globe (or **Record my PC** on Connect). Choose the picture quality (Data saver, Standard or Sharp)
  and the sound (PC sound, My mic or None), then tap the red button. Tap again to stop. With **Save to Photos when I stop** on,
  the video goes straight into Photos. Tap **Open CapCut**.
- **Minecraft camera:** on a camera, **Record › Record live on iPhone** (or **Record** in the camera grid).
  **Clip from earlier** still turns the mod's frame history into a video.
- Recordings also stay in **Files › On My iPhone › ZMF Director › Recordings**.
- Keep the app open while recording. If you leave the app, the recording stops and is saved.

## Autopilot
Tap the steering wheel. Set a goal (for example "get diamonds"), add rules in plain English
("don't take Sovereign form", "never attack Rook", "stay within 200 blocks"), then switch it on.
The plan shows live: each step it has finished, the one it's on, and what's still ahead.
On a camera, AI players with real bodies have a **Give a goal** menu.

## Minecraft mod connection
Enter the PC's Tailscale name or 100.x address, port 8765, and the access key from Minecraft chat. Press **F3+P** in Minecraft so the game keeps running when its window loses focus,
and turn on **Director mode** (or press **F8**).

## Companion API (port 8766, header `X-ZMF-Key`)
`GET /api/ping` · `GET /api/live/status` · `GET /api/live/stream?preset=datasaver|standard|sharp&audio=0|1`
(binary packets: kind byte `I`/`V`/`A`, uint32 length, uint64 PC time ms, payload: JSON, JPEG, or PCM s16le 48 kHz stereo) ·
`GET /api/live/snapshot` · `GET /api/live/devices` · `POST /api/live/settings` · `GET /pair` (PC only)

## Build
Both are built by GitHub Actions on every push. The builds publish to the Releases above.
- Companion locally: `cd companion && GOOS=windows GOARCH=amd64 go build -o ZMF-Companion.exe .`, then put `ffmpeg.exe` next to it.
- iOS locally: `cd ios && xcodegen generate`, then open `ZMFDirector.xcodeproj`.
