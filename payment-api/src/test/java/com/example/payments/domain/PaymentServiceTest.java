package com.example.payments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.example.payments.corebank.CoreAuthorizationRequest;
import com.example.payments.corebank.CoreBankClient;
import com.example.payments.corebank.CoreResult;
import com.example.payments.persistence.Payment;
import com.example.payments.persistence.PaymentRepository;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final String CARD = "4111111111111111";

    @Mock
    PaymentRepository repository;

    @Mock
    CoreBankClient coreBank;

    private final List<PaymentStatus> statusesOnInsert = new ArrayList<>();
    private PaymentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentService(repository, coreBank, new RequestFingerprint("test-secret"));
        lenient().when(repository.saveAndFlush(any(Payment.class))).thenAnswer(invocation -> {
            Payment payment = invocation.getArgument(0);
            statusesOnInsert.add(payment.getStatus());
            ReflectionTestUtils.setField(payment, "id", UUID.randomUUID());
            return payment;
        });
        lenient().when(repository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void savesPendingPaymentBeforeCallingCoreBank() {
        when(coreBank.authorize(any())).thenReturn(CoreResult.APPROVED);

        service.authorize(command("150.75", "BRL"));

        InOrder order = inOrder(repository, coreBank);
        order.verify(repository).saveAndFlush(any(Payment.class));
        order.verify(coreBank).authorize(any());
        order.verify(repository).save(any(Payment.class));
        assertThat(statusesOnInsert).containsExactly(PaymentStatus.PENDING);
    }

    @ParameterizedTest
    @CsvSource({"APPROVED, APPROVED", "DECLINED, DECLINED"})
    void storesCoreBankDecisionWithResponseStatusCreated(CoreResult result, PaymentStatus expected) {
        when(coreBank.authorize(any())).thenReturn(result);

        Payment payment = service.authorize(command("150.75", "BRL"));

        assertThat(payment.getStatus()).isEqualTo(expected);
        assertThat(payment.getResponseStatus()).isEqualTo(201);
    }

    @Test
    void storesOnlyTheLastFourDigitsOfTheCard() {
        when(coreBank.authorize(any())).thenReturn(CoreResult.APPROVED);

        Payment payment = service.authorize(command("150.75", "BRL"));

        assertThat(payment.getCardLast4()).isEqualTo("1111");
        assertThat(payment.getRequestHmac()).doesNotContain(CARD);
    }

    @Test
    void normalizesAmountCurrencyAndTimestamps() {
        when(coreBank.authorize(any())).thenReturn(CoreResult.APPROVED);

        Payment payment = service.authorize(command("150.5", "brl"));

        assertThat(payment.getAmount()).isEqualTo(new BigDecimal("150.50"));
        assertThat(payment.getCurrency()).isEqualTo("BRL");
        assertThat(payment.getCreatedAt().getNano() % 1_000).isZero();
        assertThat(payment.getUpdatedAt().getNano() % 1_000).isZero();
    }

    @Test
    void callsCoreBankExactlyOnceWithThePaymentData() {
        when(coreBank.authorize(any())).thenReturn(CoreResult.APPROVED);

        Payment payment = service.authorize(command("150.75", "brl"));

        ArgumentCaptor<CoreAuthorizationRequest> request = ArgumentCaptor.forClass(CoreAuthorizationRequest.class);
        verify(coreBank, times(1)).authorize(request.capture());
        assertThat(request.getValue()).isEqualTo(new CoreAuthorizationRequest(
                payment.getId(), "store-001", new BigDecimal("150.75"), "BRL", CARD));
        assertThat(request.getValue().toString()).doesNotContain(CARD);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsKeyReusedWithAnotherBodyWhetherOrNotThePaymentFinished(boolean finished) {
        keyAlreadyUsedBy(storedPayment("99.00", finished));

        assertThatThrownBy(() -> service.authorize(command("150.75", "BRL")))
                .isInstanceOf(IdempotencyKeyReusedException.class);

        verifyNoInteractions(coreBank);
    }

    @Test
    void reportsPaymentInProgressWhenTheRepeatedPaymentHasNoResponseYet() {
        keyAlreadyUsedBy(storedPayment("150.75", false));

        assertThatThrownBy(() -> service.authorize(command("150.75", "BRL")))
                .isInstanceOf(PaymentInProgressException.class);

        verifyNoInteractions(coreBank);
    }

    @Test
    void returnsStoredPaymentWhenKeyIsRepeated() {
        Payment stored = storedPayment("150.75", true);
        keyAlreadyUsedBy(stored);

        assertThat(service.authorize(command("150.75", "BRL"))).isSameAs(stored);

        verifyNoInteractions(coreBank);
    }

    @Test
    void propagatesOtherIntegrityViolations() {
        DataIntegrityViolationException violation = violationOf("payments_amount_check");
        doThrow(violation).when(repository).saveAndFlush(any(Payment.class));

        assertThatThrownBy(() -> service.authorize(command("150.75", "BRL"))).isSameAs(violation);

        verifyNoInteractions(coreBank);
    }

    private void keyAlreadyUsedBy(Payment stored) {
        doThrow(violationOf("uq_payments_merchant_key")).when(repository).saveAndFlush(any(Payment.class));
        when(repository.findByMerchantIdAndIdempotencyKey("store-001", "key-1")).thenReturn(Optional.of(stored));
    }

    private static DataIntegrityViolationException violationOf(String constraint) {
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("could not execute statement", new SQLException(), constraint));
    }

    private static Payment storedPayment(String amount, boolean finished) {
        BigDecimal value = new BigDecimal(amount);
        Payment payment = new Payment("store-001", "key-1",
                new RequestFingerprint("test-secret").of("store-001", value, "BRL", CARD),
                value, "BRL", "1111", Instant.parse("2026-12-23T15:00:00Z"));
        if (finished) {
            payment.complete(PaymentStatus.APPROVED, 201, Instant.parse("2026-12-23T15:00:01Z"));
        }
        return payment;
    }

    private PaymentCommand command(String amount, String currency) {
        PaymentCommand command = new PaymentCommand("store-001", "key-1", new BigDecimal(amount), currency, CARD);
        assertThat(command.toString()).doesNotContain(CARD);
        return command;
    }
}
