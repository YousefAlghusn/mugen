package com.mugen.payment.provider;

/** What a provider answered to a charge: one of exactly two outcomes, so a switch over it is total. */
public sealed interface ChargeResult {

    record Approved(String chargeId) implements ChargeResult {
    }

    record Declined() implements ChargeResult {
    }
}
