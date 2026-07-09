package com.hddcloud.backend.upload;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class UploadSessionStore {

    private final Map<String, UploadSession> sessions = new ConcurrentHashMap<>();

    public UploadSession create(String directoryPath, String fileName, long totalSizeBytes, long chunkSizeBytes) {
        String uploadId = UUID.randomUUID().toString();
        UploadSession session = new UploadSession(uploadId, directoryPath, fileName, totalSizeBytes, chunkSizeBytes, Instant.now());
        sessions.put(uploadId, session);
        return session;
    }

    public Optional<UploadSession> get(String uploadId) {
        return Optional.ofNullable(sessions.get(uploadId));
    }

    public void remove(String uploadId) {
        sessions.remove(uploadId);
    }
}
