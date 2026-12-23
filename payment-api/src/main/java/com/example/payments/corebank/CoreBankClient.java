package com.example.payments.corebank;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** The only door to the core bank. */
@Component
public class CoreBankClient {

    private final RestClient restClient;

    public CoreBankClient(RestClient coreBankRestClient) {
        this.restClient = coreBankRestClient;
    }

    public CoreResult authorize(CoreAuthorizationRequest request) {
        return restClient.post()
                .uri("/core/v1/authorizations")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .exchange((sent, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) {
                        throw new IllegalStateException("Core bank answered " + response.getStatusCode());
                    }
                    return toResult(response.bodyTo(Decision.class));
                });
    }

    private static CoreResult toResult(Decision decision) {
        return switch (decision.status()) {
            case "APPROVED" -> CoreResult.APPROVED;
            case "DECLINED" -> CoreResult.DECLINED;
            default -> throw new IllegalStateException("Unknown status from the core bank");
        };
    }

    private record Decision(String status) {
    }
}
