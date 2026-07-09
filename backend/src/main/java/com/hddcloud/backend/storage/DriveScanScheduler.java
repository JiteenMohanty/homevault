package com.hddcloud.backend.storage;

import com.hddcloud.backend.network.NetworkMonitor;
import com.hddcloud.backend.network.NetworkStatus;
import com.hddcloud.backend.network.NetworkStatusHolder;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls every 10 seconds for the cloud storage drive and for network reachability, keeping
 * {@link StorageRootHolder} and {@link NetworkStatusHolder} in sync. One scheduler, two checks.
 */
@Component
public class DriveScanScheduler {

    private static final Logger log = LoggerFactory.getLogger(DriveScanScheduler.class);

    private final DriveLocator driveLocator;
    private final StorageRootHolder rootHolder;
    private final NetworkMonitor networkMonitor;
    private final NetworkStatusHolder networkStatusHolder;

    public DriveScanScheduler(DriveLocator driveLocator, StorageRootHolder rootHolder,
                               NetworkMonitor networkMonitor, NetworkStatusHolder networkStatusHolder) {
        this.driveLocator = driveLocator;
        this.rootHolder = rootHolder;
        this.networkMonitor = networkMonitor;
        this.networkStatusHolder = networkStatusHolder;
    }

    @Scheduled(initialDelay = 0, fixedDelay = 10_000)
    public void scan() {
        scanStorage();
        scanNetwork();
    }

    private void scanStorage() {
        Optional<DriveLocation> located = driveLocator.locate();
        boolean wasOnline = rootHolder.getRoot().isPresent();

        if (located.isPresent()) {
            DriveLocation location = located.get();
            rootHolder.set(location.dataFolder(), location.label());
            if (!wasOnline) {
                log.info("Storage drive found: label={}, dataFolder={}", location.label(), location.dataFolder());
            }
        } else if (wasOnline) {
            rootHolder.clear();
            log.info("Storage drive lost");
        }
    }

    private void scanNetwork() {
        boolean wasOnline = networkStatusHolder.get().online();
        NetworkStatus current = networkMonitor.check();
        networkStatusHolder.set(current);

        if (current.online() && !wasOnline) {
            log.info("Network online: addresses={}", current.hostAddresses());
        } else if (!current.online() && wasOnline) {
            log.info("Network offline");
        }
    }
}
