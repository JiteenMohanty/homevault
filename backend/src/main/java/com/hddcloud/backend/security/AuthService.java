package com.hddcloud.backend.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final SecurityProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginRateLimiter rateLimiter;

    public AuthService(SecurityProperties properties, PasswordEncoder passwordEncoder,
                        JwtService jwtService, LoginRateLimiter rateLimiter) {
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
    }

    public String login(String username, String password) {
        rateLimiter.checkNotLocked(username);

        if (!isValidCredentials(username, password)) {
            rateLimiter.recordFailure(username);
            log.warn("Failed login attempt for username: {}", username);
            throw new AuthenticationFailedException();
        }

        rateLimiter.recordSuccess(username);
        return jwtService.generateToken(username);
    }

    private boolean isValidCredentials(String username, String password) {
        if (!properties.username().equals(username)) {
            return false;
        }
        try {
            return passwordEncoder.matches(password, properties.passwordHash());
        } catch (IllegalArgumentException e) {
            // Unconfigured/malformed password-hash - treat as "no match" rather than a 500.
            return false;
        }
    }
}
