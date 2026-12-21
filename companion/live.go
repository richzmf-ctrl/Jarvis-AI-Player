package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"log"
	"net/textproto"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
)

// The PC doesn't record anything. It sends its screen (JPEG frames) and its sound (PCM) live to
// the iPhone, and the iPhone encodes and saves the video itself.

type Preset struct {
	Height  int `json:"height"`
	FPS     int `json:"fps"`
	Quality int `json:"quality"` // ffmpeg -q:v, 2 (best) … 31
}

var presets = map[string]Preset{
	"datasaver": {Height: 540, FPS: 15, Quality: 9},
	"standard":  {Height: 720, FPS: 24, Quality: 6},
	"sharp":     {Height: 1080, FPS: 30, Quality: 4},
}

const (
	audioRate     = 48000
	audioChannels = 2
	audioChunk    = audioRate / 50 * audioChannels * 2 // 20 ms of s16le stereo
)

type Live struct {
	mu      sync.Mutex
	cfg     *Config
	ffmpeg  string
	viewers int
}

func NewLive(cfg *Config) *Live {
	return &Live{cfg: cfg, ffmpeg: findFFmpeg(cfg.FFmpeg)}
}

func (l *Live) Ready() bool { return l.ffmpeg != "" }

func findFFmpeg(configured string) string {
	if configured != "" {
		if _, err := os.Stat(configured); err == nil {
			return configured
		}
	}
	name := "ffmpeg"
	if runtime.GOOS == "windows" {
		name = "ffmpeg.exe"
	}
	for _, p := range []string{filepath.Join(exeDir(), name), filepath.Join(exeDir(), "ffmpeg", "bin", name)} {
		if _, err := os.Stat(p); err == nil {
			return p
		}
	}
	if p, err := exec.LookPath("ffmpeg"); err == nil {
		return p
	}
	return ""
}

func (l *Live) snapshotCfg() Config {
	l.mu.Lock()
	defer l.mu.Unlock()
	return *l.cfg
}

func videoInput(cfg Config, fps int) []string {
	if len(cfg.InputArgs) > 0 {
		return append([]string{}, cfg.InputArgs...)
	}
	f := strconv.Itoa(fps)
	switch runtime.GOOS {
	case "windows":
		return []string{"-f", "gdigrab", "-framerate", f, "-draw_mouse", "1", "-rtbufsize", "128M", "-i", cfg.Capture}
	case "darwin":
		return []string{"-f", "avfoundation", "-framerate", f, "-capture_cursor", "1", "-i", "Capture screen 0:none"}
	default:
		display := os.Getenv("DISPLAY")
		if display == "" {
			display = ":0"
		}
		return []string{"-f", "x11grab", "-framerate", f, "-i", display}
	}
}

// audioInput is the ffmpeg input for the PC's sound, or nil when there's none to use.
func (l *Live) audioInput(cfg Config) ([]string, string) {
	if len(cfg.AudioInputArgs) > 0 {
		return append([]string{}, cfg.AudioInputArgs...), "custom"
	}
	if runtime.GOOS != "windows" {
		return nil, ""
	}
	dev := cfg.AudioDevice
	if dev == "" {
		dev = l.autoAudioDevice()
	}
	if dev == "" {
		return nil, ""
	}
	return []string{"-f", "dshow", "-audio_buffer_size", "40", "-i", "audio=" + dev}, dev
}

func (l *Live) autoAudioDevice() string {
	for _, d := range l.AudioDevices() {
		s := strings.ToLower(d)
		for _, k := range []string{"stereo mix", "what u hear", "cable output", "wave out", "loopback"} {
			if strings.Contains(s, k) {
				return d
			}
		}
	}
	return ""
}

var dshowNew = regexp.MustCompile(`"([^"]+)"\s*\(audio\)`)
var dshowOld = regexp.MustCompile(`\]\s+"([^"]+)"\s*$`)

// AudioDevices lists the PC's DirectShow sound inputs (Windows only).
func (l *Live) AudioDevices() []string {
	if l.ffmpeg == "" || runtime.GOOS != "windows" {
		return []string{}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, l.ffmpeg, "-hide_banner", "-list_devices", "true", "-f", "dshow", "-i", "dummy")
	hideWindow(cmd)
	out, _ := cmd.CombinedOutput()
	seen := map[string]bool{}
	list := []string{}
	inAudio := false
	for _, line := range strings.Split(string(out), "\n") {
		line = strings.TrimRight(line, "\r")
		if strings.Contains(line, "DirectShow audio devices") {
			inAudio = true
			continue
		}
		if strings.Contains(line, "DirectShow video devices") {
			inAudio = false
			continue
		}
		var name string
		if m := dshowNew.FindStringSubmatch(line); m != nil {
			name = m[1]
		} else if inAudio && !strings.Contains(line, "Alternative name") {
			if m := dshowOld.FindStringSubmatch(line); m != nil {
				name = m[1]
			}
		}
		if name != "" && !seen[name] {
			seen[name] = true
			list = append(list, name)
		}
	}
	return list
}

