package com.hddcloud.backend.storage;

import java.nio.file.Path;

/** A successfully located and verified storage drive. */
public record DriveLocation(Path dataFolder, String label) {
}
