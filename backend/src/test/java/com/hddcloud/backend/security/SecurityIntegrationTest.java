package com.hddcloud.backend.security;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hddcloud.backend.storage.StorageRootHolder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Exercises the real security filter chain end-to-end (no addFilters=false here, unlike the
 * per-controller slice tests) - the spec's required no-token/bad-token/expired-token/happy-path
 * matrix, plus the login endpoint itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SecurityProperties properties;

    @MockBean
    private StorageRootHolder rootHolder;

    @BeforeEach
    void setUp() {
        when(rootHolder.getRoot()).thenReturn(Optional.empty());
    }

    @Test
    void noToken_returns401() throws Exception {
        mockMvc.perform(get("/api/files"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("UNAUTHORIZED"));
    }

    @Test
    void malformedToken_returns401() throws Exception {
        mockMvc.perform(get("/api/files").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSignedWithWrongSecret_returns401() throws Exception {
        SecretKey wrongKey = Keys.hmacShaKeyFor("a-completely-different-secret-key-32-bytes!!".getBytes());
        Instant now = Instant.now();
        String forged = Jwts.builder()
                .subject(properties.username())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofHours(1))))
                .signWith(wrongKey)
                .compact();

        mockMvc.perform(get("/api/files").header(HttpHeaders.AUTHORIZATION, "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredToken_returns401() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(properties.jwtSecret().getBytes(StandardCharsets.UTF_8));
        Instant past = Instant.now().minus(Duration.ofHours(48));
        String expired = Jwts.builder()
                .subject(properties.username())
                .issuedAt(Date.from(past))
                .expiration(Date.from(past.plus(Duration.ofHours(24))))
                .signWith(key)
                .compact();

        mockMvc.perform(get("/api/files").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validToken_reachesTheController() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(properties.jwtSecret().getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String token = Jwts.builder()
                .subject(properties.username())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofHours(1))))
                .signWith(key)
                .compact();

        // Storage is mocked offline - a 503 (not 401) proves the request passed the
        // security layer and reached FilesController's own logic.
        mockMvc.perform(get("/api/files").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void statusEndpoint_doesNotRequireAuth() throws Exception {
        mockMvc.perform(get("/api/status")).andExpect(status().isOk());
    }

    @Test
    void login_withCorrectCredentials_returnsAUsableToken() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"test-admin\",\"password\":\"test-password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists())
                .andReturn().getResponse().getContentAsString();

        String token = body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/files").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void login_withWrongPassword_returns401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"test-admin\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("UNAUTHORIZED"));
    }

    @Test
    void loginEndpoint_doesNotRequireAuth() throws Exception {
        // Wrong credentials still 401s (from AuthService, not the security filter) - the
        // point here is it's reachable at all without an Authorization header.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody\",\"password\":\"nothing\"}"))
                .andExpect(status().isUnauthorized());
    }
}