type packet struct {
	kind byte // 'V' JPEG frame, 'A' PCM s16le 48 kHz stereo, 'I' JSON info
	ts   int64
	data []byte
}

func writePacket(w io.Writer, p packet) error {
	var hdr [13]byte
	hdr[0] = p.kind
	binary.BigEndian.PutUint32(hdr[1:5], uint32(len(p.data)))
	binary.BigEndian.PutUint64(hdr[5:13], uint64(p.ts))
	if _, err := w.Write(hdr[:]); err != nil {
		return err
	}
	_, err := w.Write(p.data)
	return err
}

type StreamOptions struct {
	Preset string
	Audio  bool
}

// Stream sends the live screen (and sound) until the iPhone disconnects.
// Each packet is: 1 byte kind, 4 bytes length, 8 bytes PC time in ms, then the data.
func (l *Live) Stream(ctx context.Context, w io.Writer, flush func(), o StreamOptions) error {
	if l.ffmpeg == "" {
		return errors.New("ffmpeg isn't installed next to ZMF Companion")
	}
	cfg := l.snapshotCfg()
	p, ok := presets[o.Preset]
	if !ok {
		p = presets[cfg.Preset]
	}
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()

	l.mu.Lock()
	l.viewers++
	if l.viewers == 1 {
		setAwake(true)
	}
	l.mu.Unlock()
	defer func() {
		l.mu.Lock()
		l.viewers--
		if l.viewers == 0 {
			setAwake(false)
		}
		l.mu.Unlock()
	}()

	video := make(chan packet, 2)
	audio := make(chan packet, 512)
	errs := make(chan error, 2)

	vargs := []string{"-hide_banner", "-loglevel", "error", "-nostats"}
	vargs = append(vargs, videoInput(cfg, p.FPS)...)
	vargs = append(vargs, "-vf", fmt.Sprintf("scale=-2:'trunc(min(ih,%d)/2)*2'", p.Height),
		"-r", strconv.Itoa(p.FPS), "-q:v", strconv.Itoa(p.Quality), "-f", "mpjpeg", "-")
	go func() { errs <- l.runVideo(ctx, vargs, video) }()

	var audioName string
	if o.Audio {
		if ain, name := l.audioInput(cfg); ain != nil {
			audioName = name
			aargs := []string{"-hide_banner", "-loglevel", "error", "-nostats"}
			aargs = append(aargs, ain...)
			aargs = append(aargs, "-vn", "-ac", strconv.Itoa(audioChannels), "-ar", strconv.Itoa(audioRate), "-f", "s16le", "-")
			go func() {
				if err := l.runAudio(ctx, aargs, audio); err != nil && ctx.Err() == nil {
					log.Printf("PC sound stopped: %v", err)
				}
			}()
		}
	}

	info := fmt.Sprintf(`{"fps":%d,"height":%d,"audio":%t,"audioDevice":%q,"sampleRate":%d,"channels":%d}`,
		p.FPS, p.Height, audioName != "", audioName, audioRate, audioChannels)
	if err := writePacket(w, packet{kind: 'I', ts: time.Now().UnixMilli(), data: []byte(info)}); err != nil {
		return err
	}
	flush()
	log.Printf("▶ iPhone watching (%dp %d fps, sound: %s)", p.Height, p.FPS, orNone(audioName))
	defer log.Printf("■ iPhone stopped watching")

	for {
		var pk packet
		// sound first, so it never falls behind
		select {
		case pk = <-audio:
		default:
			select {
			case pk = <-audio:
			case pk = <-video:
			case err := <-errs:
				return err
			case <-ctx.Done():
				return nil
			}
		}
		if err := writePacket(w, pk); err != nil {
			return nil // the phone went away
		}
		flush()
	}
}

func orNone(s string) string {
	if s == "" {
		return "none"
	}
	return s
}

