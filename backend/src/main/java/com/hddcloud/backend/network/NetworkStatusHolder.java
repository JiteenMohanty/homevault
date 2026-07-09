package com.hddcloud.backend.network;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/** Holds the most recently polled {@link NetworkStatus}. Read by {@link com.hddcloud.backend.web.StatusController}. */
@Component
public class NetworkStatusHolder {

    private final AtomicReference<NetworkStatus> status = new AtomicReference<>(NetworkStatus.OFFLINE);

    public NetworkStatus get() {
        return status.get();
    }

    public void set(NetworkStatus newStatus) {
        status.set(newStatus);
    }
}
