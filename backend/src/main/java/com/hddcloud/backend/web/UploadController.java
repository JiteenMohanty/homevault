package com.hddcloud.backend.web;

import com.hddcloud.backend.upload.UploadService;
import com.hddcloud.backend.upload.UploadSession;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/upload")
public class UploadController {

    private final UploadService uploadService;

    public UploadController(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    @PostMapping("/init")
    public UploadStatusResponse init(@RequestBody UploadInitRequest request) {
        UploadSession session = uploadService.init(
                request.path(), request.fileName(), request.totalSizeBytes(), request.chunkSizeBytes());
        return toStatusResponse(session);
    }

    @PutMapping("/{uploadId}/chunk/{index}")
    public UploadStatusResponse uploadChunk(
            @PathVariable String uploadId, @PathVariable int index, HttpServletRequest request) {
        InputStream body;
        try {
            body = request.getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        UploadSession session = uploadService.writeChunk(uploadId, index, body);
        return toStatusResponse(session);
    }

    @PostMapping("/{uploadId}/complete")
    public FileEntry complete(@PathVariable String uploadId, @RequestParam(defaultValue = "false") boolean overwrite) {
        return uploadService.complete(uploadId, overwrite);
    }

    @GetMapping("/{uploadId}")
    public UploadStatusResponse status(@PathVariable String uploadId) {
        return toStatusResponse(uploadService.status(uploadId));
    }

    private UploadStatusResponse toStatusResponse(UploadSession session) {
        return new UploadStatusResponse(
                session.uploadId(),
                session.isComplete() ? "READY" : "IN_PROGRESS",
                session.receivedChunksSorted(),
                session.totalChunks());
    }
}
