package com.hddcloud.backend.security;

/** Thrown by {@link SafePathResolver#sanitizeFilename} for a filename that can't be made safe. */
public class InvalidFilenameException extends RuntimeException {

    public InvalidFilenameException(String offendingInput) {
        super("Invalid filename: " + offendingInput);
    }
}
