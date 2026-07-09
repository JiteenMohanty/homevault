package com.hddcloud.backend.web;

/** Generic 400 for a request that's well-formed but violates an endpoint-specific precondition. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
