package com.hddcloud.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hddcloud.backend.storage.StorageOfflineException;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SafePathResolverTest {

    @TempDir
    Path root;

    private SafePathResolver resolver;

    @BeforeEach
    void setUp() {
        StorageRootHolder holder = new StorageRootHolder();
        holder.set(root, "TEST");
        resolver = new SafePathResolver(holder);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "../../../Windows/System32",
            "folder/../../../etc",
            "..\\..\\Users",
            "E:\\..\\C:\\Users",
            "/etc/passwd",
            "C:\\Windows",
            // decoded forms of the spec's ..%2f..%2fWindows and %2e%2e/%2e%2e/secret -
            // the raw %-encoded text never reaches this resolver, the servlet container
            // decodes query parameters before Spring binds them to @RequestParam String;
            // FilesControllerTest exercises the literal encoded form end-to-end.
            "../../Windows",
            "../../secret",
    })
    void rejectsHostileInputs(String input) {
        assertThatThrownBy(() -> resolver.resolve(input)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rejectsNullByte() {
        assertThatThrownBy(() -> resolver.resolve("file\0.txt")).isInstanceOf(AccessDeniedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"photos/trip", "a/b/../c", ""})
    void acceptsValidInputs(String input) {
        assertThatCode(() -> resolver.resolve(input)).doesNotThrowAnyException();
    }

    @Test
    void resolvedPathStaysWithinRoot_forValidNestedInput() throws IOException {
        Files.createDirectories(root.resolve("a/b"));
        Files.createFile(root.resolve("a/c"));

        Path resolved = resolver.resolve("a/b/../c");

        assertThat(resolved).isEqualTo(root.resolve("a/c"));
    }

    @Test
    void emptyPath_resolvesToRoot() {
        assertThat(resolver.resolve("")).isEqualTo(root);
    }

    @Test
    void throwsStorageOffline_whenNoRootConfigured() {
        SafePathResolver offlineResolver = new SafePathResolver(new StorageRootHolder());

        assertThatThrownBy(() -> offlineResolver.resolve("anything"))
                .isInstanceOf(StorageOfflineException.class);
    }

    @Test
    void defeatsSymlinkEscape_forExistingFile() throws IOException {
        Path outside = Files.createTempDirectory("outside-root");
        Path secret = Files.createFile(outside.resolve("secret.txt"));
        Path link = root.resolve("link-to-secret");
        try {
            Files.createSymbolicLink(link, secret);
        } catch (UnsupportedOperationException | IOException e) {
            // Symlink creation requires elevated privileges on some Windows setups;
            // skip rather than fail the build in an environment that can't grant it.
            return;
        }

        assertThatThrownBy(() -> resolver.resolve("link-to-secret")).isInstanceOf(AccessDeniedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"photo.jpg", "My Report 2024.pdf", "no-extension", "café ☕.txt"})
    void sanitizeFilename_passesThroughValidNames(String name) {
        assertThat(resolver.sanitizeFilename(name)).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CON", "con", "con.txt", "PRN.log", "AUX", "NUL", "COM1", "com3.txt", "LPT9"})
    void sanitizeFilename_rejectsWindowsReservedNames(String name) {
        assertThatThrownBy(() -> resolver.sanitizeFilename(name)).isInstanceOf(InvalidFilenameException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"trailing.", "trailing ", ""})
    void sanitizeFilename_rejectsTrailingDotSpaceOrEmpty(String name) {
        assertThatThrownBy(() -> resolver.sanitizeFilename(name)).isInstanceOf(InvalidFilenameException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {".", ".."})
    void sanitizeFilename_rejectsDotAndDotDot(String name) {
        assertThatThrownBy(() -> resolver.sanitizeFilename(name)).isInstanceOf(InvalidFilenameException.class);
    }

    @Test
    void sanitizeFilename_rejectsNull() {
        assertThatThrownBy(() -> resolver.sanitizeFilename(null)).isInstanceOf(InvalidFilenameException.class);
    }

    @Test
    void sanitizeFilename_stripsEmbeddedTraversal_toJustTheBasename() {
        assertThat(resolver.sanitizeFilename("../../evil.txt")).isEqualTo("evil.txt");
        assertThat(resolver.sanitizeFilename("a/b/c.txt")).isEqualTo("c.txt");
        assertThat(resolver.sanitizeFilename("..\\..\\evil.txt")).isEqualTo("evil.txt");
    }
}
