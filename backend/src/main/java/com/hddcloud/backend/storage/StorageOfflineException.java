package com.hddcloud.backend.storage;

/** Thrown when a file API is called while no storage drive is detected. */
public class StorageOfflineException extends RuntimeException {

    public StorageOfflineException() {
        super("Storage drive is not currently available");
    }
}
