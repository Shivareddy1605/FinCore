
package com.fincore.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "loan_application_decisions")
public class LoanApplicationDecision {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "application_id", nullable = false,
            updatable = false)
    private UUID applicationId;

    @Column(name = "decided_by", nullable = false,
            updatable = false)
    private UUID decidedBy;

    @Column(nullable = false, length = 20,
            updatable = false)
    private String decision;

    @Column(nullable = false, length = 1000,
            updatable = false)
    private String reason;

    @Column(name = "decided_at", nullable = false,
            insertable = false, updatable = false)
    private OffsetDateTime decidedAt;

    protected LoanApplicationDecision() {
        // Required by JPA
    }

    public LoanApplicationDecision(
            UUID id,
            UUID applicationId,
            UUID decidedBy,
            String decision,
            String reason) {

        this.id = id;
        this.applicationId = applicationId;
        this.decidedBy = decidedBy;
        this.decision = decision;
        this.reason = reason;
    }

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public String getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    public OffsetDateTime getDecidedAt() {
        return decidedAt;
    }
}
