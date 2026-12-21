// ZMF Companion: a small PC program that records your screen when you tap Record in the
// ZMF Director iPhone app, then hands the MP4 to the phone so it lands in Photos (and CapCut).
package main

import (
	"context"
	"fmt"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	qrcode "github.com/skip2/go-qrcode"
)

const version = "0.4.0"

func main() {
	log.SetFlags(log.Ltime)
	cfg, keySource, err := loadConfig()
	if err != nil {
		fail("Couldn't read %s: %v", configPath(), err)
	}
	firstRun := keySource != "companion.json"

	rec := NewRecorder(&cfg)
	srv := &Server{cfg: &cfg, rec: rec}
	httpSrv := &http.Server{Addr: fmt.Sprintf(":%d", cfg.Port), Handler: srv.routes(), ReadHeaderTimeout: 10 * time.Second}

	fmt.Println()
	fmt.Println("  ZMF COMPANION " + version)
	fmt.Println("  Records this PC when you tap Record in ZMF Director on your iPhone.")
	fmt.Println()
	if !rec.Ready() {
		fmt.Println("  ! ffmpeg wasn't found. Put ffmpeg.exe in the same folder as this program")
		fmt.Println("    (the download from GitHub Actions already includes it), then restart.")
		fmt.Println()
	} else {
		fmt.Printf("  Video encoder : %s\n", rec.encoder)
	}
	ts := tailscaleInfo()
	if ts.Running {
		fmt.Printf("  Tailscale     : %s", ts.bestHost())
		if ts.DNSName != "" {
			fmt.Printf("  (%s)", ts.DNSName)
		}
		fmt.Println()
	} else {
		fmt.Println("  Tailscale     : not running. Install it from tailscale.com to record from anywhere.")
	}
	fmt.Printf("  Port          : %d\n", cfg.Port)
	fmt.Printf("  Access key    : %s   (from %s)\n", cfg.Key, keySource)
	fmt.Printf("  Recordings    : %s\n", cfg.RecordingsDir)
	fmt.Println()
	fmt.Println("  Scan this with your iPhone's Camera to set up the app:")
	if q, err := qrcode.New(srv.pairURL(), qrcode.Low); err == nil {
		fmt.Print(q.ToSmallString(false))
	}
	fmt.Printf("  QR too small? Open http://localhost:%d/pair on this PC.\n", cfg.Port)
	fmt.Println("  Leave this window open. Press Ctrl+C to quit.")
	fmt.Println()

	go func() {
		if err := httpSrv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			fail("Couldn't open port %d: %v (is ZMF Companion already running?)", cfg.Port, err)
		}
	}()
	if firstRun {
		time.AfterFunc(700*time.Millisecond, func() { openBrowser(fmt.Sprintf("http://localhost:%d/pair", cfg.Port)) })
	}

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, os.Interrupt, syscall.SIGTERM)
	<-stop
	log.Println("Closing…")
	if id, _ := rec.Stop(); id != "" {
		// give the MP4 conversion a moment to finish
		for i := 0; i < 600 && len(rec.Status()["processing"].([]string)) > 0; i++ {
			time.Sleep(100 * time.Millisecond)
		}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	_ = httpSrv.Shutdown(ctx)
}

func fail(format string, a ...any) {
	fmt.Printf("\n  "+format+"\n\n  Press Enter to close.", a...)
	_, _ = fmt.Scanln()
	os.Exit(1)
}
