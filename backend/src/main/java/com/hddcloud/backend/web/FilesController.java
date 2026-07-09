package com.hddcloud.backend.web;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.DriveLocator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FilesController {

    private final SafePathResolver pathResolver;

    public FilesController(SafePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @GetMapping("/api/files")
    public List<FileEntry> list(@RequestParam(required = false, defaultValue = "") String path) {
        Path resolved = pathResolver.resolve(path);

        if (!Files.isDirectory(resolved)) {
            throw new NotFoundException("Not a directory: " + path);
        }

        try (Stream<Path> children = Files.list(resolved)) {
            return children
                    .filter(this::isVisible)
                    .map(this::toEntry)
                    .sorted(Comparator.comparing((FileEntry e) -> !e.isDirectory())
                            .thenComparing(e -> e.name().toLowerCase()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean isVisible(Path child) {
        if (child.getFileName().toString().equals(DriveLocator.MARKER_FILE_NAME)) {
            return false;
        }
        try {
            return !Files.isHidden(child);
        } catch (IOException e) {
            return false;
        }
    }

    private FileEntry toEntry(Path child) {
        try {
            boolean isDirectory = Files.isDirectory(child);
            long sizeBytes = isDirectory ? 0L : Files.size(child);
            Instant lastModified = Files.getLastModifiedTime(child).toInstant();
            return new FileEntry(child.getFileName().toString(), isDirectory, sizeBytes, lastModified.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
