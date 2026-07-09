package com.hddcloud.backend.web;

/** Thrown when a syntactically valid Range header can't be satisfied by the file's size. */
public class RangeNotSatisfiableException extends RuntimeException {

    private final long totalSize;

    public RangeNotSatisfiableException(long totalSize) {
        super("Range not satisfiable for a resource of size " + totalSize);
        this.totalSize = totalSize;
    }

    public long totalSize() {
        return totalSize;
    }
}
