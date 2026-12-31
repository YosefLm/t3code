// A process owns one private route. No device VPN, public listener or plaintext config file.
package main

import (
	"bufio"
	"context"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"strconv"
	"time"
)

type dial func(context.Context, string, string) (net.Conn, error)
type provider func(context.Context, string, string) (dial, func(), error)

var providers = map[string]provider{"tailscale": tail, "wireguard": wire}

var setupNetwork = func(request) {}

type request struct {
	Link                                 string
	Index, MTU                           int
	Addresses                            []string
	Provider, Host, Secret, Profile, DNS string
	Port                                 int
}

func main() {
	if run() != nil {
		fmt.Println("ERROR")
		os.Exit(1)
	}
}
func run() error {
	in := bufio.NewReaderSize(os.Stdin, 65536)
	line, err := in.ReadSlice('\n')
	if err != nil {
		return err
	}
	var r request
	if json.Unmarshal(line, &r) != nil || providers[r.Provider] == nil || len(r.Secret) != 64 || r.Port < 1 || r.Port > 65535 || r.Host == "" {
		return errors.New("invalid route")
	}
	setupNetwork(r)
	// Pure Go Android binaries cannot read resolv.conf.
	if net.ParseIP(r.DNS) != nil {
		net.DefaultResolver = &net.Resolver{PreferGo: true, Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			return (&net.Dialer{}).DialContext(ctx, network, net.JoinHostPort(r.DNS, "53"))
		}}
	}
	timeout := 45 * time.Second
	if r.Provider == "tailscale" && r.Profile == "" {
		timeout = 3 * time.Minute
	}
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	target := net.JoinHostPort(r.Host, strconv.Itoa(r.Port))
	connect, stop, err := providers[r.Provider](ctx, r.Profile, r.Host)
	if err != nil {
		return err
	}
	defer stop()
	probe, err := connect(ctx, "tcp", target)
	if err != nil {
		return err
	}
	probe.Close()
	l, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		return err
	}
	defer l.Close()
	go func() { io.Copy(io.Discard, in); l.Close() }()
	fmt.Println(l.Addr().(*net.TCPAddr).Port)
	for {
		c, err := l.Accept()
		if err != nil {
			return nil
		}
		go forward(c, connect, target, r.Secret)
	}
}
func forward(c net.Conn, connect dial, target, secret string) {
	defer c.Close()
	c.SetDeadline(time.Now().Add(20 * time.Second))
	b := make([]byte, 64)
	if _, err := io.ReadFull(c, b); err != nil || subtle.ConstantTimeCompare(b, []byte(secret)) != 1 {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	peer, err := connect(ctx, "tcp", target)
	if err != nil {
		return
	}
	defer peer.Close()
	if _, err = c.Write([]byte{1}); err != nil {
		return
	}
	c.SetDeadline(time.Time{})
	go func() { io.Copy(peer, c); peer.Close() }()
	io.Copy(c, peer)
}
