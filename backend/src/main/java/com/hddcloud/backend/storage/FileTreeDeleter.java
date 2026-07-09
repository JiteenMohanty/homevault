package com.hddcloud.backend.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Best-effort recursive delete: an entry that fails to delete (locked file, permission issue)
 * is logged and skipped rather than aborting the whole tree, matching the "skip and continue"
 * philosophy already used for zip export.
 */
public final class FileTreeDeleter {

    private static final Logger log = LoggerFactory.getLogger(FileTreeDeleter.class);

    private FileTreeDeleter() {
    }

    public static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(FileTreeDeleter::deleteQuietly);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.delete(path);
        } catch (IOException e) {
            log.info("Could not delete {}: {}", path, e.getMessage());
        }
    }
}
