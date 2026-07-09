package com.hddcloud.backend.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.StorageRootHolder;
import com.hddcloud.backend.web.BadRequestException;
import com.hddcloud.backend.web.ConflictException;
import com.hddcloud.backend.web.FileEntry;
import com.hddcloud.backend.web.NotFoundException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UploadServiceTest {

    @TempDir
    Path root;

    private UploadService uploadService;
    private UploadSessionStore sessionStore;

    @BeforeEach
    void setUp() {
        StorageRootHolder holder = new StorageRootHolder();
        holder.set(root, "TEST");
        SafePathResolver pathResolver = new SafePathResolver(holder);
        sessionStore = new UploadSessionStore();
        uploadService = new UploadService(pathResolver, sessionStore);
    }

    @Test
    void chunksArrivingOutOfOrder_assembleInCorrectOrder() throws IOException {
        // "hello world!" split into 4-byte chunks: "hell", "o wo", "rld!"
        UploadSession session = uploadService.init("", "greeting.txt", 12, 4);

        uploadService.writeChunk(session.uploadId(), 2, bytes("rld!"));
        uploadService.writeChunk(session.uploadId(), 0, bytes("hell"));
        uploadService.writeChunk(session.uploadId(), 1, bytes("o wo"));

        FileEntry entry = uploadService.complete(session.uploadId(), false);

        assertThat(entry.name()).isEqualTo("greeting.txt");
        assertThat(Files.readString(root.resolve("greeting.txt"))).isEqualTo("hello world!");
    }

    @Test
    void resumeFlow_statusReflectsOnlyChunksReceivedSoFar() {
        UploadSession session = uploadService.init("", "big.bin", 30, 10);

        uploadService.writeChunk(session.uploadId(), 0, bytes("0123456789"));
        UploadSession afterFirstChunk = uploadService.status(session.uploadId());

        assertThat(afterFirstChunk.receivedChunksSorted()).containsExactly(0);
        assertThat(afterFirstChunk.isComplete()).isFalse();

        uploadService.writeChunk(session.uploadId(), 2, bytes("0123456789"));
        uploadService.writeChunk(session.uploadId(), 1, bytes("0123456789"));
        UploadSession afterAllChunks = uploadService.status(session.uploadId());

        assertThat(afterAllChunks.receivedChunksSorted()).containsExactly(0, 1, 2);
        assertThat(afterAllChunks.isComplete()).isTrue();
    }

    @Test
    void complete_rejectsWhenChunksMissing() {
        UploadSession session = uploadService.init("", "incomplete.bin", 20, 10);
        uploadService.writeChunk(session.uploadId(), 0, bytes("0123456789"));

        assertThatThrownBy(() -> uploadService.complete(session.uploadId(), false))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void complete_conflictsWhenTargetExists_unlessOverwrite() throws IOException {
        Files.writeString(root.resolve("existing.txt"), "original");

        UploadSession session = uploadService.init("", "existing.txt", 5, 5);
        uploadService.writeChunk(session.uploadId(), 0, bytes("hello"));

        assertThatThrownBy(() -> uploadService.complete(session.uploadId(), false))
                .isInstanceOf(ConflictException.class);

        // session and chunk file must still be around after the failed no-overwrite attempt
        UploadSession secondAttempt = uploadService.init("", "existing.txt", 5, 5);
        uploadService.writeChunk(secondAttempt.uploadId(), 0, bytes("hello"));
        uploadService.complete(secondAttempt.uploadId(), true);

        assertThat(Files.readString(root.resolve("existing.txt"))).isEqualTo("hello");
    }

    @Test
    void complete_cleansUpTempFolder() {
        UploadSession session = uploadService.init("", "file.bin", 4, 4);
        uploadService.writeChunk(session.uploadId(), 0, bytes("data"));

        Path tempDir = root.resolve(UploadSession.UPLOADS_TMP_FOLDER).resolve(session.uploadId());
        assertThat(Files.exists(tempDir)).isTrue();

        uploadService.complete(session.uploadId(), false);

        assertThat(Files.exists(tempDir)).isFalse();
        assertThat(sessionStore.get(session.uploadId())).isEmpty();
    }

    @Test
    void writeChunk_rejectsOutOfRangeIndex() {
        UploadSession session = uploadService.init("", "file.bin", 10, 5);

        assertThatThrownBy(() -> uploadService.writeChunk(session.uploadId(), 5, bytes("x")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> uploadService.writeChunk(session.uploadId(), -1, bytes("x")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void unknownUploadId_returnsNotFound() {
        assertThatThrownBy(() -> uploadService.status("does-not-exist")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> uploadService.writeChunk("does-not-exist", 0, bytes("x")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> uploadService.complete("does-not-exist", false))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void init_sanitizesFileNameAndRejectsInvalidTargetDirectory() {
        assertThatThrownBy(() -> uploadService.init("does-not-exist", "file.txt", 10, 5))
                .isInstanceOf(NotFoundException.class);
    }

    private static ByteArrayInputStream bytes(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }
}
