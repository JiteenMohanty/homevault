package com.hddcloud.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hddcloud.backend.config.ClockConfig;
import com.hddcloud.backend.security.JwtAuthFilter;
import com.hddcloud.backend.security.JwtService;
import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.security.SecurityProperties;
import com.hddcloud.backend.storage.StorageRootHolder;
import com.hddcloud.backend.upload.UploadService;
import com.hddcloud.backend.upload.UploadSessionStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * addFilters=false: this slice tests upload logic, not auth - see
 * security.SecurityIntegrationTest for that. JwtAuthFilter still needs to be constructible
 * (WebMvcTest auto-detects Filter beans regardless of addFilters), hence the extra imports.
 */
@WebMvcTest(UploadController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({SafePathResolver.class, UploadService.class, UploadSessionStore.class,
        JwtAuthFilter.class, JwtService.class, ClockConfig.class})
@EnableConfigurationProperties(SecurityProperties.class)
class UploadControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private StorageRootHolder rootHolder;

    @TempDir
    Path root;

    @BeforeEach
    void setUp() {
        when(rootHolder.getRoot()).thenReturn(Optional.of(root));
    }

    @Test
    void fullUploadFlow_initChunkComplete() throws Exception {
        String initBody = "{\"path\":\"\",\"fileName\":\"greeting.txt\",\"totalSizeBytes\":12,\"chunkSizeBytes\":6}";

        String initResponse = mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.totalChunks").value(2))
                .andReturn().getResponse().getContentAsString();

        String uploadId = objectMapper.readTree(initResponse).get("uploadId").asText();

        mockMvc.perform(put("/api/upload/" + uploadId + "/chunk/0")
                        .content("hello ".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receivedChunks[0]").value(0));

        mockMvc.perform(put("/api/upload/" + uploadId + "/chunk/1")
                        .content("world!".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        mockMvc.perform(post("/api/upload/" + uploadId + "/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("greeting.txt"));

        assertThat(Files.readString(root.resolve("greeting.txt"))).isEqualTo("hello world!");
    }

    @Test
    void statusEndpoint_reflectsReceivedChunks() throws Exception {
        String initBody = "{\"path\":\"\",\"fileName\":\"file.bin\",\"totalSizeBytes\":10,\"chunkSizeBytes\":5}";
        String initResponse = mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andReturn().getResponse().getContentAsString();
        String uploadId = objectMapper.readTree(initResponse).get("uploadId").asText();

        mockMvc.perform(put("/api/upload/" + uploadId + "/chunk/0").content("01234".getBytes(StandardCharsets.UTF_8)));

        mockMvc.perform(get("/api/upload/" + uploadId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.receivedChunks[0]").value(0));
    }

    @Test
    void statusEndpoint_returnsNotFound_forUnknownUploadId() throws Exception {
        mockMvc.perform(get("/api/upload/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("NOT_FOUND"));
    }

    @Test
    void complete_conflictsWhenTargetExists_thenSucceedsWithOverwrite() throws Exception {
        Files.writeString(root.resolve("existing.txt"), "old");

        String initBody = "{\"path\":\"\",\"fileName\":\"existing.txt\",\"totalSizeBytes\":3,\"chunkSizeBytes\":3}";
        String initResponse = mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andReturn().getResponse().getContentAsString();
        String uploadId = objectMapper.readTree(initResponse).get("uploadId").asText();

        mockMvc.perform(put("/api/upload/" + uploadId + "/chunk/0").content("new".getBytes(StandardCharsets.UTF_8)));

        mockMvc.perform(post("/api/upload/" + uploadId + "/complete"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("CONFLICT"));

        mockMvc.perform(post("/api/upload/" + uploadId + "/complete").param("overwrite", "true"))
                .andExpect(status().isOk());

        assertThat(Files.readString(root.resolve("existing.txt"))).isEqualTo("new");
    }

    @Test
    void init_returnsNotFound_forInvalidTargetDirectory() throws Exception {
        String initBody = "{\"path\":\"does-not-exist\",\"fileName\":\"file.txt\",\"totalSizeBytes\":5,\"chunkSizeBytes\":5}";

        mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andExpect(status().isNotFound());
    }

    @Test
    void init_returnsBadRequest_forInvalidFilename() throws Exception {
        String initBody = "{\"path\":\"\",\"fileName\":\"CON\",\"totalSizeBytes\":5,\"chunkSizeBytes\":5}";

        mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("INVALID_FILENAME"));
    }

    @Test
    void chunk_returnsBadRequest_forOutOfRangeIndex() throws Exception {
        String initBody = "{\"path\":\"\",\"fileName\":\"file.bin\",\"totalSizeBytes\":5,\"chunkSizeBytes\":5}";
        String initResponse = mockMvc.perform(post("/api/upload/init")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(initBody))
                .andReturn().getResponse().getContentAsString();
        String uploadId = objectMapper.readTree(initResponse).get("uploadId").asText();

        mockMvc.perform(put("/api/upload/" + uploadId + "/chunk/9").content("x".getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());
    }
}
