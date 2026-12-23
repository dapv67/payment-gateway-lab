package com.example.payments.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.payments.domain.PaymentService;
import com.example.payments.domain.PaymentStatus;
import com.example.payments.persistence.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(PaymentController.class)
class PaymentControllerTest {

    private static final String CARD = "4111111111111111";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PaymentService service;

    @Test
    void returnsCreatedPaymentWithLocation() throws Exception {
        UUID id = UUID.fromString("2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f");
        when(service.authorize(any())).thenReturn(approvedPayment(id));

        send("key-1", body("\"store-001\"", "150.75", "\"BRL\"", quoted(CARD)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/payments/" + id))
                .andExpect(content().json("""
                        {"id":"2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f","merchantId":"store-001",
                         "amount":150.75,"currency":"BRL","cardLast4":"1111","status":"APPROVED",
                         "createdAt":"2026-12-23T15:00:00.123456Z","updatedAt":"2026-12-23T15:00:00.234567Z"}
                        """, true));
    }

    @Test
    void acceptsLowercaseCurrency() throws Exception {
        when(service.authorize(any())).thenReturn(approvedPayment(UUID.randomUUID()));

        send("key-1", body("\"store-001\"", "150.75", "\"brl\"", quoted(CARD)))
                .andExpect(status().isCreated());
    }

    @Test
    void rejectsMissingIdempotencyKey() throws Exception {
        assertRejected(send(null, body("\"store-001\"", "150.75", "\"BRL\"", quoted(CARD))));
    }

    @ParameterizedTest
    @MethodSource("invalidKeys")
    void rejectsInvalidIdempotencyKey(String key) throws Exception {
        assertRejected(send(key, body("\"store-001\"", "150.75", "\"BRL\"", quoted(CARD))));
    }

    static Stream<String> invalidKeys() {
        return Stream.of("", "   ", "k".repeat(256));
    }

    @ParameterizedTest
    @MethodSource("invalidFields")
    void rejectsInvalidField(String merchantId, String amount, String currency, String cardNumber)
            throws Exception {
        assertRejected(send("key-1", body(merchantId, amount, currency, cardNumber)));
    }

    static Stream<Arguments> invalidFields() {
        String merchant = "\"store-001\"";
        String amount = "150.75";
        String currency = "\"BRL\"";
        String card = quoted(CARD);
        return Stream.of(
                Arguments.of("\"\"", amount, currency, card),
                Arguments.of(quoted("m".repeat(65)), amount, currency, card),
                Arguments.of("null", amount, currency, card),
                Arguments.of(merchant, "0", currency, card),
                Arguments.of(merchant, "-1", currency, card),
                Arguments.of(merchant, "1.001", currency, card),
                Arguments.of(merchant, "150.500", currency, card),
                Arguments.of(merchant, "12345678901234", currency, card),
                Arguments.of(merchant, "null", currency, card),
                Arguments.of(merchant, amount, "\"BR\"", card),
                Arguments.of(merchant, amount, "\"BRLL\"", card),
                Arguments.of(merchant, amount, "\"B1L\"", card),
                Arguments.of(merchant, amount, "null", card),
                Arguments.of(merchant, amount, currency, quoted("4".repeat(12))),
                Arguments.of(merchant, amount, currency, quoted("4".repeat(20))),
                Arguments.of(merchant, amount, currency, quoted("4111-1111-1111-1111")),
                Arguments.of(merchant, amount, currency, "null"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{",
        "{\"cardNumber\":4111111111111111x}",
        "{\"cardNumber\":\"4111111111111111\",\"amount\":\"abc\"}"
    })
    void rejectsUnreadableJson(String body) throws Exception {
        assertRejected(send("key-1", body));
    }

    @Test
    void hidesInternalDetailsOfUnexpectedErrors() throws Exception {
        when(service.authorize(any())).thenThrow(new IllegalStateException("SELECT secret FROM payments"));

        String response = send("key-1", body("\"store-001\"", "150.75", "\"BRL\"", quoted(CARD)))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain("SELECT", "IllegalStateException", "trace", "com.example", CARD);
    }

    private void assertRejected(ResultActions result) throws Exception {
        String response = result
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(CARD);
        verifyNoInteractions(service);
    }

    private ResultActions send(String key, String body) throws Exception {
        var request = post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private static String quoted(String value) {
        return "\"" + value + "\"";
    }

    private static String body(String merchantId, String amount, String currency, String cardNumber) {
        return "{\"merchantId\":%s,\"amount\":%s,\"currency\":%s,\"cardNumber\":%s}"
                .formatted(merchantId, amount, currency, cardNumber);
    }

    private static Payment approvedPayment(UUID id) {
        Payment payment = new Payment("store-001", "key-1", "a".repeat(64), new BigDecimal("150.75"),
                "BRL", "1111", Instant.parse("2026-12-23T15:00:00.123456Z"));
        payment.complete(PaymentStatus.APPROVED, 201, Instant.parse("2026-12-23T15:00:00.234567Z"));
        ReflectionTestUtils.setField(payment, "id", id);
        return payment;
    }
}
