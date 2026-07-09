package com.hddcloud.backend.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileTreeDeleterTest {

    @Test
    void deletesNestedStructure(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("a/b"));
        Files.writeString(root.resolve("a/top.txt"), "top");
        Files.writeString(root.resolve("a/b/nested.txt"), "nested");

        FileTreeDeleter.deleteRecursively(root.resolve("a"));

        assertThat(Files.exists(root.resolve("a"))).isFalse();
        assertThat(Files.exists(root)).isTrue();
    }

    @Test
    void toleratesNonExistentPath(@TempDir Path root) {
        assertThatCode(() -> FileTreeDeleter.deleteRecursively(root.resolve("does-not-exist")))
                .doesNotThrowAnyException();
    }

    @Test
    void deletesSingleFile(@TempDir Path root) throws IOException {
        Path file = Files.writeString(root.resolve("single.txt"), "content");

        FileTreeDeleter.deleteRecursively(file);

        assertThat(Files.exists(file)).isFalse();
    }
}
