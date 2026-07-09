package com.hddcloud.backend.security;

import com.hddcloud.backend.storage.StorageOfflineException;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The ONLY class allowed to turn user-supplied path or filename strings into filesystem
 * {@link Path}s (or path components). Every endpoint that touches a file or folder must
 * resolve through here first.
 *
 * <p>Algorithm: resolve the input against the current storage root, normalize, and verify
 * the result still starts with the root. For inputs that resolve to an existing file or
 * folder, additionally resolve the real (symlink-free) path and re-verify against the root's
 * real path, to defeat symlink escapes.
 */
@Component
public class SafePathResolver {

    private static final Logger log = LoggerFactory.getLogger(SafePathResolver.class);

    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private final StorageRootHolder rootHolder;

    public SafePathResolver(StorageRootHolder rootHolder) {
        this.rootHolder = rootHolder;
    }

    public Path resolve(String relativePath) {
        Path root = rootHolder.getRoot().orElseThrow(StorageOfflineException::new);
        String input = relativePath == null ? "" : relativePath;

        if (input.indexOf('\0') >= 0) {
            return reject(input);
        }

        Path candidate;
        try {
            candidate = root.resolve(input).normalize();
        } catch (InvalidPathException e) {
            return reject(input);
        }

        if (!candidate.startsWith(root)) {
            return reject(input);
        }

        if (Files.exists(candidate)) {
            try {
                if (!candidate.toRealPath().startsWith(root.toRealPath())) {
                    return reject(input);
                }
            } catch (IOException e) {
                return reject(input);
            }
        }

        return candidate;
    }

    /**
     * Reduces an untrusted filename to a bare, safe basename: any directory components or
     * traversal segments are silently discarded (only the last path element is kept), then
     * the result is rejected outright if it's empty, "." or "..", ends in a dot/space (both
     * problematic on Windows), or is a reserved device name (CON, COM1, etc. - matched
     * case-insensitively and regardless of extension, since Windows reserves the device name
     * regardless of what follows the dot).
     */
    public String sanitizeFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.indexOf('\0') >= 0) {
            throw new InvalidFilenameException(String.valueOf(rawFilename));
        }

        String candidate;
        try {
            Path fileNamePart = Path.of(rawFilename).getFileName();
            candidate = fileNamePart == null ? "" : fileNamePart.toString();
        } catch (InvalidPathException e) {
            throw new InvalidFilenameException(rawFilename);
        }

        if (candidate.isBlank() || candidate.equals(".") || candidate.equals("..")) {
            throw new InvalidFilenameException(rawFilename);
        }
        if (candidate.endsWith(".") || candidate.endsWith(" ")) {
            throw new InvalidFilenameException(rawFilename);
        }

        String baseName = candidate.contains(".") ? candidate.substring(0, candidate.indexOf('.')) : candidate;
        if (WINDOWS_RESERVED_NAMES.contains(baseName.toUpperCase(Locale.ROOT))) {
            throw new InvalidFilenameException(rawFilename);
        }

        return candidate;
    }

    private Path reject(String offendingInput) {
        log.warn("Rejected path traversal attempt: {}", offendingInput);
        throw new AccessDeniedException(offendingInput);
    }
}
