package com.hddcloud.backend.network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Determines network reachability from the local interfaces. An interface counts as usable
 * if it is up, not loopback, and not virtual, and has at least one non-link-local address.
 * Of those interfaces' addresses, only IPv4 site-local ones are surfaced as host addresses -
 * they're the ones a phone on the same LAN can actually browse to.
 */
@Component
public class NetworkMonitor {

    private final NetworkInterfaceProvider interfaceProvider;

    public NetworkMonitor(NetworkInterfaceProvider interfaceProvider) {
        this.interfaceProvider = interfaceProvider;
    }

    public NetworkStatus check() {
        boolean online = false;
        List<String> hostAddresses = new ArrayList<>();

        for (NetworkInterfaceSnapshot iface : interfaceProvider.listInterfaces()) {
            if (!iface.up() || iface.loopback() || iface.virtual()) {
                continue;
            }
            for (InetAddress address : iface.addresses()) {
                if (!address.isLinkLocalAddress()) {
                    online = true;
                }
                if (address instanceof Inet4Address
                        && !address.isLoopbackAddress()
                        && !address.isLinkLocalAddress()
                        && address.isSiteLocalAddress()) {
                    hostAddresses.add(address.getHostAddress());
                }
            }
        }

        return new NetworkStatus(online, List.copyOf(hostAddresses));
    }
}
