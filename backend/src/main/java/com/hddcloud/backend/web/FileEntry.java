package com.hddcloud.backend.web;

public record FileEntry(String name, boolean isDirectory, long sizeBytes, String lastModified) {
}
