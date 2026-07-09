package com.hddcloud.backend.upload;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks one in-progress chunked upload. Held only in memory ({@link UploadSessionStore}) -
 * the chunk part-files on disk are the durable record; the session is just coordination state
 * for the client's current upload attempt. A network drop and resume within the same process
 * lifetime works; a full server restart does not preserve the session (see
 * {@link UploadCleanupScheduler}, which cleans up orphaned temp folders by disk timestamp
 * regardless of whether a session object survived).
 */
public final class UploadSession {

    public static final String UPLOADS_TMP_FOLDER = ".uploads-tmp";

    private final String uploadId;
    private final String directoryPath;
    private final String fileName;
    private final long totalSizeBytes;
    private final long chunkSizeBytes;
    private final int totalChunks;
    private final Instant createdAt;
    private final Set<Integer> receivedChunks = ConcurrentHashMap.newKeySet();

    public UploadSession(String uploadId, String directoryPath, String fileName,
                          long totalSizeBytes, long chunkSizeBytes, Instant createdAt) {
        this.uploadId = uploadId;
        this.directoryPath = directoryPath;
        this.fileName = fileName;
        this.totalSizeBytes = totalSizeBytes;
        this.chunkSizeBytes = chunkSizeBytes;
        this.totalChunks = (int) Math.ceil((double) totalSizeBytes / chunkSizeBytes);
        this.createdAt = createdAt;
    }

    public String uploadId() {
        return uploadId;
    }

    public long totalSizeBytes() {
        return totalSizeBytes;
    }

    public int totalChunks() {
        return totalChunks;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public void markChunkReceived(int index) {
        receivedChunks.add(index);
    }

    public List<Integer> receivedChunksSorted() {
        return receivedChunks.stream().sorted().toList();
    }

    public boolean isComplete() {
        return receivedChunks.size() >= totalChunks;
    }

    /** Relative path (from the storage root) of the final assembled file's destination. */
    public String targetRelativePath() {
        return directoryPath.isBlank() ? fileName : directoryPath + "/" + fileName;
    }

    /** Relative path of this upload's private scratch folder inside {@link #UPLOADS_TMP_FOLDER}. */
    public String tempDirRelativePath() {
        return UPLOADS_TMP_FOLDER + "/" + uploadId;
    }

    public String chunkRelativePath(int index) {
        return tempDirRelativePath() + "/chunk-" + index;
    }
}
