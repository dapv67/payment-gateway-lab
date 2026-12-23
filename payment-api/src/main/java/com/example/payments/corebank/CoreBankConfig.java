package com.example.payments.corebank;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(CoreBankProperties.class)
public class CoreBankConfig {

    @Bean
    RestClient coreBankRestClient(RestClient.Builder builder, CloseableHttpClient coreBankHttpClient,
            CoreBankProperties properties) {
        return builder
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(new HttpComponentsClientHttpRequestFactory(coreBankHttpClient))
                .build();
    }

    @Bean
    CloseableHttpClient coreBankHttpClient(CoreBankProperties properties) {
        return HttpClients.custom()
                .setConnectionManager(connectionManager(properties, connectionConfig(properties)))
                .setDefaultRequestConfig(requestConfig(properties))
                // A charge must be sent at most once: HttpClient would resend it on 429, 503 or a redirect.
                .disableAutomaticRetries()
                .disableRedirectHandling()
                .build();
    }

    ConnectionConfig connectionConfig(CoreBankProperties properties) {
        return ConnectionConfig.custom()
                .setConnectTimeout(Timeout.of(properties.connectTimeout()))
                .setSocketTimeout(Timeout.of(properties.readTimeout()))
                .build();
    }

    RequestConfig requestConfig(CoreBankProperties properties) {
        return RequestConfig.custom()
                .setResponseTimeout(Timeout.of(properties.readTimeout()))
                .setConnectionRequestTimeout(Timeout.of(properties.connectionRequestTimeout()))
                .build();
    }

    // There is a single destination, so the per-route limit (5 by default) must match the total.
    PoolingHttpClientConnectionManager connectionManager(CoreBankProperties properties, ConnectionConfig config) {
        return PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(properties.maxConnections())
                .setMaxConnPerRoute(properties.maxConnections())
                .setDefaultConnectionConfig(config)
                .build();
    }
}
