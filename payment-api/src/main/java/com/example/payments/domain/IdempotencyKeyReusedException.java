package com.example.payments.domain;

/** The merchant already used this key for a request with different content. */
public class IdempotencyKeyReusedException extends RuntimeException {
}
