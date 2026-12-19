package com.mugen.payment.repository;

import com.mugen.payment.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /**
     * One statement, not a read and a write: behind a completion that is still committing,
     * Postgres waits for its row lock and then checks the status again. A read would see PENDING.
     */
    @Modifying
    @Query("""
            update Payment p set p.status = REFUNDING, p.chargeId = :chargeId, p.updatedAt = instant
            where p.id = :id and p.status = PENDING
            """)
    int claimRefund(@Param("id") UUID id, @Param("chargeId") String chargeId);
}
