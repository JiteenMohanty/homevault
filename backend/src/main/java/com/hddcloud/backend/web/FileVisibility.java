package com.hddcloud.backend.web;

import com.hddcloud.backend.storage.DriveLocator;
import com.hddcloud.backend.upload.UploadSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Shared "should this appear to the client" check used by directory listing and zip export. */
public final class FileVisibility {

    private FileVisibility() {
    }

    public static boolean isVisible(Path path) {
        String name = path.getFileName().toString();
        if (name.equals(DriveLocator.MARKER_FILE_NAME) || name.equals(UploadSession.UPLOADS_TMP_FOLDER)) {
            return false;
        }
        try {
            return !Files.isHidden(path);
        } catch (IOException e) {
            return false;
        }
    }
}
