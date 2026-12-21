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
	Port          int      `json:"port"`
	Key           string   `json:"key"`
	FPS           int      `json:"fps"`
	MaxHeight     int      `json:"maxHeight"`
	Quality       string   `json:"quality"`     // high | balanced | light
	Encoder       string   `json:"encoder"`     // auto | libx264 | h264_nvenc | h264_qsv | h264_amf
	Capture       string   `json:"capture"`     // "desktop" or "title=<exact window title>"
	AudioDevice   string   `json:"audioDevice"` // a DirectShow audio device, e.g. "Stereo Mix (Realtek(R) Audio)". Empty = no audio
	RecordAudio   bool     `json:"recordAudio"`
	MaxMinutes    int      `json:"maxMinutes"`
	KeepDays      int      `json:"keepDays"`
	RecordingsDir string   `json:"recordingsDir"`
	FFmpeg        string   `json:"ffmpeg"`    // path to ffmpeg; empty = next to the program, then PATH
	InputArgs     []string `json:"inputArgs"` // advanced: replaces the screen-capture input entirely
}

func defaultConfig() Config {
	home, _ := os.UserHomeDir()
	return Config{
		Port:          8766,
		FPS:           30,
		MaxHeight:     1080,
		Quality:       "high",
		Encoder:       "auto",
		Capture:       "desktop",
		RecordAudio:   true,
		MaxMinutes:    180,
		KeepDays:      14,
		RecordingsDir: filepath.Join(home, "Videos", "ZMF Recordings"),
	}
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
	if cfg.FPS <= 0 || cfg.FPS > 60 {
		cfg.FPS = d.FPS
	}
	if cfg.MaxHeight <= 0 {
		cfg.MaxHeight = d.MaxHeight
	}
	if cfg.Quality == "" {
		cfg.Quality = d.Quality
	}
	if cfg.Encoder == "" {
		cfg.Encoder = d.Encoder
	}
	if cfg.Capture == "" {
		cfg.Capture = d.Capture
	}
	if cfg.MaxMinutes <= 0 {
		cfg.MaxMinutes = d.MaxMinutes
	}
	if cfg.RecordingsDir == "" {
		cfg.RecordingsDir = d.RecordingsDir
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
