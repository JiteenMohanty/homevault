package com.hddcloud.backend.storage;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls for the cloud storage drive every 10 seconds and keeps {@link StorageRootHolder} in sync. */
@Component
public class DriveScanScheduler {

    private static final Logger log = LoggerFactory.getLogger(DriveScanScheduler.class);

    private final DriveLocator driveLocator;
    private final StorageRootHolder rootHolder;

    public DriveScanScheduler(DriveLocator driveLocator, StorageRootHolder rootHolder) {
        this.driveLocator = driveLocator;
        this.rootHolder = rootHolder;
    }

    @Scheduled(initialDelay = 0, fixedDelay = 10_000)
    public void scan() {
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
}
