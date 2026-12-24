package com.example.payments.api;

import com.example.payments.domain.IdempotencyKeyReusedException;
import com.example.payments.domain.PaymentInProgressException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Single source of error responses. The inherited handlers answer client errors as ProblemDetail
 * with generic messages that never repeat the rejected values, which could include the card.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ProblemDetail handleKeyReused() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "This Idempotency-Key was already used with a different request.");
    }

    @ExceptionHandler(PaymentInProgressException.class)
    ProblemDetail handlePaymentInProgress() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "A payment with this Idempotency-Key is still in progress.");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception exception) {
        log.error("Unexpected error", exception);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
    }
}
