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
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Deliberately not {@code @Transactional}: each repository call commits on its own, so the PENDING
 * row survives a crash and no database connection is held while waiting for the core bank.
 */
@Service
public class PaymentService {

    private static final String UNIQUE_KEY_CONSTRAINT = "uq_payments_merchant_key";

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

        String hmac = fingerprint.of(command.merchantId(), amount, currency, cardNumber);

        Payment payment;
        try {
            // Insert first: only the unique index can settle two requests arriving at once.
            payment = repository.saveAndFlush(new Payment(
                    command.merchantId(),
                    command.idempotencyKey(),
                    hmac,
                    amount,
                    currency,
                    cardNumber.substring(cardNumber.length() - 4),
                    now()));
        } catch (DataIntegrityViolationException violation) {
            return existingPayment(command, hmac, violation);
        }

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

    /** Answers a request whose key already belongs to a payment. The core bank is never called here. */
    private Payment existingPayment(PaymentCommand command, String hmac, DataIntegrityViolationException violation) {
        if (!isDuplicateKey(violation)) {
            throw violation;
        }
        Payment stored = repository
                .findByMerchantIdAndIdempotencyKey(command.merchantId(), command.idempotencyKey())
                .orElseThrow(() -> violation);
        if (!stored.getRequestHmac().equals(hmac)) {
            throw new IdempotencyKeyReusedException();
        }
        if (stored.getResponseStatus() == null) {
            throw new PaymentInProgressException();
        }
        throw violation;
    }

    private static boolean isDuplicateKey(DataIntegrityViolationException violation) {
        return violation.getCause() instanceof ConstraintViolationException cause
                && UNIQUE_KEY_CONSTRAINT.equalsIgnoreCase(cause.getConstraintName());
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
