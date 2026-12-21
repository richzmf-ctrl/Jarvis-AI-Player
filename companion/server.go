package main

import (
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"html/template"
	"net"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"

	qrcode "github.com/skip2/go-qrcode"
)

type Server struct {
	cfg *Config
	rec *Recorder
}

func (s *Server) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/ping", s.ping)
	mux.HandleFunc("GET /api/rec/status", s.auth(s.status))
	mux.HandleFunc("POST /api/rec/start", s.auth(s.start))
	mux.HandleFunc("POST /api/rec/stop", s.auth(s.stop))
	mux.HandleFunc("GET /api/rec/list", s.auth(s.list))
	mux.HandleFunc("GET /api/rec/file", s.auth(s.file))
	mux.HandleFunc("GET /api/rec/thumb", s.auth(s.thumb))
	mux.HandleFunc("POST /api/rec/delete", s.auth(s.delete))
	mux.HandleFunc("POST /api/rec/rename", s.auth(s.rename))
	mux.HandleFunc("GET /api/rec/snapshot", s.auth(s.snapshot))
	mux.HandleFunc("GET /api/rec/devices", s.auth(s.devices))
	mux.HandleFunc("POST /api/rec/settings", s.auth(s.settings))
	mux.HandleFunc("GET /pair", s.localOnly(s.pairPage))
	mux.HandleFunc("GET /pair.png", s.localOnly(s.pairPNG))
	mux.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) { http.Redirect(w, r, "/pair", http.StatusFound) })
	return mux
}

func (s *Server) auth(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		got := r.Header.Get("X-ZMF-Key")
		if got == "" {
			got = r.URL.Query().Get("key")
		}
		got = strings.ToUpper(strings.TrimSpace(got))
		if subtle.ConstantTimeCompare([]byte(got), []byte(s.cfg.Key)) != 1 {
			http.Error(w, "bad key", http.StatusUnauthorized)
			return
		}
		h(w, r)
	}
}

// localOnly serves the pairing page (which shows the key) only to a browser on this PC.
func (s *Server) localOnly(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		host, _, _ := net.SplitHostPort(r.RemoteAddr)
		if ip := net.ParseIP(host); ip == nil || !ip.IsLoopback() {
			http.Error(w, "Open this page on the PC itself.", http.StatusForbidden)
			return
		}
		h(w, r)
	}
}

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	_ = json.NewEncoder(w).Encode(v)
}

func writeErr(w http.ResponseWriter, code int, err error) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
}

func (s *Server) ping(w http.ResponseWriter, r *http.Request) {
	name, _ := os.Hostname()
	writeJSON(w, map[string]any{"app": "zmf-companion", "version": version, "name": name})
}

func (s *Server) status(w http.ResponseWriter, r *http.Request) {
	st := s.rec.Status()
	name, _ := os.Hostname()
	st["name"] = name
	st["version"] = version
	_, dev := s.rec.AudioSetting()
	st["audioDevice"] = dev
	writeJSON(w, st)
}

func (s *Server) start(w http.ResponseWriter, r *http.Request) {
	var o StartOptions
	_ = json.NewDecoder(r.Body).Decode(&o)
	if _, err := s.rec.Start(o); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	s.status(w, r)
}

func (s *Server) stop(w http.ResponseWriter, r *http.Request) {
	if _, err := s.rec.Stop(); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	s.status(w, r)
}

func (s *Server) list(w http.ResponseWriter, r *http.Request) { writeJSON(w, s.rec.List()) }

func (s *Server) file(w http.ResponseWriter, r *http.Request) {
	id := r.URL.Query().Get("id")
	p, ok := s.rec.Path(id, ".mp4")
	if !ok {
		http.NotFound(w, r)
		return
	}
	f, err := os.Open(p)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	defer f.Close()
	fi, _ := f.Stat()
	w.Header().Set("Content-Type", "video/mp4")
	w.Header().Set("Content-Disposition", fmt.Sprintf(`attachment; filename="ZMF %s.mp4"`, id))
	http.ServeContent(w, r, id+".mp4", fi.ModTime(), f) // supports Range, so downloads can resume and video can stream
}

func (s *Server) thumb(w http.ResponseWriter, r *http.Request) {
	p, ok := s.rec.Path(r.URL.Query().Get("id"), ".jpg")
	if !ok {
		http.NotFound(w, r)
		return
	}
	w.Header().Set("Cache-Control", "max-age=86400")
	http.ServeFile(w, r, p)
}

func (s *Server) delete(w http.ResponseWriter, r *http.Request) {
	var b struct{ ID string }
	_ = json.NewDecoder(r.Body).Decode(&b)
	if err := s.rec.Delete(b.ID); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	writeJSON(w, s.rec.List())
}

