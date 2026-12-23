package com.example.payments.corebank;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.core5.util.Timeout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

class CoreBankConfigTest {

    private final CoreBankConfig config = new CoreBankConfig();
    private CoreBankProperties properties;

    @BeforeEach
    void bindApplicationYml() throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        properties = Binder.get(environment).bind("core-bank", CoreBankProperties.class).get();
    }

    @Test
    void waitsOneSecondToConnectAndTwoSecondsForData() {
        ConnectionConfig connection = config.connectionConfig(properties);
        RequestConfig request = config.requestConfig(properties);

        assertThat(connection.getConnectTimeout()).isEqualTo(Timeout.ofSeconds(1));
        assertThat(connection.getSocketTimeout()).isEqualTo(Timeout.ofSeconds(2));
        assertThat(request.getResponseTimeout()).isEqualTo(Timeout.ofSeconds(2));
    }

    @Test
    void limitsThePoolToTwentyConnectionsAndWaitsHalfASecondForOne() {
        try (PoolingHttpClientConnectionManager manager =
                config.connectionManager(properties, config.connectionConfig(properties))) {
            assertThat(manager.getMaxTotal()).isEqualTo(20);
            assertThat(manager.getDefaultMaxPerRoute()).isEqualTo(20);
        }
        assertThat(config.requestConfig(properties).getConnectionRequestTimeout())
                .isEqualTo(Timeout.ofMilliseconds(500));
    }
}
