package main

import (
	"net"

	"tailscale.com/net/netmon"
)

// Android 11+ blocks the netlink enumeration used by net.Interfaces.
// ConnectivityManager provides the active link at connection time.
func init() {
	setupNetwork = func(r request) {
		if r.Provider != "tailscale" || r.Link == "" {
			return
		}
		nic := netmon.Interface{Interface: &net.Interface{
			Name: r.Link, Index: r.Index, MTU: r.MTU, Flags: net.FlagUp | net.FlagRunning,
		}, AltAddrs: []net.Addr{}}
		if nic.MTU == 0 {
			nic.MTU = 1500
		}
		for _, cidr := range r.Addresses {
			ip, n, err := net.ParseCIDR(cidr)
			if err == nil {
				n.IP = ip
				nic.AltAddrs = append(nic.AltAddrs, n)
			}
		}
		netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) { return []netmon.Interface{nic}, nil })
		netmon.UpdateLastKnownDefaultRouteInterface(r.Link)
	}
}
