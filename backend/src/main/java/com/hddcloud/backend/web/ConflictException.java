package com.hddcloud.backend.web;

/** Generic 409 for an operation that collides with existing state (target already exists, folder not empty). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
