package com.hddcloud.backend.security;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "security")
public record SecurityProperties(@NotBlank String username, String passwordHash, @NotBlank String jwtSecret) {
}
