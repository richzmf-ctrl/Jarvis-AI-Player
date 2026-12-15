// ZMF shim: MindCraft's skills.js imports the project-root settings.js. In ZMF MindCraft the
// engine owns configuration, so both MindCraft settings modules share one object that the
// engine fills with setSettings() (see engine/src/mindcraftBridge.js).
import settings from './src/agent/settings.js';
export default settings;
