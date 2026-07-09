package com.hddcloud.backend.network;

import java.net.InetAddress;
import java.util.List;

/**
 * The subset of {@link java.net.NetworkInterface} state that {@link NetworkMonitor} needs,
 * captured as a plain value so tests can fake interfaces without real network hardware.
 */
public record NetworkInterfaceSnapshot(boolean up, boolean loopback, boolean virtual, List<InetAddress> addresses) {
}
