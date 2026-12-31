//go:build integration

package main

import (
	"context"
	"io"
	"net/http/httptest"
	"tailscale.com/net/netns"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
	"testing"
	"time"
)

// Exercise two independent control planes while both WireGuard peers are running.
func TestSimultaneousTailnets(t *testing.T) {
	netns.SetEnabled(false)
	defer netns.SetEnabled(true)
	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	defer cancel()
	type pair struct {
		client           *tsnet.Server
		target, expected string
	}
	var pairs []pair
	for _, name := range []string{"home", "work"} {
		control := &testcontrol.Server{DERPMap: integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1"), MagicDNSDomain: name + ".ts.net", Logf: logger.Discard}
		control.HTTPTestServer = httptest.NewUnstartedServer(control)
		control.HTTPTestServer.Start()
		defer control.HTTPTestServer.Close()
		node := func(label string) *tsnet.Server {
			return &tsnet.Server{Dir: t.TempDir(), Hostname: label, ControlURL: control.HTTPTestServer.URL, Ephemeral: true, Logf: logger.Discard, UserLogf: logger.Discard}
		}
		server, client := node("server"), node("android")
		defer server.Close()
		defer client.Close()
		state, err := server.Up(ctx)
		if err != nil {
			t.Fatal(err)
		}
		listener, err := server.Listen("tcp", ":3783")
		if err != nil {
			t.Fatal(err)
		}
		defer listener.Close()
		go func() {
			for {
				c, e := listener.Accept()
				if e != nil {
					return
				}
				io.WriteString(c, name)
				c.Close()
			}
		}()
		if _, err = client.Up(ctx); err != nil {
			t.Fatal(err)
		}
		pairs = append(pairs, pair{client, state.TailscaleIPs[0].String() + ":3783", name})
	}
	results := make(chan string, len(pairs))
	for _, p := range pairs {
		go func() {
			c, e := p.client.Dial(ctx, "tcp", p.target)
			if e != nil {
				results <- e.Error()
				return
			}
			defer c.Close()
			c.SetDeadline(time.Now().Add(10 * time.Second))
			b, e := io.ReadAll(c)
			if e != nil || string(b) != p.expected {
				results <- "wrong response"
				return
			}
			results <- ""
		}()
	}
	t.Run("wireguard", TestWireRoundTrip)
	for range pairs {
		if e := <-results; e != "" {
			t.Error(e)
		}
	}
}
