package com.hddcloud.backend.web;

import com.hddcloud.backend.network.NetworkStatus;
import com.hddcloud.backend.network.NetworkStatusHolder;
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
    private final NetworkStatusHolder networkStatusHolder;

    public StatusController(StorageRootHolder rootHolder, NetworkStatusHolder networkStatusHolder) {
        this.rootHolder = rootHolder;
        this.networkStatusHolder = networkStatusHolder;
    }

    @GetMapping("/api/status")
    public StatusResponse status() {
        NetworkStatus network = networkStatusHolder.get();
        String networkState = network.online() ? "ONLINE" : "OFFLINE";

        return rootHolder.getRoot()
                .flatMap(this::tryDescribeStorage)
                .map(storage -> StatusResponse.online(
                        storage.label(), storage.freeBytes(), storage.totalBytes(), networkState, network.hostAddresses()))
                .orElseGet(() -> StatusResponse.offline(networkState, network.hostAddresses()));
    }

    private Optional<StorageInfo> tryDescribeStorage(Path root) {
        try {
            FileStore fileStore = Files.getFileStore(root);
            String label = rootHolder.getLabel().orElse(fileStore.name());
            return Optional.of(new StorageInfo(label, fileStore.getUsableSpace(), fileStore.getTotalSpace()));
        } catch (IOException e) {
            log.info("Storage root became unreadable while building status: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private record StorageInfo(String label, long freeBytes, long totalBytes) {
    }
}
