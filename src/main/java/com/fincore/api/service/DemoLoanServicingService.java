package com.fincore.api.service;

import com.fincore.api.dto.DemoServicingResponse;
import com.fincore.api.dto.DemoServicingResponse.Installment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class DemoLoanServicingService {

    private final JdbcTemplate jdbc;

    public DemoLoanServicingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record Contract(UUID offerId, BigDecimal principal,
                            BigDecimal total, int tenure) {}

    private record ScheduleRow(Installment installment, OffsetDateTime disbursedAt) {}

    private void verifyActor(UUID actor, boolean staff) {
        String sql = staff
                ? "SELECT count(*) FROM user_accounts WHERE id = ? AND status = 'ACTIVE' AND role IN ('OPERATIONS','ADMIN')"
                : "SELECT count(*) FROM user_accounts WHERE id = ? AND status = 'ACTIVE' AND role = 'BORROWER'";
        Long count = jdbc.queryForObject(sql, Long.class, actor);
        if (count == null || count != 1L) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active authorized account required");
        }
    }

    private Contract borrowerContract(UUID borrower, UUID offerId) {
        return findContract("""
                SELECT o.id, o.principal_amount, o.total_repayment, o.tenure_months
                FROM loan_offers o
                JOIN loan_applications a ON a.id = o.application_id
                WHERE o.id = ? AND a.borrower_id = ? AND o.status = 'ACCEPTED'
                """, offerId, borrower);
    }

    private Contract staffContract(UUID applicationId, UUID offerId, boolean forWrite) {
        String sql = """
                SELECT o.id, o.principal_amount, o.total_repayment, o.tenure_months
                FROM loan_offers o
                WHERE o.id = ? AND o.application_id = ? AND o.status = 'ACCEPTED'
                """;
        return findContract(forWrite ? sql + " FOR UPDATE OF o" : sql, offerId, applicationId);
    }

    private Contract findContract(String sql, Object... parameters) {
        List<Contract> rows = jdbc.query(sql, (rs, rowNum) -> new Contract(
                rs.getObject("id", UUID.class),
                rs.getBigDecimal("principal_amount"),
                rs.getBigDecimal("total_repayment"),
                rs.getInt("tenure_months")), parameters);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Accepted loan offer not found");
        }
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public DemoServicingResponse findMine(UUID borrower, UUID offerId) {
        verifyActor(borrower, false);
        return overview(borrowerContract(borrower, offerId));
    }

    @Transactional(readOnly = true)
    public DemoServicingResponse findForStaff(UUID staff, UUID applicationId, UUID offerId) {
        verifyActor(staff, true);
        return overview(staffContract(applicationId, offerId, false));
    }

    @Transactional
    public DemoServicingResponse recordDisbursement(UUID staff, UUID applicationId, UUID offerId) {
        verifyActor(staff, true);
        Contract contract = staffContract(applicationId, offerId, true);
        // Verify the complete schedule before creating a servicing record.
        overview(contract);

        jdbc.update("""
                INSERT INTO loan_demo_disbursements (offer_id, amount, recorded_by)
                VALUES (?, ?, ?)
                ON CONFLICT (offer_id) DO NOTHING
                """, offerId, contract.principal(), staff);

        return overview(contract);
    }

    @Transactional
    public DemoServicingResponse recordInstallment(UUID staff, UUID applicationId,
                                                   UUID offerId, int installmentNumber) {
        verifyActor(staff, true);
        Contract contract = staffContract(applicationId, offerId, true);
        DemoServicingResponse current = overview(contract);

        if (current.demoDisbursementRecordedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Record demo disbursement first");
        }

        Installment requested = current.installments().stream()
                .filter(i -> i.installmentNumber() == installmentNumber)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Installment not found"));

        // Safe retry of a previously recorded installment.
        if (requested.demoPaymentRecordedAt() != null) {
            return current;
        }

        int next = current.installments().stream()
                .filter(i -> i.demoPaymentRecordedAt() == null)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT, "All installments are recorded"))
                .installmentNumber();

        if (installmentNumber != next) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Record installments in order");
        }

        jdbc.update("""
                INSERT INTO loan_demo_installment_payments
                    (offer_id, installment_number, amount, recorded_by)
                VALUES (?, ?, ?, ?)
                """, offerId, installmentNumber, requested.amount(), staff);

        return overview(contract);
    }

    private DemoServicingResponse overview(Contract contract) {
        List<ScheduleRow> rows = jdbc.query("""
                SELECT s.installment_number, s.installment_amount, s.principal_amount,
                       s.interest_amount, d.recorded_at AS disbursed_at,
                       p.recorded_at AS paid_at
                FROM loan_offer_repayment_schedule s
                LEFT JOIN loan_demo_disbursements d ON d.offer_id = s.offer_id
                LEFT JOIN loan_demo_installment_payments p
                  ON p.offer_id = s.offer_id AND p.installment_number = s.installment_number
                WHERE s.offer_id = ?
                ORDER BY s.installment_number
                """, (rs, rowNum) -> new ScheduleRow(new Installment(
                rs.getInt("installment_number"),
                rs.getBigDecimal("installment_amount"),
                rs.getBigDecimal("principal_amount"),
                rs.getBigDecimal("interest_amount"),
                rs.getObject("paid_at", OffsetDateTime.class)),
                rs.getObject("disbursed_at", OffsetDateTime.class)), contract.offerId());

        if (rows.size() != contract.tenure() || rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Complete contractual schedule required");
        }

        List<Installment> installments = rows.stream().map(ScheduleRow::installment).toList();
        BigDecimal scheduledTotal = installments.stream().map(Installment::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (scheduledTotal.compareTo(contract.total()) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Contractual repayment total mismatch");
        }

        BigDecimal recorded = installments.stream()
                .filter(i -> i.demoPaymentRecordedAt() != null)
                .map(Installment::amount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        OffsetDateTime disbursedAt = rows.getFirst().disbursedAt();
        BigDecimal remaining = contract.total().subtract(recorded);
        String status = disbursedAt == null ? "AWAITING_DEMO_DISBURSEMENT"
                : remaining.signum() == 0 ? "DEMO_REPAID" : "DEMO_ACTIVE";

        return new DemoServicingResponse(contract.offerId(), status, contract.principal(),
                contract.total(), recorded, remaining, disbursedAt, installments);
    }
}
