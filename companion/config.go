package main

import (
	"crypto/rand"
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
)

// Config lives in companion.json next to the program. Every field has a sensible default.
type Config struct {
	Port           int      `json:"port"`
	Key            string   `json:"key"`
	Preset         string   `json:"preset"`         // datasaver | standard | sharp (the iPhone can override per stream)
	Capture        string   `json:"capture"`        // "desktop" or "title=<exact window title>"
	AudioDevice    string   `json:"audioDevice"`    // DirectShow audio device, e.g. "Stereo Mix (Realtek(R) Audio)". Empty = automatic
	FFmpeg         string   `json:"ffmpeg"`         // path to ffmpeg; empty = next to the program, then PATH
	InputArgs      []string `json:"inputArgs"`      // advanced: replaces the screen-capture input
	AudioInputArgs []string `json:"audioInputArgs"` // advanced: replaces the sound-capture input
}

func defaultConfig() Config {
	return Config{Port: 8766, Preset: "standard", Capture: "desktop"}
}

func exeDir() string {
	exe, err := os.Executable()
	if err != nil {
		return "."
	}
	exe, _ = filepath.EvalSymlinks(exe)
	return filepath.Dir(exe)
}

func configPath() string {
	if p := os.Getenv("ZMF_COMPANION_CONFIG"); p != "" {
		return p
	}
	return filepath.Join(exeDir(), "companion.json")
}

// loadConfig reads companion.json, fills in anything missing and writes it back.
// keySource says where the key came from, for the welcome message.
func loadConfig() (cfg Config, keySource string, err error) {
	cfg = defaultConfig()
	path := configPath()
	if data, rerr := os.ReadFile(path); rerr == nil {
		if err = json.Unmarshal(data, &cfg); err != nil {
			return cfg, "", err
		}
		keySource = "companion.json"
	}
	d := defaultConfig()
	if cfg.Port == 0 {
		cfg.Port = d.Port
	}
	if _, ok := presets[cfg.Preset]; !ok {
		cfg.Preset = d.Preset
	}
	if cfg.Capture == "" {
		cfg.Capture = d.Capture
	}
	cfg.Key = strings.ToUpper(strings.TrimSpace(cfg.Key))
	if len(cfg.Key) < 8 {
		if k := modKey(); k != "" {
			cfg.Key, keySource = k, "the ZMF Director mod (same key as the app)"
		} else {
			cfg.Key, keySource = newKey(), "a new key"
		}
	}
	return cfg, keySource, saveConfig(cfg)
}

func saveConfig(cfg Config) error {
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(configPath(), data, 0o600)
}

func newKey() string {
	const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
	b := make([]byte, 10)
	_, _ = rand.Read(b)
	for i := range b {
		b[i] = alphabet[int(b[i])%len(alphabet)]
	}
	return string(b)
}

// modKey reuses the ZMF Director mod's access key, so the iPhone app needs only one key.
func modKey() string {
	var candidates []string
	if appdata := os.Getenv("APPDATA"); appdata != "" {
		candidates = append(candidates, filepath.Join(appdata, ".minecraft", "zmf-director", "director.json"))
	}
	if home, err := os.UserHomeDir(); err == nil {
		candidates = append(candidates,
			filepath.Join(home, ".minecraft", "zmf-director", "director.json"),
			filepath.Join(home, "Library", "Application Support", "minecraft", "zmf-director", "director.json"))
	}
	for _, p := range candidates {
		data, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		var m map[string]any
		if json.Unmarshal(data, &m) != nil {
			continue
		}
		for _, name := range []string{"key", "accessKey", "access_key", "apiKey", "token"} {
			if s, ok := m[name].(string); ok && len(strings.TrimSpace(s)) >= 8 {
				return strings.ToUpper(strings.TrimSpace(s))
			}
		}
	}
	return ""
}
