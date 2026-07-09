package com.hddcloud.backend.web;

/** Thrown when a safely-resolved path does not point at an existing resource of the expected kind. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
