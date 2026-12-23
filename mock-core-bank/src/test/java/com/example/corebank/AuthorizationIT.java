package com.example.corebank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthorizationIT {

    @Autowired
    TestRestTemplate rest;

    @Test
    void authorizesPaymentAsDescribedByTheContract() {
        Map<String, Object> request = Map.of(
                "paymentId", "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f",
                "merchantId", "store-001",
                "amount", 150.75,
                "currency", "BRL",
                "cardNumber", "4111111111111111");

        ResponseEntity<Map> response = rest.postForEntity("/core/v1/authorizations", request, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(Map.of(
                "paymentId", "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f",
                "status", "APPROVED"));
    }
}
