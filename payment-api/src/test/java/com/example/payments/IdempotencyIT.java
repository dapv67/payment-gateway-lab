package com.example.payments;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.payments.domain.RequestFingerprint;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class IdempotencyIT extends AbstractIT {

    private static final String CARD = "4111111111111111";

    @Autowired
    TestRestTemplate rest;

    @Autowired
    RequestFingerprint fingerprint;

    @Autowired
    ObjectMapper json;

    @BeforeEach
    void coreBankApproves() {
        coreBankApprovesAfter(0);
    }

    @Test
    void returnsTheSamePaymentAndChargesOnceWhenKeyIsRepeated() throws Exception {
        ResponseEntity<String> first = pay("key-1", "150.5");

        ResponseEntity<String> repeated = pay("key-1", "150.50");

        assertThat(repeated.getStatusCode()).isEqualTo(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(repeated.getHeaders().getLocation()).isEqualTo(first.getHeaders().getLocation());
        assertThat(json.readTree(repeated.getBody())).isEqualTo(json.readTree(first.getBody()));
        assertCharges(1);
        assertPayments(1);
    }

    @Test
    void chargesOnceWhenTwoEqualRequestsArriveAtTheSameTime() throws Exception {
        coreBankApprovesAfter(500);

        List<ResponseEntity<String>> responses = payAtTheSameTime("150.75", "150.75");

        // The loser gets 409 while the charge is in flight, or the same payment if it already finished.
        assertThat(responses).extracting(response -> response.getStatusCode().value())
                .contains(201)
                .allMatch(status -> status == 201 || status == 409);
        assertThat(responses.stream()
                .filter(response -> response.getStatusCode() == HttpStatus.CREATED)
                .map(response -> response.getHeaders().getLocation())
                .distinct()).hasSize(1);
        assertCharges(1);
        assertPayments(1);
    }

    @Test
    void rejectsKeyReusedWithAnotherBodyWithoutChargingAgain() {
        pay("key-1", "150.75");

        ResponseEntity<String> repeated = pay("key-1", "99");

        assertThat(repeated.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertCharges(1);
        assertPayments(1);
    }

    @Test
    void chargesOnceWhenConcurrentRequestsReuseAKeyWithDifferentBodies() throws Exception {
        coreBankApprovesAfter(500);

        List<ResponseEntity<String>> responses = payAtTheSameTime("150.75", "99");

        assertThat(responses).extracting(response -> response.getStatusCode().value())
                .containsExactlyInAnyOrder(201, 422);
        assertCharges(1);
        assertPayments(1);
    }

    @Test
    void createsSeparatePaymentsWhenTwoMerchantsUseTheSameKey() {
        ResponseEntity<String> first = pay("store-001", "key-1", "150.75");
        ResponseEntity<String> second = pay("store-002", "key-1", "99");

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertCharges(2);
        assertPayments(2);
    }

    @Test
    void keepsTheKeyFreeAfterAnInvalidRequest() {
        assertThat(pay("key-1", "-1").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(pay("key-1", "150.75").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertCharges(1);
    }

    @Test
    void answersConflictWithoutChargingWhenTheStoredPaymentHasNoResponse() {
        // What a crash between the insert and the core bank answer would leave behind.
        jdbc.update("""
                INSERT INTO payments (id, merchant_id, idempotency_key, request_hmac, amount, currency,
                    card_last4, status, created_at, updated_at)
                VALUES (gen_random_uuid(), 'store-001', 'key-1', ?, 150.75, 'BRL', '1111', 'PENDING', now(), now())
                """, fingerprint.of("store-001", new BigDecimal("150.75"), "BRL", CARD));

        ResponseEntity<String> response = pay("key-1", "150.75");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertCharges(0);
        assertPayments(1);
    }

    private void coreBankApprovesAfter(int delayMillis) {
        CORE_BANK.stubFor(post(urlEqualTo("/core/v1/authorizations")).willReturn(aResponse()
                .withFixedDelay(delayMillis)
                .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .withBody("{\"status\":\"APPROVED\"}")));
    }

    /** Sends one request per amount with the same key, all released at once. */
    private List<ResponseEntity<String>> payAtTheSameTime(String... amounts) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(amounts.length);
        try {
            List<CompletableFuture<ResponseEntity<String>>> futures = List.of(amounts).stream()
                    .map(amount -> CompletableFuture.supplyAsync(() -> {
                        await(start);
                        return pay("key-1", amount);
                    }, executor))
                    .toList();
            start.countDown();
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
            return futures.stream().map(CompletableFuture::join).toList();
        } finally {
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void assertCharges(int expected) {
        CORE_BANK.verify(expected, postRequestedFor(urlEqualTo("/core/v1/authorizations")));
    }

    private void assertPayments(int expected) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payments", Integer.class)).isEqualTo(expected);
    }

    private ResponseEntity<String> pay(String key, String amount) {
        return pay("store-001", key, amount);
    }

    private ResponseEntity<String> pay(String merchantId, String key, String amount) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        String body = """
                {"merchantId":"%s","amount":%s,"currency":"BRL","cardNumber":"%s"}
                """.formatted(merchantId, amount, CARD);
        return rest.postForEntity("/api/v1/payments", new HttpEntity<>(body, headers), String.class);
    }
}
