package com.mugen.payment.exception;

import com.mugen.shared.error.ErrorCode;
import com.mugen.web.error.ApiError;
import com.mugen.web.error.BusinessRuleException;
import com.mugen.web.error.ConflictException;

/**
 * mugen-payment's typed failures, on top of the shared hierarchy in mugen-web. Nested so
 * the whole failure vocabulary of the service reads in one screen.
 */
public final class PaymentExceptions {

    private PaymentExceptions() {
    }

    @ApiError(code = ErrorCode.DUPLICATE_IDEMPOTENCY_KEY,
            description = "An earlier request with this Idempotency-Key has no stored response: it is still "
                    + "being processed, or its outcome is being resolved. Nothing is charged twice; retry the "
                    + "same key later, and do not pay again under a new key.")
    public static class IdempotencyKeyInFlight extends ConflictException {
        public IdempotencyKeyInFlight() {
            super("An earlier request with this Idempotency-Key has not finished.");
        }
    }

    @ApiError(code = ErrorCode.BUSINESS_RULE_VIOLATION,
            description = "This Idempotency-Key was already used for a different payment. A key names one "
                    + "request; send a new key for a new payment.")
    public static class IdempotencyKeyReused extends BusinessRuleException {
        public IdempotencyKeyReused() {
            super("This Idempotency-Key was used for a different request.");
        }
    }
}
