package com.example.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RequestFingerprintTest {

    private static final String CARD = "4111111111111111";

    private final RequestFingerprint fingerprint = new RequestFingerprint("test-secret");

    @Test
    void producesSixtyFourHexadecimalCharacters() {
        assertThat(of("store-001", "150.75", "BRL", CARD)).matches("[0-9a-f]{64}");
    }

    @Test
    void ignoresTrailingZerosAndCurrencyCase() {
        assertThat(of("store-001", "150.5", "brl", CARD))
                .isEqualTo(of("store-001", "150.50", "BRL", CARD));
    }

    @Test
    void changesWhenAnyFieldChanges() {
        String original = of("store-001", "150.75", "BRL", CARD);

        assertThat(of("store-002", "150.75", "BRL", CARD)).isNotEqualTo(original);
        assertThat(of("store-001", "150.76", "BRL", CARD)).isNotEqualTo(original);
        assertThat(of("store-001", "150.75", "USD", CARD)).isNotEqualTo(original);
        assertThat(of("store-001", "150.75", "BRL", "5555555555554444")).isNotEqualTo(original);
    }

    @Test
    void changesWhenTheSecretChanges() {
        String other = new RequestFingerprint("other-secret")
                .of("store-001", new BigDecimal("150.75"), "BRL", CARD);

        assertThat(other).isNotEqualTo(of("store-001", "150.75", "BRL", CARD));
    }

    @Test
    void doesNotConfuseShiftedFields() {
        assertThat(of("ab", "1", "cXX", CARD)).isNotEqualTo(of("a", "1", "bcXX", CARD));
        assertThat(of("store1", "2", "BRL", CARD)).isNotEqualTo(of("store", "12", "BRL", CARD));
    }

    @Test
    void rejectsBlankSecret() {
        assertThatThrownBy(() -> new RequestFingerprint("  ")).isInstanceOf(IllegalArgumentException.class);
    }

    private String of(String merchantId, String amount, String currency, String cardNumber) {
        return fingerprint.of(merchantId, new BigDecimal(amount), currency, cardNumber);
    }
}
