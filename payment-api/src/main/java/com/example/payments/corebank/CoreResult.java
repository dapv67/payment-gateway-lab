package com.example.payments.corebank;

/** Outcome of the single authorization attempt against the core bank. */
public enum CoreResult {
    APPROVED,
    DECLINED,
    ERROR_RESPONSE,
    NOT_SENT,
    NO_RESPONSE
}
