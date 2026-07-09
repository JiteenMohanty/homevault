package com.hddcloud.backend.storage;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * Holds the currently detected storage root (the CloudData folder on the HDD), if any.
 * Read by {@link com.hddcloud.backend.web.StatusController} and, from Part 2 onward,
 * by SafePathResolver.
 */
@Component
public class StorageRootHolder {

    private final AtomicReference<Path> root = new AtomicReference<>();
    private final AtomicReference<String> label = new AtomicReference<>();

    public Optional<Path> getRoot() {
        return Optional.ofNullable(root.get());
    }

    public Optional<String> getLabel() {
        return Optional.ofNullable(label.get());
    }

    public void set(Path newRoot, String newLabel) {
        root.set(newRoot);
        label.set(newLabel);
    }

    public void clear() {
        root.set(null);
        label.set(null);
    }
}
