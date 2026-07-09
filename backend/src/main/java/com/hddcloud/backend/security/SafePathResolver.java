package com.hddcloud.backend.security;

import com.hddcloud.backend.storage.StorageOfflineException;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The ONLY class allowed to turn user-supplied path strings into filesystem {@link Path}s.
 * Every endpoint that touches a file or folder must resolve through here first.
 *
 * <p>Algorithm: resolve the input against the current storage root, normalize, and verify
 * the result still starts with the root. For inputs that resolve to an existing file or
 * folder, additionally resolve the real (symlink-free) path and re-verify against the root's
 * real path, to defeat symlink escapes.
 */
@Component
public class SafePathResolver {

    private static final Logger log = LoggerFactory.getLogger(SafePathResolver.class);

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

    private Path reject(String offendingInput) {
        log.warn("Rejected path traversal attempt: {}", offendingInput);
        throw new AccessDeniedException(offendingInput);
    }
}
