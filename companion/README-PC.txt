ZMF COMPANION 0.4.1
Streams this PC's screen and sound live to ZMF Director on your iPhone. The iPhone does the recording
and saves the video to Photos. This PC stores nothing. Works from anywhere through Tailscale.

FIRST TIME
1. Install Tailscale (tailscale.com/download) on this PC and your iPhone. Sign in to the same account on both.
2. Double-click ZMF-Companion.exe.
   - If Windows SmartScreen appears: More info > Run anyway.
   - If Windows Firewall asks, allow it on Private networks (Tailscale counts as private).
3. A page opens with a QR code. Point your iPhone Camera at it and tap the link. ZMF Director sets itself up.
   (No browser page? Open http://localhost:8766/pair yourself.)

EVERY TIME
- Keep ZMF-Companion.exe open (you can minimise it). Keep Tailscale on, on both devices.
- In the app, tap the record button on the globe (or "Record my PC" on Connect). The PC appears live.
- Tap the red button to record and tap again to stop. With "Save to Photos when I stop" on, the video
  goes straight into Photos. Then tap Open CapCut. The clip is at the top of Recents.
- Keep the app open while recording. If you leave the app, the recording stops and is saved.

PICTURE
Data saver 540p 15 fps (~4 Mbit/s, good on mobile data) · Standard 720p 24 fps (~10) · Sharp 1080p 30 fps (~25, Wi-Fi).

GAME SOUND
Windows doesn't let apps capture speaker sound by default. Pick one:
- Turn on "Stereo Mix": Settings > System > Sound > More sound settings > Recording tab >
  right-click > Show Disabled Devices > Stereo Mix > Enable. ZMF Companion picks it up automatically.
- Or install VB-CABLE (free) and choose it under "PC sound settings" in the app.
- Or choose "My mic" in the app to record your own voice instead.

NOTES
- The PC won't sleep while the iPhone is watching. Don't lock the screen: Windows only sends a black picture while it's locked.
- If a game shows as a black screen, switch it from exclusive Fullscreen to Windowed or Borderless.
- Stream one window instead of the whole screen: set "capture" in companion.json to "title=<exact window title>".
- companion.json sits next to the program. Delete it to get a new access key.
