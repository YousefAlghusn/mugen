package com.mugen.payment.exception;

import com.mugen.shared.error.ErrorCode;
import com.mugen.web.error.ApiError;
import com.mugen.web.error.AppException;
import com.mugen.web.error.BusinessRuleException;
import com.mugen.web.error.ConflictException;
import lombok.Getter;

import java.util.UUID;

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

    /** The provider may have the money and nothing here can say: its key stays claimed, so no retry charges again. */
    @ApiError(description = "The provider may have taken the money and its outcome could not be confirmed. "
            + "Do not pay again, under this key or a new one: quote the traceId to support.")
    @Getter
    public static class OutcomeUnknown extends AppException {
        private final UUID paymentId;

        public OutcomeUnknown(UUID paymentId, Throwable cause) {
            super("The outcome of payment %s could not be confirmed. Do not pay again; quote the traceId to support."
                    .formatted(paymentId), cause);
            this.paymentId = paymentId;
        }
    }

    @ApiError(code = ErrorCode.PAYMENT_FAILED,
            description = "The payment was declined, or it could not be recorded and the charge was given back. "
                    + "No money was taken. The same Idempotency-Key keeps returning this answer; to try again, "
                    + "send a new one.")
    public static class PaymentFailed extends BusinessRuleException {
        public PaymentFailed(UUID paymentId) {
            super("Payment %s did not go through. No money was taken.".formatted(paymentId));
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
