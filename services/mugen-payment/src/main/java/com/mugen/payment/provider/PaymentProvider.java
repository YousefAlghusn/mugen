package com.mugen.payment.provider;

import java.math.BigDecimal;
import java.util.UUID;

/** Whoever moves the money. The saga needs two things of it: a charge, and a way to undo one. */
public interface PaymentProvider {

    /**
     * Approved with the provider's reference, or declined. An exception means the outcome
     * is unknown — the money may have moved — and is never a decline.
     *
     * @param paymentId our payment, for the provider's records
     */
    ChargeResult charge(UUID paymentId, BigDecimal amount, String currency);

    /** Gives an approved charge back in full. */
    void refund(String chargeId);
}
