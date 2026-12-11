package com.mugen.payment.provider;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The only provider there is: no money moves. It keeps every charge in memory so what
 * the saga did to it — charged once, refunded — can be checked from outside.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FakePaymentProvider implements PaymentProvider {

    private final FakePaymentProviderProperties fakePaymentProviderProperties;
    private final Map<String, Charge> charges = new ConcurrentHashMap<>();

    /** One charge as the provider remembers it. */
    public record Charge(String chargeId, UUID paymentId, BigDecimal amount, String currency, boolean refunded) {
    }

    @Override
    public ChargeResult charge(UUID paymentId, BigDecimal amount, String currency) {
        if (amount.compareTo(fakePaymentProviderProperties.declineAbove()) > 0) {
            log.debug("Fake provider declined paymentId={}", paymentId);
            return new ChargeResult.Declined();
        }
        String chargeId = "fake_" + UUID.randomUUID();
        charges.put(chargeId, new Charge(chargeId, paymentId, amount, currency, false));
        log.debug("Fake provider charged paymentId={} chargeId={}", paymentId, chargeId);
        return new ChargeResult.Approved(chargeId);
    }

    @Override
    public void refund(String chargeId) {
        Charge charge = charges.computeIfPresent(chargeId,
                (id, existing) -> new Charge(id, existing.paymentId(), existing.amount(), existing.currency(), true));
        if (charge == null) {
            throw new IllegalArgumentException("No charge %s to refund".formatted(chargeId));
        }
        log.debug("Fake provider refunded paymentId={} chargeId={}", charge.paymentId(), chargeId);
    }

    public List<Charge> chargesFor(UUID paymentId) {
        return charges.values().stream().filter(charge -> charge.paymentId().equals(paymentId)).toList();
    }
}
