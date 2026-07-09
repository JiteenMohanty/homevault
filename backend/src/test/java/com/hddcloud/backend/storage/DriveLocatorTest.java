package com.hddcloud.backend.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.hddcloud.backend.config.StorageProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DriveLocatorTest {

    private static final String VOLUME_LABEL = "CLOUDHDD";
    private static final String MARKER_UUID = "11111111-1111-1111-1111-111111111111";

    private final StorageProperties properties = new StorageProperties(VOLUME_LABEL, MARKER_UUID, "CloudData");

    @Test
    void locatesDrive_whenLabelAndMarkerMatch(@TempDir Path root) throws IOException {
        writeMarker(root, MARKER_UUID);
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, VOLUME_LABEL);
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        Optional<DriveLocation> located = locator.locate();

        assertThat(located).isPresent();
        assertThat(located.get().label()).isEqualTo(VOLUME_LABEL);
        assertThat(located.get().dataFolder()).isEqualTo(root.resolve("CloudData"));
    }

    @Test
    void createsDataFolder_whenMissing(@TempDir Path root) throws IOException {
        writeMarker(root, MARKER_UUID);
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, VOLUME_LABEL);
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        Optional<DriveLocation> located = locator.locate();

        assertThat(located).isPresent();
        assertThat(Files.isDirectory(root.resolve("CloudData"))).isTrue();
    }

    @Test
    void returnsEmpty_whenLabelMismatch(@TempDir Path root) throws IOException {
        writeMarker(root, MARKER_UUID);
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, "SOME_OTHER_DRIVE");
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        assertThat(locator.locate()).isEmpty();
    }

    @Test
    void returnsEmpty_whenMarkerFileMissing(@TempDir Path root) {
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, VOLUME_LABEL);
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        assertThat(locator.locate()).isEmpty();
    }

    @Test
    void returnsEmpty_whenMarkerUuidMismatch(@TempDir Path root) throws IOException {
        writeMarker(root, "99999999-9999-9999-9999-999999999999");
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, VOLUME_LABEL);
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        assertThat(locator.locate()).isEmpty();
    }

    @Test
    void skipsUnreadableRoot_andContinuesToNextRoot(@TempDir Path badRoot, @TempDir Path goodRoot) throws IOException {
        writeMarker(goodRoot, MARKER_UUID);
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.markUnreadable(badRoot);
        labels.setLabel(goodRoot, VOLUME_LABEL);
        DriveLocator locator = new DriveLocator(
                new FakeRootDirectoryProvider(List.of(badRoot, goodRoot)), labels, properties);

        Optional<DriveLocation> located = locator.locate();

        assertThat(located).isPresent();
        assertThat(located.get().dataFolder()).isEqualTo(goodRoot.resolve("CloudData"));
    }

    @Test
    void returnsEmpty_whenNoRootsMatch(@TempDir Path root) {
        FakeVolumeLabelResolver labels = new FakeVolumeLabelResolver();
        labels.setLabel(root, "UNRELATED");
        DriveLocator locator = new DriveLocator(new FakeRootDirectoryProvider(List.of(root)), labels, properties);

        assertThat(locator.locate()).isEmpty();
    }

    private static void writeMarker(Path root, String uuid) throws IOException {
        Files.writeString(root.resolve(".cloudstorage-id"), uuid);
    }

    private static final class FakeRootDirectoryProvider implements RootDirectoryProvider {
        private final List<Path> roots;

        private FakeRootDirectoryProvider(List<Path> roots) {
            this.roots = roots;
        }

        @Override
        public List<Path> listRoots() {
            return roots;
        }
    }

    private static final class FakeVolumeLabelResolver implements VolumeLabelResolver {
        private final Map<Path, String> labels = new HashMap<>();
        private final Set<Path> unreadable = new HashSet<>();

        void setLabel(Path path, String label) {
            labels.put(path, label);
        }

        void markUnreadable(Path path) {
            unreadable.add(path);
        }

        @Override
        public String resolve(Path root) throws IOException {
            if (unreadable.contains(root)) {
                throw new IOException("simulated unreadable root: " + root);
            }
            return labels.get(root);
        }
    }
}
