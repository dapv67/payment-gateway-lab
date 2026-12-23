package com.example.corebank;

import java.util.UUID;

public record AuthorizationResponse(UUID paymentId, String status) {
}
