package com.example.payments.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * HMAC-SHA256 of the payment content, used to detect a reused key with a different body.
 * A plain hash would let anyone guess the card number by brute force.
 */
@Component
public class RequestFingerprint {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public RequestFingerprint(@Value("${payments.idempotency-hmac-secret}") String secret) {
        if (secret.isBlank()) {
            throw new IllegalArgumentException("payments.idempotency-hmac-secret must not be blank");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String of(String merchantId, BigDecimal amount, String currency, String cardNumber) {
        String content = field(merchantId)
                + field(amount.stripTrailingZeros().toPlainString())
                + field(currency.toUpperCase(Locale.ROOT))
                + field(cardNumber);
        return HexFormat.of().formatHex(mac().doFinal(content.getBytes(StandardCharsets.UTF_8)));
    }

    // The length prefix keeps "ab"+"c" different from "a"+"bc".
    private static String field(String value) {
        return value.length() + ":" + value;
    }

    // Mac is not thread safe, so every call gets its own instance.
    private Mac mac() {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HmacSHA256 is not available", exception);
        }
    }
}
