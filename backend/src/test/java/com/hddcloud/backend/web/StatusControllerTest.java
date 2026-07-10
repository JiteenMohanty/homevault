package com.hddcloud.backend.web;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.config.ClockConfig;
import com.hddcloud.backend.network.NetworkStatus;
import com.hddcloud.backend.network.NetworkStatusHolder;
import com.hddcloud.backend.security.JwtAuthFilter;
import com.hddcloud.backend.security.JwtService;
import com.hddcloud.backend.security.SecurityProperties;
import com.hddcloud.backend.storage.StorageRootHolder;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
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
 * addFilters=false: this slice tests status-reporting logic, not auth - see
 * security.SecurityIntegrationTest for that. JwtAuthFilter still needs to be constructible
 * (WebMvcTest auto-detects Filter beans regardless of addFilters), hence the extra imports.
 */
@WebMvcTest(StatusController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({JwtAuthFilter.class, JwtService.class, ClockConfig.class})
@EnableConfigurationProperties(SecurityProperties.class)
class StatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private StorageRootHolder rootHolder;

    @MockBean
    private NetworkStatusHolder networkStatusHolder;

    @Test
    void storageOnline_networkOnline(@TempDir Path root) throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.of(root));
        when(rootHolder.getLabel()).thenReturn(Optional.of("CLOUDHDD"));
        when(networkStatusHolder.get()).thenReturn(new NetworkStatus(true, List.of("192.168.1.10")));

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("ONLINE"))
                .andExpect(jsonPath("$.network").value("ONLINE"))
                .andExpect(jsonPath("$.hostAddresses[0]").value("192.168.1.10"))
                .andExpect(jsonPath("$.rootLabel").value("CLOUDHDD"))
                .andExpect(jsonPath("$.freeSpaceBytes").exists())
                .andExpect(jsonPath("$.totalSpaceBytes").exists());
    }

    @Test
    void storageOnline_networkOffline(@TempDir Path root) throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.of(root));
        when(rootHolder.getLabel()).thenReturn(Optional.of("CLOUDHDD"));
        when(networkStatusHolder.get()).thenReturn(NetworkStatus.OFFLINE);

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("ONLINE"))
                .andExpect(jsonPath("$.network").value("OFFLINE"))
                .andExpect(jsonPath("$.hostAddresses").isEmpty())
                .andExpect(jsonPath("$.rootLabel").value("CLOUDHDD"));
    }

    @Test
    void storageOffline_networkOnline() throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());
        when(networkStatusHolder.get()).thenReturn(new NetworkStatus(true, List.of("10.0.0.5")));

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("OFFLINE"))
                .andExpect(jsonPath("$.network").value("ONLINE"))
                .andExpect(jsonPath("$.hostAddresses[0]").value("10.0.0.5"))
                .andExpect(jsonPath("$.rootLabel").value(nullValue()))
                .andExpect(jsonPath("$.freeSpaceBytes").value(nullValue()))
                .andExpect(jsonPath("$.totalSpaceBytes").value(nullValue()));
    }

    @Test
    void storageOffline_networkOffline() throws Exception {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());
        when(networkStatusHolder.get()).thenReturn(NetworkStatus.OFFLINE);

        mockMvc.perform(get("/api/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("OFFLINE"))
                .andExpect(jsonPath("$.network").value("OFFLINE"))
                .andExpect(jsonPath("$.hostAddresses").isEmpty())
                .andExpect(jsonPath("$.rootLabel").value(nullValue()));
    }
}
