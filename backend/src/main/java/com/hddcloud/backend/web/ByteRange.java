package com.hddcloud.backend.web;

/** An inclusive byte range, e.g. bytes 0-99 of a file. */
public record ByteRange(long start, long end) {

    public long length() {
        return end - start + 1;
    }
}
