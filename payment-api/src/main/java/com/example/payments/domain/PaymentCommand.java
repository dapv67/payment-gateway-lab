package com.example.payments.domain;

import java.math.BigDecimal;

public record PaymentCommand(
        String merchantId, String idempotencyKey, BigDecimal amount, String currency, String cardNumber) {

    @Override
    public String toString() {
        return "PaymentCommand[merchantId=%s, amount=%s, currency=%s, cardNumber=****]"
                .formatted(merchantId, amount, currency);
    }
}
