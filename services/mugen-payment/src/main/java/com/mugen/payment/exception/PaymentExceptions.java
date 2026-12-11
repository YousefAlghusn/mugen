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
            description = "A request with this Idempotency-Key is still being processed. Retry once it has "
                    + "finished: the retry returns that request's response, and nothing is charged twice.")
    public static class IdempotencyKeyInFlight extends ConflictException {
        public IdempotencyKeyInFlight() {
            super("A request with this Idempotency-Key is still in progress.");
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
