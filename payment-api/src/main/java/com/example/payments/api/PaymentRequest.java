package com.example.payments.api;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record PaymentRequest(
        @NotBlank @Size(max = 64) String merchantId,
        @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 13, fraction = 2) BigDecimal amount,
        @NotNull @Pattern(regexp = "[A-Za-z]{3}") String currency,
        @NotNull @Pattern(regexp = "\\d{13,19}") String cardNumber) {

    @Override
    public String toString() {
        return "PaymentRequest[merchantId=%s, amount=%s, currency=%s, cardNumber=****]"
                .formatted(merchantId, amount, currency);
    }
}
