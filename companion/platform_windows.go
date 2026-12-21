//go:build windows

package main

import (
	"os/exec"
	"syscall"
)

var (
	kernel32                    = syscall.NewLazyDLL("kernel32.dll")
	procSetThreadExecutionState = kernel32.NewProc("SetThreadExecutionState")
)

const (
	esContinuous      = 0x80000000
	esSystemRequired  = 0x00000001
	esDisplayRequired = 0x00000002
)

// setAwake keeps the PC and its screen from sleeping while a recording runs.
func setAwake(on bool) {
	flags := uintptr(esContinuous)
	if on {
		flags |= esSystemRequired | esDisplayRequired
	}
	_, _, _ = procSetThreadExecutionState.Call(flags)
}

// hideWindow stops each ffmpeg run from flashing a console window.
func hideWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000} // CREATE_NO_WINDOW
}

func openBrowser(url string) {
	_ = exec.Command("rundll32", "url.dll,FileProtocolHandler", url).Start()
}

func tailscaleCandidates() []string {
	return []string{"tailscale", `C:\Program Files\Tailscale\tailscale.exe`}
}
