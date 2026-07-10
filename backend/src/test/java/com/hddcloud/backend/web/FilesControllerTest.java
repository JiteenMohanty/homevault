package com.hddcloud.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.config.ClockConfig;
import com.hddcloud.backend.security.JwtAuthFilter;
import com.hddcloud.backend.security.JwtService;
import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.security.SecurityProperties;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/**
 * addFilters=false: this slice tests file-management logic, not auth - see
 * security.SecurityIntegrationTest for that. JwtAuthFilter still needs to be constructible
 * (WebMvcTest auto-detects Filter beans regardless of addFilters), hence the extra imports.
 */
@WebMvcTest(FilesController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({SafePathResolver.class, JwtAuthFilter.class, JwtService.class, ClockConfig.class})
@EnableConfigurationProperties(SecurityProperties.class)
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

    @Test
    void mkdir_createsDirectory() throws Exception {
        mockMvc.perform(post("/api/mkdir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"newFolder\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("newFolder"))
                .andExpect(jsonPath("$.isDirectory").value(true));

        assertThat(Files.isDirectory(root.resolve("newFolder"))).isTrue();
    }

    @Test
    void mkdir_createsIntermediateDirectories() throws Exception {
        mockMvc.perform(post("/api/mkdir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"a/b/c\"}"))
                .andExpect(status().isOk());

        assertThat(Files.isDirectory(root.resolve("a/b/c"))).isTrue();
    }

    @Test
    void mkdir_conflictsWhenAlreadyExists() throws Exception {
        Files.createDirectory(root.resolve("existing"));

        mockMvc.perform(post("/api/mkdir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"existing\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("CONFLICT"));
    }

    @Test
    void mkdir_rejectsTraversal() throws Exception {
        mockMvc.perform(post("/api/mkdir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"../../evil\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void delete_removesFile() throws Exception {
        Files.writeString(root.resolve("gone.txt"), "bye");

        mockMvc.perform(delete("/api/files").param("path", "gone.txt"))
                .andExpect(status().isNoContent());

        assertThat(Files.exists(root.resolve("gone.txt"))).isFalse();
    }

    @Test
    void delete_removesEmptyFolder_withoutRecursiveFlag() throws Exception {
        Files.createDirectory(root.resolve("empty"));

        mockMvc.perform(delete("/api/files").param("path", "empty"))
                .andExpect(status().isNoContent());

        assertThat(Files.exists(root.resolve("empty"))).isFalse();
    }

    @Test
    void delete_conflictsOnNonEmptyFolder_withoutRecursiveFlag() throws Exception {
        Files.createDirectory(root.resolve("full"));
        Files.writeString(root.resolve("full/inside.txt"), "data");

        mockMvc.perform(delete("/api/files").param("path", "full"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("CONFLICT"));

        assertThat(Files.exists(root.resolve("full/inside.txt"))).isTrue();
    }

    @Test
    void delete_removesNonEmptyFolder_withRecursiveFlag() throws Exception {
        Files.createDirectory(root.resolve("full"));
        Files.writeString(root.resolve("full/inside.txt"), "data");

        mockMvc.perform(delete("/api/files").param("path", "full").param("recursive", "true"))
                .andExpect(status().isNoContent());

        assertThat(Files.exists(root.resolve("full"))).isFalse();
    }

    @Test
    void delete_rejectsDeletingRoot() throws Exception {
        mockMvc.perform(delete("/api/files").param("path", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("BAD_REQUEST"));
    }

    @Test
    void delete_rejectsTraversal() throws Exception {
        mockMvc.perform(delete("/api/files").param("path", "../../evil"))
                .andExpect(status().isForbidden());
    }

    @Test
    void delete_notFound_whenPathDoesNotExist() throws Exception {
        mockMvc.perform(delete("/api/files").param("path", "does-not-exist"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rename_renamesFile() throws Exception {
        Files.writeString(root.resolve("old.txt"), "content");

        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"old.txt\",\"newName\":\"new.txt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("new.txt"));

        assertThat(Files.exists(root.resolve("old.txt"))).isFalse();
        assertThat(Files.readString(root.resolve("new.txt"))).isEqualTo("content");
    }

    @Test
    void rename_sanitizesNewName() throws Exception {
        Files.writeString(root.resolve("old.txt"), "content");

        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"old.txt\",\"newName\":\"../../escape.txt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("escape.txt"));

        assertThat(Files.exists(root.resolve("escape.txt"))).isTrue();
    }

    @Test
    void rename_conflictsWhenTargetExists() throws Exception {
        Files.writeString(root.resolve("old.txt"), "content");
        Files.writeString(root.resolve("new.txt"), "other");

        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"old.txt\",\"newName\":\"new.txt\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("CONFLICT"));
    }

    @Test
    void rename_rejectsRenamingRoot() throws Exception {
        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"\",\"newName\":\"new-name\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("BAD_REQUEST"));
    }

    @Test
    void rename_rejectsTraversalInPath() throws Exception {
        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"../../evil\",\"newName\":\"new-name\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void rename_notFound_whenSourceDoesNotExist() throws Exception {
        mockMvc.perform(put("/api/rename")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"missing.txt\",\"newName\":\"new.txt\"}"))
                .andExpect(status().isNotFound());
    }

    private static void setHidden(Path path) throws IOException {
        Files.setAttribute(path, "dos:hidden", true);
    }
}
