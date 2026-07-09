package com.hddcloud.backend.upload;

import static org.assertj.core.api.Assertions.assertThat;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UploadCleanupSchedulerTest {

    @TempDir
    Path root;

    private UploadCleanupScheduler scheduler;
    private UploadSessionStore sessionStore;
    private Path uploadsTmp;

    @BeforeEach
    void setUp() throws IOException {
        StorageRootHolder holder = new StorageRootHolder();
        holder.set(root, "TEST");
        SafePathResolver pathResolver = new SafePathResolver(holder);
        sessionStore = new UploadSessionStore();
        scheduler = new UploadCleanupScheduler(pathResolver, sessionStore);
        uploadsTmp = Files.createDirectories(root.resolve(UploadSession.UPLOADS_TMP_FOLDER));
    }

    @Test
    void deletesUploadDirsOlderThan24Hours() throws IOException {
        Path stale = touchUploadDir("stale-upload", Instant.now().minus(25, ChronoUnit.HOURS));
        Path fresh = touchUploadDir("fresh-upload", Instant.now());

        scheduler.cleanupStaleUploads();

        assertThat(Files.exists(stale)).isFalse();
        assertThat(Files.exists(fresh)).isTrue();
    }

    @Test
    void removesInMemorySession_forCleanedUpUpload() throws IOException {
        UploadSession session = sessionStore.create("", "file.txt", 10, 5);
        touchUploadDir(session.uploadId(), Instant.now().minus(25, ChronoUnit.HOURS));

        scheduler.cleanupStaleUploads();

        assertThat(sessionStore.get(session.uploadId())).isEmpty();
    }

    @Test
    void doesNothing_whenUploadsTmpFolderMissing() throws IOException {
        Files.delete(uploadsTmp);

        scheduler.cleanupStaleUploads();
        // no exception - that's the assertion
    }

    private Path touchUploadDir(String uploadId, Instant lastModified) throws IOException {
        Path dir = Files.createDirectories(uploadsTmp.resolve(uploadId));
        Files.writeString(dir.resolve("chunk-0"), "data");
        Files.setLastModifiedTime(dir, FileTime.from(lastModified));
        return dir;
    }
}
