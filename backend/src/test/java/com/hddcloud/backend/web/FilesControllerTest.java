package com.hddcloud.backend.web;

import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(FilesController.class)
@Import(SafePathResolver.class)
class FilesControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private StorageRootHolder rootHolder;

    @TempDir
    Path root;

    @BeforeEach
    void setUp() {
        when(rootHolder.getRoot()).thenReturn(Optional.of(root));
    }

    @Test
    void listsFolderFirst_caseInsensitiveSort_andHidesMarkerAndHiddenFiles() throws Exception {
        Files.createDirectory(root.resolve("Zebra"));
        Files.createDirectory(root.resolve("apple"));
        Files.createFile(root.resolve("banana.txt"));

        Path hidden = Files.createFile(root.resolve("secret.txt"));
        setHidden(hidden);

        Files.writeString(root.resolve(".cloudstorage-id"), "11111111-1111-1111-1111-111111111111");

        mockMvc.perform(get("/api/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[*].name").value(contains("apple", "Zebra", "banana.txt")))
                .andExpect(jsonPath("$[0].isDirectory").value(true))
                .andExpect(jsonPath("$[1].isDirectory").value(true))
                .andExpect(jsonPath("$[2].isDirectory").value(false));
    }

    @Test
    void returnsNotFound_whenPathDoesNotExist() throws Exception {
        mockMvc.perform(get("/api/files").param("path", "does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("NOT_FOUND"));
    }

    @Test
    void returnsServiceUnavailable_whenStorageOffline() throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/files"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("STORAGE_OFFLINE"));
    }

    @Test
    void rejectsUrlEncodedTraversal_withForbidden() throws Exception {
        mockMvc.perform(get(java.net.URI.create("/api/files?path=..%2f..%2fWindows")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value("ACCESS_DENIED"));
    }

    @Test
    void rejectsPlainTraversal_withForbidden() throws Exception {
        mockMvc.perform(get("/api/files").param("path", "../../../Windows/System32"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value("ACCESS_DENIED"));
    }

    private static void setHidden(Path path) throws IOException {
        Files.setAttribute(path, "dos:hidden", true);
    }
}
