package com.hddcloud.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {

    private static final String USERNAME = "admin";
    private static final String PASSWORD = "correct-horse-battery-staple";
    private static final String SECRET = "unit-test-secret-key-that-is-at-least-32-bytes-long";

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecurityProperties properties =
            new SecurityProperties(USERNAME, passwordEncoder.encode(PASSWORD), SECRET);
    private final Clock clock = Clock.systemUTC();
    private final JwtService jwtService = new JwtService(properties, clock);
    private final LoginRateLimiter rateLimiter = new LoginRateLimiter(clock);
    private final AuthService authService = new AuthService(properties, passwordEncoder, jwtService, rateLimiter);

    @Test
    void correctCredentials_returnsAValidToken() {
        String token = authService.login(USERNAME, PASSWORD);

        assertThat(jwtService.validateAndGetSubject(token)).isEqualTo(USERNAME);
    }

    @Test
    void wrongPassword_throwsAuthenticationFailed() {
        assertThatThrownBy(() -> authService.login(USERNAME, "wrong-password"))
                .isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void wrongUsername_throwsAuthenticationFailed() {
        assertThatThrownBy(() -> authService.login("not-admin", PASSWORD))
                .isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void unconfiguredPasswordHash_rejectsGracefully_ratherThanCrashing() {
        SecurityProperties unconfigured = new SecurityProperties(USERNAME, "", SECRET);
        AuthService service = new AuthService(unconfigured, passwordEncoder, jwtService, new LoginRateLimiter(clock));

        assertThatThrownBy(() -> service.login(USERNAME, PASSWORD)).isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void locksOutAfterFiveFailedAttempts_evenWithCorrectPasswordAfterward() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(USERNAME, "wrong-password"))
                    .isInstanceOf(AuthenticationFailedException.class);
        }

        assertThatThrownBy(() -> authService.login(USERNAME, PASSWORD)).isInstanceOf(AuthenticationFailedException.class);
    }
}
