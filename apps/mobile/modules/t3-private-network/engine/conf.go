package main

import (
	"context"
	"errors"
	"net"
	"net/netip"
	"strconv"
	"strings"
)

// Never return profile text in an error. Only the requested T3 address is routed.
func parseConf(ctx context.Context, text, host string) (peerConfig, error) {
	bad := errors.New("invalid or unsupported WireGuard profile")
	dst, err := netip.ParseAddr(host)
	if err != nil || !dst.Is4() {
		return peerConfig{}, bad
	}
	p := peerConfig{Keepalive: "0"}
	section := ""
	seen := map[string]bool{}
	allowed := false
	for _, line := range strings.Split(text, "\n") {
		line, _, _ = strings.Cut(line, "#")
		line = strings.TrimSpace(line)
		if line == "" {
			continue
		}
		if line == "[Interface]" && section == "" {
			section = "interface"
			continue
		}
		if line == "[Peer]" && section == "interface" {
			section = "peer"
			continue
		}
		k, v, ok := strings.Cut(line, "=")
		k = section + "." + strings.TrimSpace(k)
		v = strings.TrimSpace(v)
		if !ok || v == "" || (seen[k] && k != "peer.AllowedIPs" && k != "interface.DNS" && k != "interface.Address") {
			return peerConfig{}, bad
		}
		seen[k] = true
		switch k {
		case "interface.PrivateKey":
			p.PrivateKey = v
		case "interface.Address":
			for _, part := range strings.Split(v, ",") {
				part = strings.TrimSpace(part)
				a, e := netip.ParseAddr(part)
				if e != nil {
					prefix, e := netip.ParsePrefix(part)
					if e != nil {
						return peerConfig{}, bad
					}
					a = prefix.Addr()
				}
				if a.Is4() {
					if p.Address != "" {
						return peerConfig{}, bad
					}
					p.Address = a.String()
				}
			}
		case "interface.DNS": // No device DNS changes for an IP-only route.
		case "interface.MTU":
			mtu, e := strconv.Atoi(v)
			if e != nil || mtu < 576 || mtu > 65535 {
				return peerConfig{}, bad
			}
			p.MTU = mtu
		case "peer.PublicKey":
			p.PublicKey = v
		case "peer.PresharedKey":
			p.PresharedKey = v
		case "peer.Endpoint":
			p.Endpoint = v
		case "peer.PersistentKeepalive":
			if v == "off" {
				v = "0"
			}
			n, e := strconv.ParseUint(v, 10, 16)
			if e != nil {
				return peerConfig{}, bad
			}
			p.Keepalive = strconv.Itoa(int(n))
		case "peer.AllowedIPs":
			for _, part := range strings.Split(v, ",") {
				prefix, e := netip.ParsePrefix(strings.TrimSpace(part))
				if e != nil {
					return peerConfig{}, bad
				}
				allowed = allowed || prefix.Contains(dst)
			}
		default:
			return peerConfig{}, bad
		}
	}
	if !allowed || p.Address == "" || p.PublicKey == "" || p.PrivateKey == "" {
		return peerConfig{}, bad
	}
	name, port, e := net.SplitHostPort(p.Endpoint)
	if e != nil || name == "" {
		return peerConfig{}, bad
	}
	if net.ParseIP(name) == nil {
		ips, e := net.DefaultResolver.LookupNetIP(ctx, "ip", name)
		if e != nil || len(ips) == 0 {
			return peerConfig{}, bad
		}
		p.Endpoint = net.JoinHostPort(ips[0].String(), port)
	}
	return p, nil
}
