package com.hddcloud.backend.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

@Component
public class DefaultVolumeLabelResolver implements VolumeLabelResolver {

    @Override
    public String resolve(Path root) throws IOException {
        return Files.getFileStore(root).name();
    }
}
