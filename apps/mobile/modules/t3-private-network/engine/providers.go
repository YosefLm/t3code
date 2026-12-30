package main

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"sync"
	"tailscale.com/tsnet"
)

func tail(ctx context.Context, key, _ string) (dial, func(), error) {
	var sent sync.Once
	s := &tsnet.Server{Dir: ".", Hostname: "t3-android", AuthKey: key, Logf: func(string, ...any) {},
		UserLogf: func(format string, args ...any) {
			// tsnet sends the enrollment URL to UserLogf. Never forward other logs.
			for _, arg := range args {
				if link, ok := arg.(string); ok && strings.HasPrefix(link, "https://login.tailscale.com/") && !strings.ContainsAny(link, "\r\n") {
					sent.Do(func() { fmt.Println("LOGIN " + link) })
				}
			}
		}}
	if _, err := s.Up(ctx); err != nil {
		s.Close()
		return nil, nil, err
	}
	return s.Dial, func() { s.Close() }, nil
}

type peerConfig struct {
	Address, PrivateKey, PublicKey, Endpoint, PresharedKey string
	Keepalive                                              string `json:"-"`
	MTU                                                    int    `json:"-"`
}

func ipc(p peerConfig, host string) (string, netip.Addr, error) {
	bad := errors.New("invalid peer")
	local, e := netip.ParseAddr(p.Address)
	dst, d := netip.ParseAddr(host)
	ip, port, err := net.SplitHostPort(p.Endpoint)
	n, pe := strconv.ParseUint(port, 10, 16)
	if e != nil || d != nil || !local.Is4() || !dst.Is4() || err != nil || net.ParseIP(ip) == nil || pe != nil || n == 0 {
		return "", netip.Addr{}, bad
	}
	result := ""
	for _, field := range []struct{ name, value string }{{"private_key", p.PrivateKey}, {"public_key", p.PublicKey}, {"preshared_key", p.PresharedKey}} {
		if field.name == "preshared_key" && field.value == "" {
			continue
		}
		b, err := base64.StdEncoding.DecodeString(field.value)
		if err != nil || len(b) != 32 {
			return "", netip.Addr{}, bad
		}
		result += fmt.Sprintf("%s=%x\n", field.name, b)
	}
	if p.Keepalive == "" {
		p.Keepalive = "25"
	}
	return result + "endpoint=" + p.Endpoint + "\nallowed_ip=" + dst.String() + "/32\npersistent_keepalive_interval=" + p.Keepalive + "\n", local, nil
}
func wire(ctx context.Context, profile, host string) (dial, func(), error) {
	var p peerConfig
	if !strings.HasPrefix(strings.TrimSpace(profile), "{") {
		var err error
		p, err = parseConf(ctx, profile, host)
		if err != nil {
			return nil, nil, err
		}
	} else if err := json.Unmarshal([]byte(profile), &p); err != nil {
		return nil, nil, err
	}
	cfg, local, err := ipc(p, host)
	if err != nil {
		return nil, nil, err
	}
	if p.MTU == 0 {
		p.MTU = 1280
	}
	tun, stack, err := netstack.CreateNetTUN([]netip.Addr{local}, nil, p.MTU)
	if err != nil {
		return nil, nil, err
	}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, ""))
	if err = dev.IpcSet(cfg); err == nil {
		err = dev.Up()
	}
	if err != nil {
		dev.Close()
		return nil, nil, err
	}
	return stack.DialContext, dev.Close, nil
}
