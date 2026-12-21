//go:build !windows

package main

import (
	"os/exec"
	"runtime"
)

func setAwake(bool) {}

func hideWindow(*exec.Cmd) {}

func openBrowser(url string) {
	if runtime.GOOS == "darwin" {
		_ = exec.Command("open", url).Start()
	}
}

func tailscaleCandidates() []string {
	return []string{"tailscale", "/Applications/Tailscale.app/Contents/MacOS/Tailscale"}
}
