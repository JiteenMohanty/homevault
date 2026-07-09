package com.hddcloud.backend.web;

import com.hddcloud.backend.storage.DriveLocator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared "should this appear to the client" check used by directory listing and zip export. */
public final class FileVisibility {

    private FileVisibility() {
    }

    public static boolean isVisible(Path path) {
        if (path.getFileName().toString().equals(DriveLocator.MARKER_FILE_NAME)) {
            return false;
        }
        try {
            return !Files.isHidden(path);
        } catch (IOException e) {
            return false;
        }
    }
}
