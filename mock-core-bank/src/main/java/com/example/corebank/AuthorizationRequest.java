package com.example.corebank;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.UUID;

public record AuthorizationRequest(
        @NotNull UUID paymentId,
        @NotBlank String merchantId,
        @NotNull @Positive BigDecimal amount,
        @NotBlank String currency,
        @NotBlank String cardNumber) {

    @Override
    public String toString() {
        return "AuthorizationRequest[paymentId=%s, merchantId=%s, amount=%s, currency=%s, cardNumber=****]"
                .formatted(paymentId, merchantId, amount, currency);
    }
}
