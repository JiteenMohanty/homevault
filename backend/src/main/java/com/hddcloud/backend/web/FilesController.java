package com.hddcloud.backend.web;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.FileTreeDeleter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
                    .filter(FileVisibility::isVisible)
                    .map(this::toEntry)
                    .sorted(Comparator.comparing((FileEntry e) -> !e.isDirectory())
                            .thenComparing(e -> e.name().toLowerCase()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PostMapping("/api/mkdir")
    public FileEntry mkdir(@RequestBody MkdirRequest request) {
        Path resolved = pathResolver.resolve(request.path());
        if (Files.exists(resolved)) {
            throw new ConflictException("Already exists: " + request.path());
        }
        try {
            Files.createDirectories(resolved);
            return FileEntry.of(resolved);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DeleteMapping("/api/files")
    public ResponseEntity<Void> delete(
            @RequestParam String path, @RequestParam(defaultValue = "false") boolean recursive) {
        if (path.isBlank()) {
            throw new BadRequestException("Cannot delete the storage root");
        }

        Path resolved = pathResolver.resolve(path);
        if (!Files.exists(resolved)) {
            throw new NotFoundException("Not found: " + path);
        }

        try {
            if (Files.isDirectory(resolved)) {
                boolean empty;
                try (Stream<Path> children = Files.list(resolved)) {
                    empty = children.findAny().isEmpty();
                }
                if (!empty && !recursive) {
                    throw new ConflictException("Folder is not empty: " + path);
                }
                FileTreeDeleter.deleteRecursively(resolved);
            } else {
                Files.delete(resolved);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/rename")
    public FileEntry rename(@RequestBody RenameRequest request) {
        String path = request.path();
        if (path == null || path.isBlank()) {
            throw new BadRequestException("Cannot rename the storage root");
        }

        Path resolved = pathResolver.resolve(path);
        if (!Files.exists(resolved)) {
            throw new NotFoundException("Not found: " + path);
        }

        String sanitizedNewName = pathResolver.sanitizeFilename(request.newName());
        String parentRelative = parentOf(path);
        String targetRelative = parentRelative.isBlank() ? sanitizedNewName : parentRelative + "/" + sanitizedNewName;
        Path target = pathResolver.resolve(targetRelative);

        if (Files.exists(target)) {
            throw new ConflictException("Target already exists: " + targetRelative);
        }

        try {
            Files.move(resolved, target);
            return FileEntry.of(target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private FileEntry toEntry(Path child) {
        try {
            return FileEntry.of(child);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String parentOf(String relativePath) {
        int lastSlash = relativePath.lastIndexOf('/');
        return lastSlash < 0 ? "" : relativePath.substring(0, lastSlash);
    }
}
