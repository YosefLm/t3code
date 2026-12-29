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
			io.Copy(c, c)
		}
	}()
	b64 := base64.StdEncoding.EncodeToString
	profile, _ := json.Marshal(peerConfig{Address: "10.42.0.2", PrivateKey: b64(client.Bytes()), PublicKey: b64(server.PublicKey().Bytes()), Endpoint: "127.0.0.1:" + port})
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
func TestInvalidProfile(t *testing.T) {
	for _, host := range []string{"example.com", "10.1.1.1"} {
		if _, _, err := ipc(peerConfig{Address: "10.1.1.2", Endpoint: "127.0.0.1:1234\nlisten_port=5"}, host); err == nil {
			t.Error("invalid profile accepted")
		}
	}
}
