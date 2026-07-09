package com.hddcloud.backend.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

public record FileEntry(String name, boolean isDirectory, long sizeBytes, String lastModified) {

    public static FileEntry of(Path path) throws IOException {
        boolean isDirectory = Files.isDirectory(path);
        long sizeBytes = isDirectory ? 0L : Files.size(path);
        Instant lastModified = Files.getLastModifiedTime(path).toInstant();
        return new FileEntry(path.getFileName().toString(), isDirectory, sizeBytes, lastModified.toString());
    }
}
