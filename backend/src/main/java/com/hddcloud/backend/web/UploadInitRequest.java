package com.hddcloud.backend.web;

public record UploadInitRequest(String path, String fileName, long totalSizeBytes, long chunkSizeBytes) {
}
