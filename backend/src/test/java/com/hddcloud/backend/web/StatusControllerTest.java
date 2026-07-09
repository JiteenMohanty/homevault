package com.hddcloud.backend.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.storage.StorageRootHolder;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(StatusController.class)
class StatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private StorageRootHolder rootHolder;

    @Test
    void status_returnsOnline_whenRootPresent(@TempDir Path root) throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.of(root));
        when(rootHolder.getLabel()).thenReturn(Optional.of("CLOUDHDD"));

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("ONLINE"))
                .andExpect(jsonPath("$.rootLabel").value("CLOUDHDD"))
                .andExpect(jsonPath("$.freeSpaceBytes").exists())
                .andExpect(jsonPath("$.totalSpaceBytes").exists());
    }

    @Test
    void status_returnsOffline_whenRootAbsent() throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("OFFLINE"))
                .andExpect(jsonPath("$.rootLabel").value(org.hamcrest.Matchers.nullValue()));
    }
}
