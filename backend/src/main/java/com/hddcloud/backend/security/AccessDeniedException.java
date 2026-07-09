package com.hddcloud.backend.security;

/** Thrown by {@link SafePathResolver} when user input would resolve outside the storage root. */
public class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String offendingInput) {
        super("Access denied for path: " + offendingInput);
    }
}
