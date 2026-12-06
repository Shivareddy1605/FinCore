
package com.fincore.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "loan_offers")
public class LoanOffer {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(
            name = "application_id",
            nullable = false,
            updatable = false
    )
    private UUID applicationId;

    @Column(nullable = false, updatable = false)
    private Integer version;

    @Column(
            name = "principal_amount",
            nullable = false,
            precision = 15,
            scale = 2
    )
    private BigDecimal principalAmount;

    @Column(
            name = "annual_interest_rate",
            nullable = false,
            precision = 7,
            scale = 4
    )
    private BigDecimal annualInterestRate;

    @Column(
            name = "tenure_months",
            nullable = false
    )
    private Integer tenureMonths;

    @Column(
            name = "total_interest",
            nullable = false,
            precision = 15,
            scale = 2
    )
    private BigDecimal totalInterest;

    @Column(
            name = "total_repayment",
            nullable = false,
            precision = 15,
            scale = 2
    )
    private BigDecimal totalRepayment;

    @Column(nullable = false, length = 20)
    private String status;

    @Generated(event = EventType.INSERT)
    @Column(
            name = "created_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private OffsetDateTime createdAt;

    @Column(name = "issued_at")
    private OffsetDateTime issuedAt;

    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    protected LoanOffer() {
        // Required by JPA.
    }

    public LoanOffer(
            UUID id,
            UUID applicationId,
            Integer version,
            BigDecimal principalAmount,
            BigDecimal annualInterestRate,
            Integer tenureMonths,
            BigDecimal totalInterest,
            BigDecimal totalRepayment,
            String status) {

        this.id = id;
        this.applicationId = applicationId;
        this.version = version;
        this.principalAmount = principalAmount;
        this.annualInterestRate = annualInterestRate;
        this.tenureMonths = tenureMonths;
        this.totalInterest = totalInterest;
        this.totalRepayment = totalRepayment;
        this.status = status;
    }

    // ==========================================
    // CONTROLLED ISSUANCE
    // ==========================================

    public void issue(
            OffsetDateTime issuedAt,
            OffsetDateTime expiresAt) {

        requireStatus("DRAFT", "issue");

        if (issuedAt == null || expiresAt == null) {

            throw new IllegalArgumentException(
                    "Validity timestamps are required"
            );
        }

        if (!expiresAt.isAfter(issuedAt)) {

            throw new IllegalArgumentException(
                    "Expiration must be after issuance"
            );
        }

        if (createdAt != null
                && issuedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Issuance cannot precede creation"
            );
        }

        if (this.issuedAt != null
                || this.expiresAt != null) {

            throw new IllegalStateException(
                    "Offer validity timestamps are already assigned"
            );
        }

        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.status = "ISSUED";
    }

    // ==========================================
    // CONTROLLED LIFECYCLE TRANSITIONS
    // ==========================================

    public void accept() {

        requireStatus("ISSUED", "accept");

        this.status = "ACCEPTED";
    }

    public void expire() {

        requireStatus("ISSUED", "expire");

        this.status = "EXPIRED";
    }

    public void withdraw() {

        if (!isDraft() && !isIssued()) {

            throw new IllegalStateException(
                    "Cannot withdraw loan offer from status: "
                            + status
            );
        }

        this.status = "WITHDRAWN";
    }

    private void requireStatus(
            String expectedStatus,
            String operation) {

        if (!expectedStatus.equals(this.status)) {

            throw new IllegalStateException(
                    "Cannot " + operation
                            + " loan offer from status: "
                            + this.status
                            + ". Required status: "
                            + expectedStatus
            );
        }
    }

    // ==========================================
    // STATUS QUERY METHODS
    // ==========================================

    public boolean isDraft() {
        return "DRAFT".equals(status);
    }

    public boolean isIssued() {
        return "ISSUED".equals(status);
    }

    public boolean isAccepted() {
        return "ACCEPTED".equals(status);
    }

    public boolean isExpired() {
        return "EXPIRED".equals(status);
    }

    public boolean isWithdrawn() {
        return "WITHDRAWN".equals(status);
    }

    public boolean isTerminal() {

        return isAccepted()
                || isExpired()
                || isWithdrawn();
    }

    // ==========================================
    // GETTERS
    // ==========================================

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public Integer getVersion() {
        return version;
    }

    public BigDecimal getPrincipalAmount() {
        return principalAmount;
    }

    public BigDecimal getAnnualInterestRate() {
        return annualInterestRate;
    }

    public Integer getTenureMonths() {
        return tenureMonths;
    }

    public BigDecimal getTotalInterest() {
        return totalInterest;
    }

    public BigDecimal getTotalRepayment() {
        return totalRepayment;
    }

    public String getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getIssuedAt() {
        return issuedAt;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }
}
