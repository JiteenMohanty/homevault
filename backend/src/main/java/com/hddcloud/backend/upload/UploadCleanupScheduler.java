package com.hddcloud.backend.upload;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.FileTreeDeleter;
import com.hddcloud.backend.storage.StorageOfflineException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes upload scratch folders that haven't been touched in 24h. Scans the actual
 * {@code .uploads-tmp} directory on disk (by each subfolder's last-modified time) rather than
 * relying on in-memory {@link UploadSession} age, since sessions don't survive a server
 * restart but the filesystem - the source of truth here - does; this way an upload abandoned
 * right before a restart still gets cleaned up.
 */
@Component
public class UploadCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(UploadCleanupScheduler.class);
    private static final Duration STALE_THRESHOLD = Duration.ofHours(24);
    private static final long POLL_INTERVAL_MS = 3_600_000;

    private final SafePathResolver pathResolver;
    private final UploadSessionStore sessionStore;

    public UploadCleanupScheduler(SafePathResolver pathResolver, UploadSessionStore sessionStore) {
        this.pathResolver = pathResolver;
        this.sessionStore = sessionStore;
    }

    @Scheduled(initialDelay = POLL_INTERVAL_MS, fixedDelay = POLL_INTERVAL_MS)
    public void cleanupStaleUploads() {
        Path uploadsTmp;
        try {
            uploadsTmp = pathResolver.resolve(UploadSession.UPLOADS_TMP_FOLDER);
        } catch (StorageOfflineException e) {
            return;
        }
        if (!Files.isDirectory(uploadsTmp)) {
            return;
        }

        try (Stream<Path> children = Files.list(uploadsTmp)) {
            children.filter(Files::isDirectory).forEach(this::cleanupIfStale);
        } catch (IOException e) {
            log.info("Could not scan upload temp folder: {}", e.getMessage());
        }
    }

    private void cleanupIfStale(Path uploadDir) {
        try {
            Instant lastModified = Files.getLastModifiedTime(uploadDir).toInstant();
            if (lastModified.isBefore(Instant.now().minus(STALE_THRESHOLD))) {
                FileTreeDeleter.deleteRecursively(uploadDir);
                sessionStore.remove(uploadDir.getFileName().toString());
                log.info("Cleaned up stale upload directory {}", uploadDir.getFileName());
            }
        } catch (IOException e) {
            log.info("Could not clean up upload dir {}: {}", uploadDir, e.getMessage());
        }
    }
}