func (l *Live) runVideo(ctx context.Context, args []string, out chan packet) error {
	cmd := exec.CommandContext(ctx, l.ffmpeg, args...)
	hideWindow(cmd)
	stderr := &tailBuffer{max: 2048}
	cmd.Stderr = stderr
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return err
	}
	if err := cmd.Start(); err != nil {
		return err
	}
	defer cmd.Wait() //nolint:errcheck
	r := bufio.NewReaderSize(stdout, 1<<20)
	tp := textproto.NewReader(r)
	for {
		// --ffmpeg / Content-type / Content-length / blank line / JPEG
		line, err := tp.ReadLine()
		if err != nil {
			if ctx.Err() != nil {
				return nil
			}
			return fmt.Errorf("screen capture stopped: %s", lastLine(stderr.String()))
		}
		if !strings.HasPrefix(line, "--") {
			continue
		}
		hdr, err := tp.ReadMIMEHeader()
		if err != nil {
			return err
		}
		n, err := strconv.Atoi(hdr.Get("Content-Length"))
		if err != nil || n <= 0 || n > 32<<20 {
			return errors.New("bad frame from ffmpeg")
		}
		buf := make([]byte, n)
		if _, err := io.ReadFull(r, buf); err != nil {
			return err
		}
		pk := packet{kind: 'V', ts: time.Now().UnixMilli(), data: buf}
		select {
		case out <- pk:
		default: // phone is behind: drop this frame rather than add delay
		}
	}
}

func (l *Live) runAudio(ctx context.Context, args []string, out chan packet) error {
	cmd := exec.CommandContext(ctx, l.ffmpeg, args...)
	hideWindow(cmd)
	stderr := &tailBuffer{max: 2048}
	cmd.Stderr = stderr
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return err
	}
	if err := cmd.Start(); err != nil {
		return err
	}
	defer cmd.Wait() //nolint:errcheck
	r := bufio.NewReaderSize(stdout, 1<<16)
	for {
		buf := make([]byte, audioChunk)
		if _, err := io.ReadFull(r, buf); err != nil {
			if ctx.Err() != nil {
				return nil
			}
			return errors.New(lastLine(stderr.String()))
		}
		// the chunk ends now, so it started 20 ms ago
		pk := packet{kind: 'A', ts: time.Now().UnixMilli() - 20, data: buf}
		select {
		case out <- pk:
		case <-ctx.Done():
			return nil
		}
	}
}

// Snapshot grabs one small JPEG of the PC screen.
func (l *Live) Snapshot() ([]byte, error) {
	if l.ffmpeg == "" {
		return nil, errors.New("ffmpeg isn't installed")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	args := []string{"-hide_banner", "-loglevel", "error"}
	args = append(args, videoInput(l.snapshotCfg(), 5)...)
	args = append(args, "-frames:v", "1", "-vf", "scale=-2:540", "-q:v", "5", "-f", "image2pipe", "-c:v", "mjpeg", "-")
	cmd := exec.CommandContext(ctx, l.ffmpeg, args...)
	hideWindow(cmd)
	var out, errb bytes.Buffer
	cmd.Stdout, cmd.Stderr = &out, &errb
	if err := cmd.Run(); err != nil {
		return nil, fmt.Errorf("%v: %s", err, lastLine(errb.String()))
	}
	return out.Bytes(), nil
}

type Settings struct {
	Preset      *string `json:"preset"`
	AudioDevice *string `json:"audioDevice"`
	Capture     *string `json:"capture"`
}

func (l *Live) UpdateSettings(s Settings) error {
	l.mu.Lock()
	defer l.mu.Unlock()
	if s.Preset != nil {
		if _, ok := presets[*s.Preset]; !ok {
			return errors.New("preset must be datasaver, standard or sharp")
		}
		l.cfg.Preset = *s.Preset
	}
	if s.AudioDevice != nil {
		l.cfg.AudioDevice = strings.TrimSpace(*s.AudioDevice)
	}
	if s.Capture != nil && strings.TrimSpace(*s.Capture) != "" {
		l.cfg.Capture = strings.TrimSpace(*s.Capture)
	}
	return saveConfig(*l.cfg)
}

func (l *Live) Status() map[string]any {
	l.mu.Lock()
	defer l.mu.Unlock()
	return map[string]any{
		"ffmpeg":      l.ffmpeg != "",
		"os":          runtime.GOOS,
		"preset":      l.cfg.Preset,
		"audioDevice": l.cfg.AudioDevice,
		"capture":     l.cfg.Capture,
		"viewers":     l.viewers,
	}
}

func lastLine(s string) string {
	lines := strings.Split(strings.TrimSpace(s), "\n")
	return strings.TrimSpace(lines[len(lines)-1])
}

// tailBuffer keeps the last few KB of ffmpeg's error output.
type tailBuffer struct {
	mu  sync.Mutex
	buf []byte
	max int
}

func (t *tailBuffer) Write(p []byte) (int, error) {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.buf = append(t.buf, p...)
	if len(t.buf) > t.max {
		t.buf = t.buf[len(t.buf)-t.max:]
	}
	return len(p), nil
}

func (t *tailBuffer) String() string {
	t.mu.Lock()
	defer t.mu.Unlock()
	return string(t.buf)
}
