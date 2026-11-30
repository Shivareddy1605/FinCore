
package com.fincore.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "loan_offers")
public class LoanOffer {

    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(nullable = false, updatable = false)
    private Integer version;

    @Column(name = "principal_amount", nullable = false,
            precision = 15, scale = 2)
    private BigDecimal principalAmount;

    @Column(name = "annual_interest_rate", nullable = false,
            precision = 7, scale = 4)
    private BigDecimal annualInterestRate;

    @Column(name = "tenure_months", nullable = false)
    private Integer tenureMonths;

    @Column(name = "total_interest", nullable = false,
            precision = 15, scale = 2)
    private BigDecimal totalInterest;

    @Column(name = "total_repayment", nullable = false,
            precision = 15, scale = 2)
    private BigDecimal totalRepayment;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "created_at", nullable = false,
            insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected LoanOffer() {
        // Required by JPA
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
}
