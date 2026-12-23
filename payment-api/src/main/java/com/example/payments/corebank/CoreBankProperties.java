package com.example.payments.corebank;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("core-bank")
public record CoreBankProperties(
        URI baseUrl,
        Duration connectTimeout,
        Duration readTimeout,
        int maxConnections,
        Duration connectionRequestTimeout) {
}
