// POV rendering profiles. The numbers are targets the renderer aims for on the device; actual frame
// rates depend on the phone, its temperature and what else runs. The app shows the measured values
// next to the target and never reports the target as achieved.
export const POV_PROFILES = {
  ECO: { name: 'Eco', meshRadius: 12, meshUp: 10, meshDown: 8, povHz: 4, targetFps: 30, recording: { width: 1280, height: 720, fps: 30, bitrateMbps: 4 }, lighting: 'flat', fog: true, entities: 16, note: 'Lowest heat and battery use; for long sessions and older phones.' },
  BALANCED: { name: 'Balanced', meshRadius: 20, meshUp: 16, meshDown: 12, povHz: 8, targetFps: 60, recording: { width: 1920, height: 1080, fps: 30, bitrateMbps: 8 }, lighting: 'directional', fog: true, entities: 32, note: 'Default.' },
  QUALITY: { name: 'Quality', meshRadius: 32, meshUp: 24, meshDown: 16, povHz: 10, targetFps: 60, recording: { width: 1920, height: 1080, fps: 60, bitrateMbps: 14 }, lighting: 'directional+ambient-occlusion', fog: true, entities: 48, note: 'Sharper and farther; the phone gets warmer.' },
  CINEMATIC: { name: 'Cinematic', meshRadius: 40, meshUp: 32, meshDown: 16, povHz: 12, targetFps: 30, recording: { width: 3840, height: 2160, fps: 30, bitrateMbps: 35 }, lighting: 'directional+ambient-occlusion', fog: false, entities: 64, note: 'For recordings: 4K at 30 fps if the device sustains it; drops back when it gets hot.' }
}
