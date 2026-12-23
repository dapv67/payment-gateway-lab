package com.example.payments.domain;

import com.example.payments.corebank.CoreAuthorizationRequest;
import com.example.payments.corebank.CoreBankClient;
import com.example.payments.corebank.CoreResult;
import com.example.payments.persistence.Payment;
import com.example.payments.persistence.PaymentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Deliberately not {@code @Transactional}: each repository call commits on its own, so the PENDING
 * row survives a crash and no database connection is held while waiting for the core bank.
 */
@Service
public class PaymentService {

    private final PaymentRepository repository;
    private final CoreBankClient coreBank;
    private final RequestFingerprint fingerprint;

    public PaymentService(PaymentRepository repository, CoreBankClient coreBank, RequestFingerprint fingerprint) {
        this.repository = repository;
        this.coreBank = coreBank;
        this.fingerprint = fingerprint;
    }

    public Payment authorize(PaymentCommand command) {
        // Same precision as the database, so a stored payment reads back identical.
        BigDecimal amount = command.amount().setScale(2);
        String currency = command.currency().toUpperCase(Locale.ROOT);
        String cardNumber = command.cardNumber();

        Payment payment = repository.saveAndFlush(new Payment(
                command.merchantId(),
                command.idempotencyKey(),
                fingerprint.of(command.merchantId(), amount, currency, cardNumber),
                amount,
                currency,
                cardNumber.substring(cardNumber.length() - 4),
                now()));

        CoreResult result = coreBank.authorize(new CoreAuthorizationRequest(
                payment.getId(), command.merchantId(), amount, currency, cardNumber));

        PaymentStatus status = switch (result) {
            case APPROVED -> PaymentStatus.APPROVED;
            case DECLINED -> PaymentStatus.DECLINED;
            default -> throw new IllegalStateException("Core bank result not handled: " + result);
        };
        payment.complete(status, HttpStatus.CREATED.value(), now());
        return repository.save(payment);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
