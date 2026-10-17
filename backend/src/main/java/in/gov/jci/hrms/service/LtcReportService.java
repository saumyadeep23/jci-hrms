package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcReportSummary;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcEntitlementStatus;
import in.gov.jci.hrms.entity.LtcHandoffStatus;
import in.gov.jci.hrms.entity.LtcWithdrawalStatus;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcEntitlementLedgerRepository;
import in.gov.jci.hrms.repository.LtcServiceBookHandoffRepository;
import in.gov.jci.hrms.repository.LtcTadaHandoffRepository;
import in.gov.jci.hrms.repository.LtcWithdrawalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * LTC-9 Report Service.
 *
 * <p>Aggregates summary statistics for the HR dashboard from existing LTC tables.
 * No financial/reimbursement data — that is owned by the TA/DA module.
 * Read-only — creates no new records.
 */
@Service
@Transactional(readOnly = true)
public class LtcReportService {

    private final LtcApplicationRepository applicationRepository;
    private final LtcEntitlementLedgerRepository entitlementRepository;
    private final LtcWithdrawalRepository withdrawalRepository;
    private final LtcServiceBookHandoffRepository serviceBookHandoffRepository;
    private final LtcTadaHandoffRepository tadaHandoffRepository;
    private final EntityManager em;

    public LtcReportService(
            LtcApplicationRepository applicationRepository,
            LtcEntitlementLedgerRepository entitlementRepository,
            LtcWithdrawalRepository withdrawalRepository,
            LtcServiceBookHandoffRepository serviceBookHandoffRepository,
            LtcTadaHandoffRepository tadaHandoffRepository,
            EntityManager em) {
        this.applicationRepository = applicationRepository;
        this.entitlementRepository = entitlementRepository;
        this.withdrawalRepository = withdrawalRepository;
        this.serviceBookHandoffRepository = serviceBookHandoffRepository;
        this.tadaHandoffRepository = tadaHandoffRepository;
        this.em = em;
    }

    public LtcReportSummary buildSummary() {
        LtcReportSummary s = new LtcReportSummary();

        // Entitlement by status
        s.setEntitlementByStatus(countEntitlementByStatus());

        // Application by status
        s.setApplicationByStatus(countApplicationByStatus());

        // Pending workflow: HR action required
        long pending = applicationRepository.findByStatusInOrderBySubmittedAtAsc(
                Arrays.asList(LtcApplicationStatus.SUBMITTED, LtcApplicationStatus.UNDER_SCRUTINY,
                        LtcApplicationStatus.RECOMMENDED)).size();
        s.setPendingWorkflowCount(pending);

        // Pending withdrawal approvals
        s.setPendingWithdrawalApprovals(
                withdrawalRepository.countByStatus(LtcWithdrawalStatus.PENDING_APPROVAL));

        // Carry-forward stats
        s.setCarryForwardAvailableCount(countCarryForwardByStatus(true, LtcEntitlementStatus.AVAILABLE));
        s.setCarryForwardExpiredCount(countCarryForwardByStatus(true, LtcEntitlementStatus.EXPIRED));
        s.setOrdinaryExpiredCount(countCarryForwardByStatus(false, LtcEntitlementStatus.EXPIRED));

        // Handoff exceptions
        s.setServiceBookHandoffFailures(
                serviceBookHandoffRepository.countByHandoffStatus(LtcHandoffStatus.FAILED));
        s.setTadaHandoffPending(
                tadaHandoffRepository.countByHandoffStatus(LtcHandoffStatus.PENDING));

        // By LTC type
        s.setApplicationByLtcType(countApplicationByLtcType());

        // By block period
        s.setEntitlementByBlock(countEntitlementByBlock());

        return s;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> countEntitlementByStatus() {
        List<Object[]> rows = em.createQuery(
                "SELECT e.status, COUNT(e) FROM LtcEntitlementLedger e GROUP BY e.status")
                .getResultList();
        Map<String, Long> m = new LinkedHashMap<>();
        for (Object[] r : rows) {
            m.put(r[0].toString(), (Long) r[1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> countApplicationByStatus() {
        List<Object[]> rows = em.createQuery(
                "SELECT a.status, COUNT(a) FROM LtcApplication a GROUP BY a.status")
                .getResultList();
        Map<String, Long> m = new LinkedHashMap<>();
        for (Object[] r : rows) {
            m.put(r[0].toString(), (Long) r[1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private long countCarryForwardByStatus(boolean isCarryForward, LtcEntitlementStatus status) {
        List<Long> rows = em.createQuery(
                "SELECT COUNT(e) FROM LtcEntitlementLedger e " +
                "WHERE e.carryForward = :cf AND e.status = :status", Long.class)
                .setParameter("cf", isCarryForward)
                .setParameter("status", status)
                .getResultList();
        return rows.isEmpty() ? 0L : rows.get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> countApplicationByLtcType() {
        List<Object[]> rows = em.createQuery(
                "SELECT a.ltcType, COUNT(a) FROM LtcApplication a GROUP BY a.ltcType")
                .getResultList();
        Map<String, Long> m = new LinkedHashMap<>();
        for (Object[] r : rows) {
            m.put(r[0] != null ? r[0].toString() : "UNKNOWN", (Long) r[1]);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> countEntitlementByBlock() {
        List<Object[]> rows = em.createQuery(
                "SELECT e.blockStartYear, e.blockEndYear, COUNT(e) " +
                "FROM LtcEntitlementLedger e " +
                "WHERE e.blockStartYear IS NOT NULL " +
                "GROUP BY e.blockStartYear, e.blockEndYear " +
                "ORDER BY e.blockStartYear DESC")
                .getResultList();
        Map<String, Long> m = new LinkedHashMap<>();
        for (Object[] r : rows) {
            String key = r[0] + "-" + r[1];
            m.put(key, (Long) r[2]);
        }
        return m;
    }
}
