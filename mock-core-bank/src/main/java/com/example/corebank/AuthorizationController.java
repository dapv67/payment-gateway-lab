package com.example.corebank;

import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthorizationController {

    private static final BigDecimal APPROVAL_LIMIT = new BigDecimal("10000");
    private static final Duration RESPONSE_DELAY = Duration.ofMillis(50);

    @PostMapping("/core/v1/authorizations")
    public AuthorizationResponse authorize(@Valid @RequestBody AuthorizationRequest request)
            throws InterruptedException {
        Thread.sleep(RESPONSE_DELAY);
        String status = request.amount().compareTo(APPROVAL_LIMIT) <= 0 ? "APPROVED" : "DECLINED";
        return new AuthorizationResponse(request.paymentId(), status);
    }
}
