ZMF COMPANION 0.4.0
Records your PC when you tap Record in ZMF Director on your iPhone. Works from anywhere through Tailscale.

FIRST TIME
1. Install Tailscale (tailscale.com/download) on this PC and on your iPhone. Sign in to the same account on both.
2. Double-click ZMF-Companion.exe.
   - If Windows SmartScreen appears: More info > Run anyway.
   - If Windows Firewall asks, allow it on Private networks (Tailscale counts as private).
3. A page opens with a QR code. Point your iPhone Camera at it and tap the link. ZMF Director sets itself up.
   (No browser page? Open http://localhost:8766/pair yourself.)

EVERY TIME
- Keep ZMF-Companion.exe open (you can minimise it). Keep Tailscale on, on both devices.
- In the app, open PC Recorder (the record button on the globe, or "Open PC Recorder" on Connect).
- Tap the red button to record and tap again to stop. If "Save to Photos when I stop" is on,
  the video lands in your iPhone's Photos by itself. Then tap Open CapCut. The clip is at the top of Recents.

GAME SOUND
Windows doesn't let apps record speaker sound by default. Pick one:
- Turn on "Stereo Mix": Settings > System > Sound > More sound settings > Recording tab >
  right-click > Show Disabled Devices > Stereo Mix > Enable. ZMF Companion picks it up automatically.
- Or install VB-CABLE (free) and choose it under "Sound from" in the app's Recording settings.

NOTES
- Recordings are saved to Videos\ZMF Recordings on this PC and deleted after 14 days (keepDays in companion.json).
- An NVIDIA, Intel or AMD video encoder is used automatically if your PC has one. Otherwise the CPU encodes the video.
  On a slow PC choose "Light" quality in the app.
- The PC won't go to sleep while recording. Don't lock the screen: Windows only records a black picture while it's locked.
- If a game records as a black screen, switch it from exclusive Fullscreen to Windowed or Borderless.
- Record one window instead of the whole screen: set "capture" in companion.json to "title=<exact window title>".
- companion.json sits next to the program. Delete it to get a new access key.
