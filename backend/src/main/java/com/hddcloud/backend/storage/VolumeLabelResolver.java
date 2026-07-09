package com.hddcloud.backend.storage;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Resolves the volume label for a filesystem root. Abstracted so tests can fake a
 * label for a temp directory, which has no real volume label of its own.
 */
public interface VolumeLabelResolver {

    String resolve(Path root) throws IOException;
}
