CREATE TABLE payments (
    id              UUID          PRIMARY KEY,
    merchant_id     VARCHAR(64)   NOT NULL,
    idempotency_key VARCHAR(255)  NOT NULL,
    request_hmac    CHAR(64)      NOT NULL,
    amount          NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    currency        CHAR(3)       NOT NULL,
    card_last4      CHAR(4)       NOT NULL,
    status          VARCHAR(10)   NOT NULL
        CHECK (status IN ('PENDING', 'APPROVED', 'DECLINED', 'FAILED', 'UNKNOWN')),
    response_status SMALLINT,
    created_at      TIMESTAMPTZ   NOT NULL,
    updated_at      TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_payments_merchant_key UNIQUE (merchant_id, idempotency_key)
);
