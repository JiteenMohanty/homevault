package com.hddcloud.backend.upload;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.FileTreeDeleter;
import com.hddcloud.backend.web.BadRequestException;
import com.hddcloud.backend.web.ConflictException;
import com.hddcloud.backend.web.FileEntry;
import com.hddcloud.backend.web.NotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import org.springframework.stereotype.Component;

/**
 * Business logic for the chunked upload protocol: init a session, stream chunks to a private
 * scratch folder inside {@code .uploads-tmp} on the same volume as the storage root, then
 * assemble and atomically move the finished file into place on completion.
 */
@Component
public class UploadService {

    private final SafePathResolver pathResolver;
    private final UploadSessionStore sessionStore;

    public UploadService(SafePathResolver pathResolver, UploadSessionStore sessionStore) {
        this.pathResolver = pathResolver;
        this.sessionStore = sessionStore;
    }

    public UploadSession init(String directoryPath, String rawFileName, long totalSizeBytes, long chunkSizeBytes) {
        if (totalSizeBytes < 0 || chunkSizeBytes <= 0) {
            throw new BadRequestException("totalSizeBytes must be >= 0 and chunkSizeBytes must be > 0");
        }

        String normalizedDir = directoryPath == null ? "" : directoryPath;
        Path dir = pathResolver.resolve(normalizedDir);
        if (!Files.isDirectory(dir)) {
            throw new NotFoundException("Not a directory: " + normalizedDir);
        }

        String sanitizedName = pathResolver.sanitizeFilename(rawFileName);
        UploadSession session = sessionStore.create(normalizedDir, sanitizedName, totalSizeBytes, chunkSizeBytes);

        Path tempDir = pathResolver.resolve(session.tempDirRelativePath());
        try {
            Files.createDirectories(tempDir);
        } catch (IOException e) {
            sessionStore.remove(session.uploadId());
            throw new UncheckedIOException(e);
        }
        return session;
    }

    public UploadSession writeChunk(String uploadId, int index, InputStream body) {
        UploadSession session = getSessionOrThrow(uploadId);
        if (index < 0 || index >= session.totalChunks()) {
            throw new BadRequestException("Chunk index out of range: " + index);
        }

        Path chunkFile = pathResolver.resolve(session.chunkRelativePath(index));
        try {
            Files.copy(body, chunkFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        session.markChunkReceived(index);
        return session;
    }

    public UploadSession status(String uploadId) {
        return getSessionOrThrow(uploadId);
    }

    public FileEntry complete(String uploadId, boolean overwrite) {
        UploadSession session = getSessionOrThrow(uploadId);
        if (!session.isComplete()) {
            throw new BadRequestException("Upload " + uploadId + " is missing chunks");
        }

        Path target = pathResolver.resolve(session.targetRelativePath());
        if (Files.exists(target) && !overwrite) {
            throw new ConflictException("Target already exists: " + session.targetRelativePath());
        }

        Path tempDir = pathResolver.resolve(session.tempDirRelativePath());
        Path assembled = tempDir.resolve("assembled");
        try {
            assembleChunks(session, assembled);
            moveIntoPlace(assembled, target, overwrite);
            FileTreeDeleter.deleteRecursively(tempDir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            sessionStore.remove(uploadId);
        }

        try {
            return FileEntry.of(target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void assembleChunks(UploadSession session, Path assembled) throws IOException {
        try (OutputStream out = Files.newOutputStream(assembled, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            for (int i = 0; i < session.totalChunks(); i++) {
                Path chunkFile = pathResolver.resolve(session.chunkRelativePath(i));
                Files.copy(chunkFile, out);
            }
        }
    }

    private void moveIntoPlace(Path assembled, Path target, boolean overwrite) throws IOException {
        if (overwrite) {
            Files.move(assembled, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        try {
            Files.move(assembled, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (FileAlreadyExistsException e) {
            throw new ConflictException("Target already exists: " + target);
        }
    }

    private UploadSession getSessionOrThrow(String uploadId) {
        return sessionStore.get(uploadId).orElseThrow(() -> new NotFoundException("Unknown upload: " + uploadId));
    }
}
