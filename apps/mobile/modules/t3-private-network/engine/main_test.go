package main

import (
	"context"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/netip"
	"strings"
	"testing"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

func TestWireRoundTrip(t *testing.T) {
	for _, format := range []string{"json", "conf"} {
		t.Run(format, func(t *testing.T) { t.Parallel(); wireRoundTrip(t, format) })
	}
}

func wireRoundTrip(t *testing.T, format string) {
	makeKey := func() *ecdh.PrivateKey {
		k, err := ecdh.X25519().GenerateKey(rand.Reader)
		if err != nil {
			t.Fatal(err)
		}
		return k
	}
	server, client := makeKey(), makeKey()
	addr := netip.MustParseAddr("10.42.0.1")
	tun, stack, err := netstack.CreateNetTUN([]netip.Addr{addr}, nil, 1280)
	if err != nil {
		t.Fatal(err)
	}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, ""))
	defer dev.Close()
	err = dev.IpcSet(fmt.Sprintf("private_key=%x\nlisten_port=0\npublic_key=%x\nallowed_ip=10.42.0.2/32\n", server.Bytes(), client.PublicKey().Bytes()))
	if err != nil {
		t.Fatal(err)
	}
	if err = dev.Up(); err != nil {
		t.Fatal(err)
	}
	state, err := dev.IpcGet()
	if err != nil {
		t.Fatal(err)
	}
	_, rest, ok := strings.Cut(state, "listen_port=")
	if !ok {
		t.Fatal("no port")
	}
	port, _, _ := strings.Cut(rest, "\n")
	l, err := stack.ListenTCPAddrPort(netip.AddrPortFrom(addr, 3783))
	if err != nil {
		t.Fatal(err)
	}
	defer l.Close()
	go func() {
		c, e := l.Accept()
		if e == nil {
			defer c.Close()
			fmt.Fprint(c, format)
			io.Copy(c, c)
		}
	}()
	b64 := base64.StdEncoding.EncodeToString
	profile, _ := json.Marshal(peerConfig{Address: "10.42.0.2", PrivateKey: b64(client.Bytes()), PublicKey: b64(server.PublicKey().Bytes()), Endpoint: "127.0.0.1:" + port})
	if format == "conf" {
		profile = []byte(fmt.Sprintf("[Interface]\r\nAddress = 10.42.0.2/32, fd00::2/128\r\nPrivateKey = %s\r\nDNS = 1.1.1.1\r\nMTU = 1320\r\n[Peer]\r\nPublicKey = %s\r\nEndpoint = 127.0.0.1:%s\r\nAllowedIPs = 10.42.0.0/24, ::/0 # test\r\nPersistentKeepalive = 15\r\n", b64(client.Bytes()), b64(server.PublicKey().Bytes()), port))
	}
	dialer, stop, err := providers["wireguard"](context.Background(), string(profile), addr.String())
	if err != nil {
		t.Fatal(err)
	}
	defer stop()
	a, b := net.Pipe()
	defer a.Close()
	a.SetDeadline(time.Now().Add(8 * time.Second))
	secret := strings.Repeat("a", 64)
	go forward(b, dialer, "10.42.0.1:3783", secret)
	if _, err = a.Write([]byte(secret)); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 5)
	if _, err = io.ReadFull(a, buf[:1]); err != nil || buf[0] != 1 {
		t.Fatalf("connect: %v", err)
	}
	identity := make([]byte, len(format))
	if _, err = io.ReadFull(a, identity); err != nil || string(identity) != format {
		t.Fatalf("wrong peer: %q, %v", identity, err)
	}
	if _, err = a.Write([]byte("hello")); err != nil {
		t.Fatal(err)
	}
	if _, err = io.ReadFull(a, buf); err != nil || string(buf) != "hello" {
		t.Fatalf("echo: %v", err)
	}
}

func TestRejectBadSecret(t *testing.T) {
	a, b := net.Pipe()
	defer a.Close()
	done := make(chan struct{})
	go func() {
		defer close(done)
		forward(b, func(context.Context, string, string) (net.Conn, error) {
			t.Error("unexpected dial")
			return nil, io.EOF
		}, "", strings.Repeat("a", 64))
	}()
	a.Write(make([]byte, 64))
	<-done
}

func TestConfLimits(t *testing.T) {
	key := base64.StdEncoding.EncodeToString(make([]byte, 32))
	conf := "[Interface]\nAddress=10.1.0.2/24\nPrivateKey=" + key + "\n[Peer]\nPublicKey=" + key + "\nPresharedKey=" + key + "\nEndpoint=192.0.2.1:1234\nAllowedIPs=10.1.0.0/24\n"
	ctx := context.Background()
	for _, extra := range []string{"[Peer]\n", "PostUp = echo hello", "PublicKey=another", "AllowedIPs=bad", "PersistentKeepalive=65536"} {
		if _, err := parseConf(ctx, conf+extra, "10.1.0.1"); err == nil {
			t.Errorf("accepted %s", extra)
		}
	}
	if _, err := parseConf(ctx, conf, "10.2.0.1"); err == nil {
		t.Error("accepted excluded destination")
	}
	p, err := parseConf(ctx, conf, "10.1.0.1")
	if err != nil || p.PresharedKey != key {
		t.Fatal("profile rejected")
	}
	cfg, _, err := ipc(p, "10.1.0.1")
	if err != nil || !strings.Contains(cfg, "allowed_ip=10.1.0.1/32\n") {
		t.Error("route not restricted")
	}
}
func TestInvalidProfile(t *testing.T) {
	for _, host := range []string{"example.com", "10.1.1.1"} {
		if _, _, err := ipc(peerConfig{Address: "10.1.1.2", Endpoint: "127.0.0.1:1234\nlisten_port=5"}, host); err == nil {
			t.Error("invalid profile accepted")
		}
	}
}
