
package com.fincore.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "loan_offer_repayment_schedule",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_offer_installment_number",
                        columnNames = {
                                "offer_id",
                                "installment_number"
                        }
                )
        }
)
public class LoanOfferRepaymentSchedule {

    @Id
    @Column(
            nullable = false,
            updatable = false
    )
    private UUID id;

    @Column(
            name = "offer_id",
            nullable = false,
            updatable = false
    )
    private UUID offerId;

    @Column(
            name = "installment_number",
            nullable = false,
            updatable = false
    )
    private Integer installmentNumber;

    @Column(
            name = "opening_balance",
            nullable = false,
            precision = 15,
            scale = 2,
            updatable = false
    )
    private BigDecimal openingBalance;

    @Column(
            name = "installment_amount",
            nullable = false,
            precision = 15,
            scale = 2,
            updatable = false
    )
    private BigDecimal installmentAmount;

    @Column(
            name = "principal_amount",
            nullable = false,
            precision = 15,
            scale = 2,
            updatable = false
    )
    private BigDecimal principalAmount;

    @Column(
            name = "interest_amount",
            nullable = false,
            precision = 15,
            scale = 2,
            updatable = false
    )
    private BigDecimal interestAmount;

    @Column(
            name = "closing_balance",
            nullable = false,
            precision = 15,
            scale = 2,
            updatable = false
    )
    private BigDecimal closingBalance;

    @Generated(event = EventType.INSERT)
    @Column(
            name = "created_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private OffsetDateTime createdAt;

    protected LoanOfferRepaymentSchedule() {
        // Required by JPA
    }

    public LoanOfferRepaymentSchedule(
            UUID id,
            UUID offerId,
            Integer installmentNumber,
            BigDecimal openingBalance,
            BigDecimal installmentAmount,
            BigDecimal principalAmount,
            BigDecimal interestAmount,
            BigDecimal closingBalance) {

        this.id = id;
        this.offerId = offerId;
        this.installmentNumber = installmentNumber;
        this.openingBalance = openingBalance;
        this.installmentAmount = installmentAmount;
        this.principalAmount = principalAmount;
        this.interestAmount = interestAmount;
        this.closingBalance = closingBalance;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public Integer getInstallmentNumber() {
        return installmentNumber;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public BigDecimal getInstallmentAmount() {
        return installmentAmount;
    }

    public BigDecimal getPrincipalAmount() {
        return principalAmount;
    }

    public BigDecimal getInterestAmount() {
        return interestAmount;
    }

    public BigDecimal getClosingBalance() {
        return closingBalance;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
