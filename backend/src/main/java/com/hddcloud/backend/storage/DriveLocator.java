package com.hddcloud.backend.storage;

import com.hddcloud.backend.config.StorageProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Scans filesystem roots for the cloud storage drive: a volume whose label matches
 * configuration and whose root contains a marker file with the expected UUID.
 * Never throws for a missing/unplugged drive or an unreadable root - callers get
 * an empty result and the next root (if any) is still tried.
 */
@Component
public class DriveLocator {

    private static final Logger log = LoggerFactory.getLogger(DriveLocator.class);

    /** Also used to hide the marker file from directory listings, should it ever appear inside the data folder. */
    public static final String MARKER_FILE_NAME = ".cloudstorage-id";

    private final RootDirectoryProvider rootDirectoryProvider;
    private final VolumeLabelResolver volumeLabelResolver;
    private final StorageProperties properties;

    public DriveLocator(RootDirectoryProvider rootDirectoryProvider,
                         VolumeLabelResolver volumeLabelResolver,
                         StorageProperties properties) {
        this.rootDirectoryProvider = rootDirectoryProvider;
        this.volumeLabelResolver = volumeLabelResolver;
        this.properties = properties;
    }

    public Optional<DriveLocation> locate() {
        List<Path> roots = rootDirectoryProvider.listRoots();
        for (Path root : roots) {
            Optional<DriveLocation> match = tryRoot(root);
            if (match.isPresent()) {
                return match;
            }
        }
        return Optional.empty();
    }

    private Optional<DriveLocation> tryRoot(Path root) {
        try {
            String label = volumeLabelResolver.resolve(root);
            if (label == null || !label.equalsIgnoreCase(properties.volumeLabel())) {
                return Optional.empty();
            }

            Path markerPath = root.resolve(MARKER_FILE_NAME);
            if (!Files.isRegularFile(markerPath)) {
                return Optional.empty();
            }

            String markerContent = Files.readString(markerPath).trim();
            if (!markerContent.equalsIgnoreCase(properties.markerUuid())) {
                log.warn("Marker file at {} has an unexpected UUID; ignoring drive", markerPath);
                return Optional.empty();
            }

            Path dataFolder = root.resolve(properties.dataFolder());
            if (!Files.isDirectory(dataFolder)) {
                Files.createDirectories(dataFolder);
                log.info("Created missing data folder at {}", dataFolder);
            }

            return Optional.of(new DriveLocation(dataFolder, label));
        } catch (IOException e) {
            log.info("Could not inspect root {}: {}", root, e.getMessage());
            return Optional.empty();
        }
    }
}
