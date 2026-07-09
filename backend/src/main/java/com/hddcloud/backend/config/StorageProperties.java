package com.hddcloud.backend.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "storage")
public record StorageProperties(
        @NotBlank String volumeLabel,
        @NotBlank String markerUuid,
        @NotBlank String dataFolder) {
}
