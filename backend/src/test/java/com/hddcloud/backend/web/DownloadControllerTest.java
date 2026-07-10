package com.hddcloud.backend.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.config.ClockConfig;
import com.hddcloud.backend.security.JwtAuthFilter;
import com.hddcloud.backend.security.JwtService;
import com.hddcloud.backend.security.SafePathResolver;
import com.hddcloud.backend.security.SecurityProperties;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * DownloadController returns StreamingResponseBody, which Spring MVC dispatches
 * asynchronously - MockMvc requires a two-phase perform (initial request, then
 * asyncDispatch of the same result) to actually run the streaming body and populate
 * the response. Error paths (offline/not-found/416) throw before a StreamingResponseBody
 * is ever returned, so those stay synchronous and don't need the second phase.
 *
 * addFilters=false: this slice tests download/zip logic, not auth - see
 * security.SecurityIntegrationTest for that. JwtAuthFilter still needs to be constructible
 * (WebMvcTest auto-detects Filter beans regardless of addFilters), hence the extra imports.
 */
@WebMvcTest(DownloadController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({SafePathResolver.class, JwtAuthFilter.class, JwtService.class, ClockConfig.class})
@EnableConfigurationProperties(SecurityProperties.class)
class DownloadControllerTest {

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
    void downloadsWholeFile_whenNoRangeHeader() throws Exception {
        Files.writeString(root.resolve("hello.txt"), "0123456789");

        MockHttpServletResponse response = performStreamed(get("/api/download").param("path", "hello.txt"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().exists(HttpHeaders.CONTENT_DISPOSITION))
                .andReturn().getResponse();

        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("0123456789");
    }

    @Test
    void downloadsPartialContent_forRangeHeader() throws Exception {
        Files.writeString(root.resolve("hello.txt"), "0123456789");

        MockHttpServletResponse response = performStreamed(get("/api/download")
                        .param("path", "hello.txt")
                        .header(HttpHeaders.RANGE, "bytes=2-5"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 2-5/10"))
                .andReturn().getResponse();

        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("2345");
    }

    @Test
    void returnsRangeNotSatisfiable_whenRangeBeyondFileSize() throws Exception {
        Files.writeString(root.resolve("hello.txt"), "0123456789");

        mockMvc.perform(get("/api/download")
                        .param("path", "hello.txt")
                        .header(HttpHeaders.RANGE, "bytes=2000-3000"))
                .andExpect(status().is(416))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */10"))
                .andExpect(jsonPath("$.status").value("RANGE_NOT_SATISFIABLE"));
    }

    @Test
    void setsRfc5987ContentDisposition_forUnicodeFilename() throws Exception {
        String filename = "café ☕.txt";
        Files.writeString(root.resolve(filename), "brew");

        MockHttpServletResponse response = performStreamed(get("/api/download").param("path", filename))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        String disposition = response.getHeader(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(disposition).isNotNull();
        assertThat(disposition).contains("attachment");
        assertThat(disposition).contains("filename*=UTF-8''");
        String encoded = java.net.URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        assertThat(disposition).contains(encoded);
    }

    @Test
    void returnsNotFound_whenPathIsDirectory() throws Exception {
        Files.createDirectory(root.resolve("folder"));

        mockMvc.perform(get("/api/download").param("path", "folder"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("NOT_FOUND"));
    }

    @Test
    void download_returnsServiceUnavailable_whenStorageOffline() throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/download").param("path", "anything.txt"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("STORAGE_OFFLINE"));
    }

    @Test
    void zipContainsExpectedEntries() throws Exception {
        Files.writeString(root.resolve("top.txt"), "top-level");
        Files.createDirectory(root.resolve("sub"));
        Files.writeString(root.resolve("sub/inner.txt"), "nested");

        byte[] zipBytes = performStreamed(get("/api/zip").param("path", ""))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.CONTENT_DISPOSITION))
                .andReturn().getResponse().getContentAsByteArray();

        List<String> entries = zipEntryNames(zipBytes);
        assertThat(entries).contains("top.txt", "sub/", "sub/inner.txt");
    }

    @Test
    void zipExcludesHiddenAndMarkerFiles() throws Exception {
        Files.writeString(root.resolve("visible.txt"), "visible");
        Path hidden = Files.writeString(root.resolve("secret.txt"), "hidden");
        Files.setAttribute(hidden, "dos:hidden", true);
        Files.writeString(root.resolve(".cloudstorage-id"), "11111111-1111-1111-1111-111111111111");

        byte[] zipBytes = performStreamed(get("/api/zip").param("path", ""))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        List<String> entries = zipEntryNames(zipBytes);
        assertThat(entries).contains("visible.txt");
        assertThat(entries).doesNotContain("secret.txt", ".cloudstorage-id");
    }

    @Test
    void zip_returnsNotFound_whenPathIsFile() throws Exception {
        Files.writeString(root.resolve("file.txt"), "content");

        mockMvc.perform(get("/api/zip").param("path", "file.txt"))
                .andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.ResultActions performStreamed(
            MockHttpServletRequestBuilder requestBuilder) throws Exception {
        MvcResult started = mockMvc.perform(requestBuilder)
                .andExpect(request().asyncStarted())
                .andReturn();
        return mockMvc.perform(asyncDispatch(started));
    }

    private static List<String> zipEntryNames(byte[] zipBytes) throws IOException {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                names.add(entry.getName());
            }
        }
        return names;
    }
}
