package com.example.payments.api;

import com.example.payments.domain.PaymentStatus;
import com.example.payments.persistence.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String merchantId,
        BigDecimal amount,
        String currency,
        String cardLast4,
        PaymentStatus status,
        Instant createdAt,
        Instant updatedAt) {

    static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getMerchantId(), payment.getAmount(),
                payment.getCurrency(), payment.getCardLast4(), payment.getStatus(),
                payment.getCreatedAt(), payment.getUpdatedAt());
    }
}
