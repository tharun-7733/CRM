package com.cortexcrm.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai.api")
public record AiProperties(
        String key,
        String model,
        String baseUrl
) {}
