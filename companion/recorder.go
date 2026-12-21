package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"sort"
	"strings"
	"sync"
	"time"
)

// Recording is one finished (or finishing) video on the PC.
type Recording struct {
	ID       string    `json:"id"`
	Name     string    `json:"name"`
	Size     int64     `json:"size"`
	Created  time.Time `json:"created"`
	Duration float64   `json:"duration"`
	Encoder  string    `json:"encoder,omitempty"`
	Audio    string    `json:"audio,omitempty"`
	Ready    bool      `json:"ready"`
	Error    string    `json:"error,omitempty"`
}

type StartOptions struct {
	Quality string `json:"quality"`
	FPS     int    `json:"fps"`
	Audio   *bool  `json:"audio"`
	Title   string `json:"title"`
}

type session struct {
	id      string
	title   string
	mkv     string
	cmd     *exec.Cmd
	stdin   io.WriteCloser
	started time.Time
	stderr  *tailBuffer
	stopReq bool
	done    chan struct{}
	encoder string
	audio   string
	fps     int
	quality string
	timer   *time.Timer
}

type Recorder struct {
	mu         sync.Mutex
	cfg        *Config
	ffmpeg     string
	encoder    string
	cur        *session
	processing map[string]bool
	lastError  string
	lastID     string
}

func NewRecorder(cfg *Config) *Recorder {
	r := &Recorder{cfg: cfg, processing: map[string]bool{}}
	r.ffmpeg = findFFmpeg(cfg.FFmpeg)
	_ = os.MkdirAll(cfg.RecordingsDir, 0o755)
	if r.ffmpeg != "" {
		r.encoder = r.pickEncoder()
		r.recoverOrphans()
	}
	return r
}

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

// pickEncoder uses the graphics card's video encoder when there is one, because it
// barely touches the CPU while a game is running. Otherwise it falls back to x264.
func (r *Recorder) pickEncoder() string {
	if r.cfg.Encoder != "" && r.cfg.Encoder != "auto" {
		return r.cfg.Encoder
	}
	for _, enc := range []string{"h264_nvenc", "h264_qsv", "h264_amf", "h264_videotoolbox"} {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		cmd := exec.CommandContext(ctx, r.ffmpeg, "-hide_banner", "-loglevel", "error",
			"-f", "lavfi", "-i", "color=c=black:s=640x360:r=30:d=0.5",
			"-pix_fmt", "yuv420p", "-c:v", enc, "-f", "null", "-")
		hideWindow(cmd)
		err := cmd.Run()
		cancel()
		if err == nil {
			return enc
		}
	}
	return "libx264"
}

func (r *Recorder) Ready() bool { return r.ffmpeg != "" }

