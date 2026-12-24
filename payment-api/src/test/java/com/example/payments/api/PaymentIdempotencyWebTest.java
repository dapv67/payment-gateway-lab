package com.example.payments.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.payments.domain.IdempotencyKeyReusedException;
import com.example.payments.domain.PaymentInProgressException;
import com.example.payments.domain.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(PaymentController.class)
class PaymentIdempotencyWebTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    PaymentService service;

    @Test
    void answersUnprocessableEntityWhenKeyIsReusedWithAnotherBody() throws Exception {
        when(service.authorize(any())).thenThrow(new IdempotencyKeyReusedException());

        assertProblem(send().andExpect(status().isUnprocessableEntity()), 422);
    }

    @Test
    void answersConflictWhenThePaymentIsStillInProgress() throws Exception {
        when(service.authorize(any())).thenThrow(new PaymentInProgressException());

        assertProblem(send().andExpect(status().isConflict()), 409);
    }

    private void assertProblem(ResultActions result, int expectedStatus) throws Exception {
        String response = result
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.paymentId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(response)
                .doesNotContain("Exception", "com.example", "uq_payments", "constraint", "4111111111111111");
    }

    private ResultActions send() throws Exception {
        return mvc.perform(post("/api/v1/payments")
                .header("Idempotency-Key", "key-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"merchantId":"store-001","amount":150.75,"currency":"BRL","cardNumber":"4111111111111111"}
                        """));
    }
}
