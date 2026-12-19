-- One row per payment attempt, written PENDING before the provider is called so no charge
-- is ever without a row that names it. REFUNDING is committed before the refund is made,
-- so a crash in between stays visible. COMPLETED and FAILED are final.

CREATE TABLE payments
(
    id             UUID            NOT NULL,
    user_id        UUID            NOT NULL,
    amount         NUMERIC(12, 2)  NOT NULL,
    currency       VARCHAR(3)      NOT NULL,
    status         VARCHAR(16)     NOT NULL,
    -- The provider's reference, kept on a refunded failure too: it is what the refund named.
    charge_id      VARCHAR(64),
    failure_reason VARCHAR(16),
    created_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ     NOT NULL DEFAULT now(),

    CONSTRAINT pk_payments PRIMARY KEY (id),
    CONSTRAINT ck_payments_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_payments_currency_iso CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_payments_status CHECK (status IN ('PENDING', 'REFUNDING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_payments_failure_reason CHECK (failure_reason IN ('DECLINED', 'REFUNDED')),
    -- A failure says why, and only a failure does.
    CONSTRAINT ck_payments_failed_has_reason CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL)),
    -- Both mean the provider charged, so there is a charge to point at.
    CONSTRAINT ck_payments_charged_has_charge_id CHECK (status NOT IN ('REFUNDING', 'COMPLETED') OR charge_id IS NOT NULL)
);