func (r *Recorder) inputArgs(fps int) []string {
	if len(r.cfg.InputArgs) > 0 {
		return append([]string{}, r.cfg.InputArgs...)
	}
	f := fmt.Sprint(fps)
	switch runtime.GOOS {
	case "windows":
		return []string{"-f", "gdigrab", "-framerate", f, "-draw_mouse", "1", "-rtbufsize", "256M",
			"-thread_queue_size", "512", "-i", r.cfg.Capture}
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

func (r *Recorder) audioDevice(want bool) string {
	if !want || len(r.cfg.InputArgs) > 0 || runtime.GOOS != "windows" {
		return ""
	}
	if r.cfg.AudioDevice != "" {
		return r.cfg.AudioDevice
	}
	// No device chosen yet: use one that carries the PC's own sound if Windows has it.
	for _, d := range r.AudioDevices() {
		l := strings.ToLower(d)
		if strings.Contains(l, "stereo mix") || strings.Contains(l, "what u hear") ||
			strings.Contains(l, "cable output") || strings.Contains(l, "wave out") || strings.Contains(l, "loopback") {
			return d
		}
	}
	return ""
}

var dshowNew = regexp.MustCompile(`"([^"]+)"\s*\(audio\)`)
var dshowOld = regexp.MustCompile(`\]\s+"([^"]+)"\s*$`)

// AudioDevices lists the PC's DirectShow audio inputs (Windows only).
func (r *Recorder) AudioDevices() []string {
	if r.ffmpeg == "" || runtime.GOOS != "windows" {
		return []string{}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, r.ffmpeg, "-hide_banner", "-list_devices", "true", "-f", "dshow", "-i", "dummy")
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

func encoderArgs(enc, quality string, fps int) []string {
	q := map[string][3]string{ // crf/cq for high, balanced, light
		"libx264":           {"20", "23", "27"},
		"h264_nvenc":        {"21", "24", "28"},
		"h264_qsv":          {"21", "24", "28"},
		"h264_amf":          {"20", "23", "27"},
		"h264_videotoolbox": {"65", "55", "45"},
	}
	idx := map[string]int{"high": 0, "balanced": 1, "light": 2}[quality]
	v := q[enc][idx]
	if v == "" {
		v = q["libx264"][idx]
	}
	gop := fmt.Sprint(fps * 2)
	switch enc {
	case "h264_nvenc":
		return []string{"-c:v", "h264_nvenc", "-preset", "p4", "-rc", "vbr", "-cq", v, "-b:v", "0", "-g", gop, "-pix_fmt", "yuv420p"}
	case "h264_qsv":
		return []string{"-c:v", "h264_qsv", "-preset", "faster", "-global_quality", v, "-g", gop, "-pix_fmt", "nv12"}
	case "h264_amf":
		return []string{"-c:v", "h264_amf", "-quality", "balanced", "-rc", "cqp", "-qp_i", v, "-qp_p", v, "-g", gop, "-pix_fmt", "nv12"}
	case "h264_videotoolbox":
		return []string{"-c:v", "h264_videotoolbox", "-q:v", v, "-g", gop, "-pix_fmt", "yuv420p"}
	default:
		preset := "veryfast"
		if quality == "light" {
			preset = "ultrafast"
		}
		return []string{"-c:v", "libx264", "-preset", preset, "-crf", v, "-g", gop, "-pix_fmt", "yuv420p"}
	}
}

func (r *Recorder) Start(o StartOptions) (string, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.ffmpeg == "" {
		return "", errors.New("ffmpeg isn't installed next to ZMF Companion")
	}
	if r.cur != nil {
		return r.cur.id, nil
	}
	r.cleanupOld()
	if o.Quality == "" {
		o.Quality = r.cfg.Quality
	}
	if o.FPS <= 0 || o.FPS > 60 {
		o.FPS = r.cfg.FPS
	}
	wantAudio := r.cfg.RecordAudio
	if o.Audio != nil {
		wantAudio = *o.Audio
	}
	audio := r.audioDevice(wantAudio)

	id := time.Now().Format("2006-01-02_15-04-05")
	mkv := filepath.Join(r.cfg.RecordingsDir, id+".mkv")
	args := []string{"-hide_banner", "-loglevel", "error", "-nostats", "-y"}
	args = append(args, r.inputArgs(o.FPS)...)
	if audio != "" {
		args = append(args, "-f", "dshow", "-thread_queue_size", "1024", "-audio_buffer_size", "50", "-i", "audio="+audio)
	}
	args = append(args, "-map", "0:v:0")
	if audio != "" {
		args = append(args, "-map", "1:a:0", "-c:a", "aac", "-b:a", "160k", "-ar", "48000")
	}
	args = append(args, "-vf", fmt.Sprintf("scale=-2:'trunc(min(ih,%d)/2)*2'", r.cfg.MaxHeight))
	args = append(args, encoderArgs(r.encoder, o.Quality, o.FPS)...)
	// write each packet straight to disk so a crash loses only the last moment
	args = append(args, "-flush_packets", "1", mkv)

	cmd := exec.Command(r.ffmpeg, args...)
	hideWindow(cmd)
	stdin, err := cmd.StdinPipe()
	if err != nil {
		return "", err
	}
	tail := &tailBuffer{max: 4096}
	cmd.Stderr = tail
	if err := cmd.Start(); err != nil {
		return "", fmt.Errorf("couldn't start ffmpeg: %w", err)
	}
	s := &session{id: id, title: strings.TrimSpace(o.Title), mkv: mkv, cmd: cmd, stdin: stdin, started: time.Now(), stderr: tail,
		done: make(chan struct{}), encoder: r.encoder, audio: audio, fps: o.FPS, quality: o.Quality}
	s.timer = time.AfterFunc(time.Duration(r.cfg.MaxMinutes)*time.Minute, func() {
		log.Printf("Reached the %d-minute limit, stopping.", r.cfg.MaxMinutes)
		_, _ = r.Stop()
	})
	r.cur = s
	r.lastError = ""
	setAwake(true)
	log.Printf("● Recording %s (%s, %s, %d fps, audio: %s)", id, r.encoder, o.Quality, o.FPS, orNone(audio))
	go r.watch(s)
	return id, nil
}

func orNone(s string) string {
	if s == "" {
		return "none"
	}
	return s
}

// watch waits for ffmpeg to end, by request or because it failed, and turns the MKV into an MP4.
func (r *Recorder) watch(s *session) {
	err := s.cmd.Wait()
	s.timer.Stop()
	r.mu.Lock()
	if !s.stopReq {
		msg := strings.TrimSpace(s.stderr.String())
		if msg == "" && err != nil {
			msg = err.Error()
		}
		r.lastError = "Recording stopped on its own: " + lastLine(msg)
		log.Print(r.lastError)
	}
	if r.cur == s {
		r.cur = nil
	}
	r.processing[s.id] = true
	r.lastID = s.id
	setAwake(false)
	r.mu.Unlock()
	close(s.done)

	meta := Recording{ID: s.id, Name: s.title, Created: s.started, Duration: time.Since(s.started).Seconds(), Encoder: s.encoder, Audio: s.audio}
	if ferr := r.finish(s.mkv, meta); ferr != nil {
		log.Printf("Couldn't finish %s: %v", s.id, ferr)
	} else {
		log.Printf("■ Saved %s.mp4 (%.0f s)", s.id, meta.Duration)
	}
	r.mu.Lock()
	delete(r.processing, s.id)
	r.mu.Unlock()
}

func lastLine(s string) string {
	lines := strings.Split(strings.TrimSpace(s), "\n")
	return strings.TrimSpace(lines[len(lines)-1])
}

func (r *Recorder) finish(mkv string, meta Recording) error {
	base := strings.TrimSuffix(mkv, ".mkv")
	mp4 := base + ".mp4"
	if st, err := os.Stat(mkv); err != nil || st.Size() < 1024 {
		_ = os.Remove(mkv)
		return errors.New("nothing was recorded")
	}
	cmd := exec.Command(r.ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-i", mkv, "-map", "0", "-c", "copy",
		"-movflags", "+faststart", mp4)
	hideWindow(cmd)
	if out, err := cmd.CombinedOutput(); err != nil {
		_ = os.Remove(mp4)
		meta.Error = "Couldn't convert to MP4: " + lastLine(string(out))
		writeMeta(base+".json", meta)
		return errors.New(meta.Error)
	}
	_ = os.Remove(mkv)
	thumb := exec.Command(r.ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-ss", "0.5", "-i", mp4,
		"-frames:v", "1", "-vf", "scale=-2:270", base+".jpg")
	hideWindow(thumb)
	_ = thumb.Run()
	writeMeta(base+".json", meta)
	return nil
}

func writeMeta(path string, m Recording) {
	data, _ := json.MarshalIndent(m, "", "  ")
	_ = os.WriteFile(path, data, 0o644)
}

// recoverOrphans finishes MKVs left behind when the PC crashed or the companion was closed mid-recording.
func (r *Recorder) recoverOrphans() {
	matches, _ := filepath.Glob(filepath.Join(r.cfg.RecordingsDir, "*.mkv"))
	for _, mkv := range matches {
		id := strings.TrimSuffix(filepath.Base(mkv), ".mkv")
		st, _ := os.Stat(mkv)
		created := time.Now()
		if t, err := time.ParseInLocation("2006-01-02_15-04-05", id, time.Local); err == nil {
			created = t
		}
		dur := 0.0
		if st != nil {
			dur = st.ModTime().Sub(created).Seconds()
		}
		log.Printf("Recovering unfinished recording %s…", id)
		if err := r.finish(mkv, Recording{ID: id, Created: created, Duration: dur, Encoder: r.encoder}); err != nil {
			log.Printf("Couldn't recover %s: %v", id, err)
		}
	}
}

func (r *Recorder) Stop() (string, error) {
	r.mu.Lock()
	s := r.cur
	if s == nil {
		r.mu.Unlock()
		return "", nil
	}
	s.stopReq = true
	r.mu.Unlock()

	// "q" asks ffmpeg to finish cleanly; if it doesn't, kill it (the MKV is still playable).
	_, _ = io.WriteString(s.stdin, "q")
	_ = s.stdin.Close()
	select {
	case <-s.done:
	case <-time.After(15 * time.Second):
		_ = s.cmd.Process.Kill()
		<-s.done
	}
	return s.id, nil
}

func (r *Recorder) Status() map[string]any {
	r.mu.Lock()
	defer r.mu.Unlock()
	st := map[string]any{
		"recording":  r.cur != nil,
		"ffmpeg":     r.ffmpeg != "",
		"encoder":    r.encoder,
		"fps":        r.cfg.FPS,
		"quality":    r.cfg.Quality,
		"audio":      r.cfg.RecordAudio,
		"maxMinutes": r.cfg.MaxMinutes,
		"lastError":  r.lastError,
		"lastId":     r.lastID,
		"os":         runtime.GOOS,
	}
	proc := []string{}
	for id := range r.processing {
		proc = append(proc, id)
	}
	sort.Strings(proc)
	st["processing"] = proc
	if s := r.cur; s != nil {
		st["id"] = s.id
		st["startedAt"] = s.started.UnixMilli()
		st["elapsed"] = time.Since(s.started).Seconds()
		st["recEncoder"] = s.encoder
		st["recAudio"] = s.audio
		st["recFps"] = s.fps
		st["recQuality"] = s.quality
		if fi, err := os.Stat(s.mkv); err == nil {
			st["bytes"] = fi.Size()
		}
	}
	return st
}

func (r *Recorder) List() []Recording {
	r.mu.Lock()
	processing := map[string]bool{}
	for id := range r.processing {
		processing[id] = true
	}
	r.mu.Unlock()

	list := []Recording{}
	entries, _ := os.ReadDir(r.cfg.RecordingsDir)
	for _, e := range entries {
		name := e.Name()
		ext := filepath.Ext(name)
		if ext != ".mp4" && ext != ".json" {
			continue
		}
		id := strings.TrimSuffix(name, ext)
		if ext == ".json" {
			// only list failed ones here; good ones are listed through their mp4
			if _, err := os.Stat(filepath.Join(r.cfg.RecordingsDir, id+".mp4")); err == nil || processing[id] {
				continue
			}
		}
		rec := Recording{ID: id}
		if data, err := os.ReadFile(filepath.Join(r.cfg.RecordingsDir, id+".json")); err == nil {
			_ = json.Unmarshal(data, &rec)
		}
		rec.ID = id
		if ext == ".mp4" {
			if fi, err := e.Info(); err == nil {
				rec.Size = fi.Size()
				if rec.Created.IsZero() {
					rec.Created = fi.ModTime()
				}
			}
			rec.Ready, rec.Error = true, ""
		} else if rec.Error == "" {
			continue
		}
		list = append(list, rec)
	}
	for id := range processing {
		t, _ := time.ParseInLocation("2006-01-02_15-04-05", id, time.Local)
		list = append(list, Recording{ID: id, Created: t, Ready: false})
	}
	sort.Slice(list, func(i, j int) bool { return list[i].ID > list[j].ID })
	return list
}

var safeID = regexp.MustCompile(`^[0-9]{4}-[0-9]{2}-[0-9]{2}_[0-9]{2}-[0-9]{2}-[0-9]{2}$`)

func (r *Recorder) Path(id, ext string) (string, bool) {
	if !safeID.MatchString(id) {
		return "", false
	}
	p := filepath.Join(r.cfg.RecordingsDir, id+ext)
	if _, err := os.Stat(p); err != nil {
		return "", false
	}
	return p, true
}

func (r *Recorder) Rename(id, name string) error {
	if !safeID.MatchString(id) {
		return errors.New("bad id")
	}
	path := filepath.Join(r.cfg.RecordingsDir, id+".json")
	rec := Recording{ID: id}
	if data, err := os.ReadFile(path); err == nil {
		_ = json.Unmarshal(data, &rec)
	}
	rec.Name = strings.TrimSpace(name)
	writeMeta(path, rec)
	return nil
}

func (r *Recorder) Delete(id string) error {
	if !safeID.MatchString(id) {
		return errors.New("bad id")
	}
	r.mu.Lock()
	busy := (r.cur != nil && r.cur.id == id) || r.processing[id]
	r.mu.Unlock()
	if busy {
		return errors.New("that recording is still in progress")
	}
	for _, ext := range []string{".mp4", ".jpg", ".json", ".mkv"} {
		_ = os.Remove(filepath.Join(r.cfg.RecordingsDir, id+ext))
	}
	return nil
}

func (r *Recorder) cleanupOld() {
	if r.cfg.KeepDays <= 0 {
		return
	}
	cutoff := time.Now().AddDate(0, 0, -r.cfg.KeepDays)
	entries, _ := os.ReadDir(r.cfg.RecordingsDir)
	for _, e := range entries {
		id := strings.TrimSuffix(e.Name(), filepath.Ext(e.Name()))
		if t, err := time.ParseInLocation("2006-01-02_15-04-05", id, time.Local); err == nil && t.Before(cutoff) &&
			filepath.Ext(e.Name()) != ".mkv" {
			_ = os.Remove(filepath.Join(r.cfg.RecordingsDir, e.Name()))
		}
	}
}

// Snapshot grabs one small JPEG of what the recorder sees right now.
func (r *Recorder) Snapshot() ([]byte, error) {
	if r.ffmpeg == "" {
		return nil, errors.New("ffmpeg isn't installed")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	args := []string{"-hide_banner", "-loglevel", "error"}
	args = append(args, r.inputArgs(5)...)
	args = append(args, "-frames:v", "1", "-vf", "scale=-2:540", "-q:v", "5", "-f", "image2pipe", "-c:v", "mjpeg", "-")
	cmd := exec.CommandContext(ctx, r.ffmpeg, args...)
	hideWindow(cmd)
	var out, errb bytes.Buffer
	cmd.Stdout, cmd.Stderr = &out, &errb
	if err := cmd.Run(); err != nil {
		return nil, fmt.Errorf("%v: %s", err, lastLine(errb.String()))
	}
	return out.Bytes(), nil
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

type Settings struct {
	Quality     *string `json:"quality"`
	FPS         *int    `json:"fps"`
	Audio       *bool   `json:"audio"`
	AudioDevice *string `json:"audioDevice"`
	Capture     *string `json:"capture"`
}

// UpdateSettings changes the defaults used for the next recording and saves them.
func (r *Recorder) UpdateSettings(s Settings) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	if s.Quality != nil {
		switch *s.Quality {
		case "high", "balanced", "light":
			r.cfg.Quality = *s.Quality
		default:
			return errors.New("quality must be high, balanced or light")
		}
	}
	if s.FPS != nil {
		if *s.FPS < 10 || *s.FPS > 60 {
			return errors.New("fps must be between 10 and 60")
		}
		r.cfg.FPS = *s.FPS
	}
	if s.Audio != nil {
		r.cfg.RecordAudio = *s.Audio
	}
	if s.AudioDevice != nil {
		r.cfg.AudioDevice = strings.TrimSpace(*s.AudioDevice)
	}
	if s.Capture != nil && strings.TrimSpace(*s.Capture) != "" {
		r.cfg.Capture = strings.TrimSpace(*s.Capture)
	}
	return saveConfig(*r.cfg)
}

func (r *Recorder) AudioSetting() (bool, string) {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.cfg.RecordAudio, r.cfg.AudioDevice
}
