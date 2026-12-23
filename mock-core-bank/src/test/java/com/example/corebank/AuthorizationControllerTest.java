package com.example.corebank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AuthorizationController.class)
@ExtendWith(OutputCaptureExtension.class)
class AuthorizationControllerTest {

    private static final String CARD = "4111111111111111";
    private static final String PAYMENT_ID = "2f1c9a4e-6b0d-4f0e-9a57-1d2c3b4a5e6f";

    @Autowired
    MockMvc mvc;

    @ParameterizedTest
    @CsvSource({"0.01, APPROVED", "10000, APPROVED", "10000.00, APPROVED", "10000.01, DECLINED"})
    void approvesAmountsUpToTenThousand(String amount, String expected) throws Exception {
        authorize(amount)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(PAYMENT_ID))
                .andExpect(jsonPath("$.status").value(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "null", "abc"})
    void rejectsInvalidRequestWithoutExposingTheCard(String amount, CapturedOutput output) throws Exception {
        String response = authorize(amount)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain(CARD);
        assertThat(output.getAll()).doesNotContain(CARD);
    }

    @Test
    void neverEchoesOrLogsTheCard(CapturedOutput output) throws Exception {
        String response = authorize("150.75").andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain(CARD);
        assertThat(output.getAll()).doesNotContain(CARD);
        assertThat(new AuthorizationRequest(null, "store-001", null, "BRL", CARD).toString())
                .doesNotContain(CARD);
    }

    private ResultActions authorize(String amount) throws Exception {
        String body = """
                {"paymentId":"%s","merchantId":"store-001","amount":%s,"currency":"BRL","cardNumber":"%s"}
                """.formatted(PAYMENT_ID, amount, CARD);
        return mvc.perform(post("/core/v1/authorizations").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
