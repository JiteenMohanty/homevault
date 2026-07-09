package com.hddcloud.backend.web;

import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StatusController {

    private static final Logger log = LoggerFactory.getLogger(StatusController.class);

    private final StorageRootHolder rootHolder;

    public StatusController(StorageRootHolder rootHolder) {
        this.rootHolder = rootHolder;
    }

    @GetMapping("/api/status")
    public StatusResponse status() {
        return rootHolder.getRoot()
                .flatMap(this::tryDescribeOnline)
                .orElseGet(StatusResponse::offline);
    }

    private Optional<StatusResponse> tryDescribeOnline(Path root) {
        try {
            FileStore fileStore = Files.getFileStore(root);
            String label = rootHolder.getLabel().orElse(fileStore.name());
            return Optional.of(StatusResponse.online(label, fileStore.getUsableSpace(), fileStore.getTotalSpace()));
        } catch (IOException e) {
            log.info("Storage root became unreadable while building status: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
