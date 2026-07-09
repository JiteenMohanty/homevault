package com.hddcloud.backend.storage;

import java.nio.file.Path;
import java.util.List;

/**
 * Supplies the set of filesystem roots to scan for the cloud storage drive.
 * Abstracted so tests can substitute temp directories instead of real OS drive roots.
 */
public interface RootDirectoryProvider {

    List<Path> listRoots();
}
