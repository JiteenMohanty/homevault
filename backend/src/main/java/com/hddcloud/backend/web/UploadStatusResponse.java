package com.hddcloud.backend.web;

import java.util.List;

public record UploadStatusResponse(String uploadId, String status, List<Integer> receivedChunks, int totalChunks) {
}
