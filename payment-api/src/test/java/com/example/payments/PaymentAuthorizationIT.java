package com.example.payments;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@ExtendWith(OutputCaptureExtension.class)
class PaymentAuthorizationIT extends AbstractIT {

    private static final String CARD = "4111111111111111";

    @Autowired
    TestRestTemplate rest;

    @Test
    void storesApprovedPaymentWhenCoreBankApproves() {
        coreBankAnswers("APPROVED");

        ResponseEntity<Map> response = pay("key-1", "150.75");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).containsEntry("status", "APPROVED").containsEntry("cardLast4", "1111");
        String id = (String) response.getBody().get("id");
        assertThat(response.getHeaders().getLocation()).hasToString("/api/v1/payments/" + id);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM payments");
        assertThat(row).containsEntry("status", "APPROVED").containsEntry("card_last4", "1111");
        assertThat(row.get("id")).hasToString(id);
        assertThat(row.get("response_status")).hasToString("201");
    }

    @Test
    void returnsCreatedWithDeclinedStatusWhenCoreBankDeclines() {
        coreBankAnswers("DECLINED");

        ResponseEntity<Map> response = pay("key-1", "10000.01");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).containsEntry("status", "DECLINED");
        assertThat(jdbc.queryForObject("SELECT status FROM payments", String.class)).isEqualTo("DECLINED");
    }

    @Test
    void sendsPaymentDataToCoreBankExactlyOnce() {
        coreBankAnswers("APPROVED");

        String id = (String) pay("key-1", "150.75").getBody().get("id");

        CORE_BANK.verify(1, postRequestedFor(urlEqualTo("/core/v1/authorizations"))
                .withRequestBody(matchingJsonPath("$.paymentId", equalTo(id)))
                .withRequestBody(equalToJson("""
                        {"merchantId":"store-001","amount":150.75,"currency":"BRL","cardNumber":"%s"}
                        """.formatted(CARD), true, true)));
    }

    @Test
    void neverStoresOrLogsTheFullCardNumber(CapturedOutput output) {
        coreBankAnswers("APPROVED");

        pay("key-1", "150.75");
        ResponseEntity<Map> rejected = pay("key-2", "-1");

        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rejected.getBody().toString()).doesNotContain(CARD);
        assertThat(jdbc.queryForList("SELECT row_to_json(p)::text FROM payments p", String.class))
                .hasSize(1)
                .allSatisfy(row -> assertThat(row).doesNotContain(CARD));
        assertThat(output.getAll()).doesNotContain(CARD);
    }

    private void coreBankAnswers(String status) {
        CORE_BANK.stubFor(post(urlEqualTo("/core/v1/authorizations")).willReturn(aResponse()
                .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .withBody("{\"status\":\"" + status + "\"}")));
    }

    private ResponseEntity<Map> pay(String key, String amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        String body = """
                {"merchantId":"store-001","amount":%s,"currency":"BRL","cardNumber":"%s"}
                """.formatted(amount, CARD);
        return rest.postForEntity("/api/v1/payments", new HttpEntity<>(body, headers), Map.class);
    }
}
