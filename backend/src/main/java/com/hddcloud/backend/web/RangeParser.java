package com.hddcloud.backend.web;

import java.util.Optional;

/**
 * Parses an HTTP {@code Range} header value for a single byte range (the common case for
 * video scrubbing and resumable downloads - multi-range/multipart responses aren't supported).
 * A missing or syntactically invalid header is treated as "no range" (serve the whole file);
 * a syntactically valid range that falls outside the file's size throws
 * {@link RangeNotSatisfiableException} so the caller can respond 416.
 */
public final class RangeParser {

    private static final String PREFIX = "bytes=";

    private RangeParser() {
    }

    public static Optional<ByteRange> parse(String headerValue, long fileSize) {
        if (headerValue == null) {
            return Optional.empty();
        }

        String value = headerValue.trim();
        if (!value.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return Optional.empty();
        }

        String spec = value.substring(PREFIX.length());
        int comma = spec.indexOf(',');
        if (comma >= 0) {
            spec = spec.substring(0, comma);
        }
        spec = spec.trim();

        int dash = spec.indexOf('-');
        if (dash < 0) {
            return Optional.empty();
        }

        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();

        long start;
        long end;
        try {
            if (startPart.isEmpty()) {
                if (endPart.isEmpty()) {
                    return Optional.empty();
                }
                long suffixLength = Long.parseLong(endPart);
                if (suffixLength <= 0) {
                    return Optional.empty();
                }
                start = Math.max(0, fileSize - suffixLength);
                end = fileSize - 1;
            } else {
                start = Long.parseLong(startPart);
                end = endPart.isEmpty() ? fileSize - 1 : Long.parseLong(endPart);
            }
        } catch (NumberFormatException e) {
            return Optional.empty();
        }

        if (start < 0 || end < start) {
            return Optional.empty();
        }
        if (start >= fileSize) {
            throw new RangeNotSatisfiableException(fileSize);
        }

        return Optional.of(new ByteRange(start, Math.min(end, fileSize - 1)));
    }
}
