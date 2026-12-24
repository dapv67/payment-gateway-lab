package com.example.payments.domain;

/** The payment that owns this key has no response yet, so there is nothing to replay. */
public class PaymentInProgressException extends RuntimeException {
}
