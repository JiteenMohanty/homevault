package com.hddcloud.backend.network;

import java.util.List;

/** Current network reachability: whether any usable interface is up, and its LAN addresses. */
public record NetworkStatus(boolean online, List<String> hostAddresses) {

    public static final NetworkStatus OFFLINE = new NetworkStatus(false, List.of());
}