func (s *Server) rename(w http.ResponseWriter, r *http.Request) {
	var b struct{ ID, Name string }
	_ = json.NewDecoder(r.Body).Decode(&b)
	if err := s.rec.Rename(b.ID, b.Name); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	writeJSON(w, s.rec.List())
}

func (s *Server) snapshot(w http.ResponseWriter, r *http.Request) {
	img, err := s.rec.Snapshot()
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	w.Header().Set("Content-Type", "image/jpeg")
	w.Header().Set("Cache-Control", "no-store")
	_, _ = w.Write(img)
}

func (s *Server) devices(w http.ResponseWriter, r *http.Request) {
	on, dev := s.rec.AudioSetting()
	writeJSON(w, map[string]any{"devices": s.rec.AudioDevices(), "selected": dev, "audio": on})
}

func (s *Server) settings(w http.ResponseWriter, r *http.Request) {
	var b Settings
	if err := json.NewDecoder(r.Body).Decode(&b); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	if err := s.rec.UpdateSettings(b); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	s.status(w, r)
}

// pairURL opens the iPhone app and fills in this PC's address, port and key.
func (s *Server) pairURL() string {
	ts := tailscaleInfo()
	host := ts.bestHost()
	if host == "" {
		if ips := lanIPs(); len(ips) > 0 {
			host = ips[0]
		}
	}
	q := url.Values{}
	q.Set("host", host)
	q.Set("rport", strconv.Itoa(s.cfg.Port))
	q.Set("key", s.cfg.Key)
	return "zmfdirector://pair?" + q.Encode()
}

func (s *Server) pairPNG(w http.ResponseWriter, r *http.Request) {
	png, err := qrcode.Encode(s.pairURL(), qrcode.Medium, 512)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	w.Header().Set("Content-Type", "image/png")
	w.Header().Set("Cache-Control", "no-store")
	_, _ = w.Write(png)
}

var pairTmpl = template.Must(template.New("pair").Parse(`<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>ZMF Companion – pair your iPhone</title>
<style>
body{margin:0;background:#05080c;color:#e8fff0;font:16px/1.5 system-ui,Segoe UI,sans-serif;display:flex;justify-content:center}
main{max-width:640px;padding:40px 24px;text-align:center}
h1{font:900 28px Georgia,serif;letter-spacing:4px;margin:0 0 4px}
h1 b{color:#66ff99}
.sub{color:#9fb;opacity:.7;letter-spacing:3px;font-size:12px;text-transform:uppercase}
img{background:#fff;padding:14px;border-radius:16px;margin:28px 0 12px;width:300px;height:300px}
.box{background:#0d151c;border:1px solid #1d2b36;border-radius:14px;padding:16px 20px;text-align:left;margin-top:18px}
code{font:600 18px ui-monospace,Consolas,monospace;color:#66ff99}
.warn{color:#ffb347}
ol{padding-left:20px;margin:0}
</style></head><body><main>
<h1>ZMF <b>COMPANION</b></h1><div class="sub">Pair your iPhone</div>
<img src="/pair.png" alt="Pairing QR code">
<div>Point your iPhone's <b>Camera</b> at the code and tap the link. ZMF Director opens and sets itself up.</div>
<div class="box">
<div>Address: <code>{{.Host}}</code></div>
<div>Recorder port: <code>{{.Port}}</code></div>
<div>Access key: <code>{{.Key}}</code></div>
{{if .TSName}}<div>Tailscale name: <code>{{.TSName}}</code></div>{{end}}
</div>
{{if not .TSRunning}}<div class="box warn">Tailscale isn't running on this PC, so the app will only work on your home Wi-Fi.
Install Tailscale from tailscale.com, sign in, then reload this page.</div>{{end}}
<div class="box"><ol>
<li>Install <b>Tailscale</b> on this PC and your iPhone, and sign in to the same account on both.</li>
<li>Keep Tailscale on in the iPhone's Tailscale app (it stays on in the background).</li>
<li>Leave this window open. Recordings go to <code style="font-size:14px">{{.Dir}}</code></li>
</ol></div>
</main></body></html>`))

func (s *Server) pairPage(w http.ResponseWriter, r *http.Request) {
	ts := tailscaleInfo()
	host := ts.bestHost()
	if host == "" {
		if ips := lanIPs(); len(ips) > 0 {
			host = ips[0]
		}
	}
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_ = pairTmpl.Execute(w, map[string]any{
		"Host": host, "Port": s.cfg.Port, "Key": s.cfg.Key, "TSName": ts.DNSName, "TSRunning": ts.Running, "Dir": s.cfg.RecordingsDir,
	})
}
