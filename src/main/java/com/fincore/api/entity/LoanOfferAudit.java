
package com.fincore.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "loan_offer_audit")
public class LoanOfferAudit {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(
            name = "offer_id",
            nullable = false,
            updatable = false
    )
    private UUID offerId;

    @Column(
            name = "performed_by",
            nullable = false,
            updatable = false
    )
    private UUID performedBy;

    @Column(
            nullable = false,
            length = 30,
            updatable = false
    )
    private String action;

    @Generated(event = EventType.INSERT)
    @Column(
            name = "performed_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private OffsetDateTime performedAt;

    protected LoanOfferAudit() {
        // Required by JPA
    }

    public LoanOfferAudit(
            UUID id,
            UUID offerId,
            UUID performedBy,
            String action) {

        this.id = id;
        this.offerId = offerId;
        this.performedBy = performedBy;
        this.action = action;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getPerformedBy() {
        return performedBy;
    }

    public String getAction() {
        return action;
    }

    public OffsetDateTime getPerformedAt() {
        return performedAt;
    }
}
