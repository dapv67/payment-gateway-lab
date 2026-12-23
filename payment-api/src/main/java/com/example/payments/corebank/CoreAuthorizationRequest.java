package com.example.payments.corebank;

import java.math.BigDecimal;
import java.util.UUID;

public record CoreAuthorizationRequest(
        UUID paymentId, String merchantId, BigDecimal amount, String currency, String cardNumber) {

    @Override
    public String toString() {
        return "CoreAuthorizationRequest[paymentId=%s, merchantId=%s, amount=%s, currency=%s, cardNumber=****]"
                .formatted(paymentId, merchantId, amount, currency);
    }
}
