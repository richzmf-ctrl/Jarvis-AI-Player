package main

import (
	"context"
	"encoding/json"
	"net"
	"os/exec"
	"strings"
	"time"
)

type TailscaleInfo struct {
	Running bool     `json:"running"`
	DNSName string   `json:"dnsName"`
	IPs     []string `json:"ips"`
}

// tailscaleInfo asks the Tailscale app for this PC's name and 100.x address.
func tailscaleInfo() TailscaleInfo {
	for _, bin := range tailscaleCandidates() {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		cmd := exec.CommandContext(ctx, bin, "status", "--json")
		hideWindow(cmd)
		out, err := cmd.Output()
		cancel()
		if err != nil {
			continue
		}
		var st struct {
			BackendState string
			Self         struct {
				DNSName      string
				TailscaleIPs []string
			}
		}
		if json.Unmarshal(out, &st) != nil {
			continue
		}
		info := TailscaleInfo{Running: st.BackendState == "Running", DNSName: strings.TrimSuffix(st.Self.DNSName, ".")}
		for _, ip := range st.Self.TailscaleIPs {
			if strings.Count(ip, ".") == 3 {
				info.IPs = append(info.IPs, ip)
			}
		}
		return info
	}
	// Tailscale CLI not found: look for a 100.64.0.0/10 address on the network cards.
	info := TailscaleInfo{}
	_, cgnat, _ := net.ParseCIDR("100.64.0.0/10")
	addrs, _ := net.InterfaceAddrs()
	for _, a := range addrs {
		if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil && cgnat.Contains(ipn.IP) {
			info.Running = true
			info.IPs = append(info.IPs, ipn.IP.String())
		}
	}
	return info
}

// bestHost is the address the iPhone should use: the Tailscale IP works everywhere,
// with or without MagicDNS.
func (t TailscaleInfo) bestHost() string {
	if len(t.IPs) > 0 {
		return t.IPs[0]
	}
	if t.DNSName != "" {
		return t.DNSName
	}
	return ""
}

func lanIPs() []string {
	var ips []string
	addrs, _ := net.InterfaceAddrs()
	for _, a := range addrs {
		if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil && !ipn.IP.IsLoopback() && ipn.IP.IsPrivate() {
			ips = append(ips, ipn.IP.String())
		}
	}
	return ips
}
