# Jarvis AI Player: ZMF Director 0.4.0 + ZMF Companion

There are two parts:

| Part | Runs on | What it does |
|---|---|---|
| **ZMF Director** (`ios/`) | iPhone | Companion app for the ZMF Omniverse AI Minecraft mod (globe, live AI-player cameras, 3D builds). New in 0.4.0: **PC Recorder**. |
| **ZMF Companion** (`companion/`) | Windows PC | Small program that records the PC screen (with sound) when you tap Record on the iPhone, then sends the MP4 to the phone. |

Through **Tailscale** it works from anywhere: home Wi-Fi, mobile data, or someone else's Wi-Fi.

```
iPhone (ZMF Director) ──Tailscale──► PC (ZMF Companion :8766) ──ffmpeg──► Videos\ZMF Recordings\*.mp4
        ▲                                                                         │
        └──────────── download ◄──────────────────────────────────────────────────┘
        └─► Photos ─► CapCut
```

## Get the files
Both are built by GitHub Actions in this repo. Open the **Actions** tab, then download the artifacts from the latest successful runs:

- **Build ZMF Director IPA** → `ZMF-Director-IPA` → unzip → `ZMF-Director-0.4.0.ipa` → sideload with Signulous.
- **Build ZMF Companion (Windows)** → `ZMF-Companion-Windows` → unzip anywhere on the PC (ffmpeg is included).

If a run isn't there, open the workflow and click **Run workflow**.

## Set up (once)
1. Install **Tailscale** on the PC and the iPhone and sign in to the same account on both.
2. On the PC, run `ZMF-Companion.exe`. A page with a QR code opens (or go to `http://localhost:8766/pair`).
3. Point the iPhone **Camera** at the QR code and tap the link. ZMF Director opens with the address and key filled in.

## Record → Photos → CapCut
1. In ZMF Director, open **PC Recorder**. That's the ⏺ button on the globe, or **Open PC Recorder** on the Connect screen
   (you can use it without Minecraft).
2. **Peek** shows what the PC is capturing. Tap the red button to start and tap again to stop.
3. With **Save to Photos when I stop** on, the finished MP4 downloads into Photos by itself.
   Otherwise tap **Save to Photos** on a recording.
4. Tap **Open CapCut**. The video is at the top of Recents.

The mod's frame-by-frame recordings (camera ▸ Record) also have an **Open CapCut** button now.

## Recorder details
- Full-frame-rate H.264 MP4 (30 or 60 fps, up to 1080p). It uses the NVIDIA, Intel or AMD encoder when there is one; otherwise the CPU (x264).
- Records to MKV while running and converts it to MP4 when you stop. If the PC crashes, the recording is recovered the next time ZMF Companion starts.
- Game sound needs Stereo Mix or VB-CABLE on Windows. See `companion/README-PC.txt`.
- The PC stays awake while recording. Recordings stop by themselves after 3 hours (`maxMinutes`) and are deleted after 14 days (`keepDays`).
- If the mod's `director.json` is found, ZMF Companion uses the same access key, so the app needs only one key.
- Settings are in `companion.json` next to the program.

### Companion API (port 8766, header `X-ZMF-Key` or `?key=`)
`GET /api/ping` · `GET /api/rec/status` · `POST /api/rec/start {title,quality,fps,audio}` · `POST /api/rec/stop` ·
`GET /api/rec/list` · `GET /api/rec/file?id=` (Range supported) · `GET /api/rec/thumb?id=` · `GET /api/rec/snapshot` ·
`GET /api/rec/devices` · `POST /api/rec/settings` · `POST /api/rec/rename` · `POST /api/rec/delete` · `GET /pair` (PC only)

## Minecraft mod connection (unchanged)
Enter the PC's Tailscale name or 100.x address, port 8765, and the access key from Minecraft chat. Press **F3+P** in Minecraft so the game doesn't pause when its window loses focus,
and turn on **Director mode** (or press **F8**).

## Build locally
- Companion: `cd companion && GOOS=windows GOARCH=amd64 go build -o ZMF-Companion.exe .`, then put `ffmpeg.exe` next to it.
- iOS: `cd ios && xcodegen generate`, then open `ZMFDirector.xcodeproj`.
