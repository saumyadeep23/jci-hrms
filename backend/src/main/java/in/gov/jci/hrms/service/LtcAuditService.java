package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcAuditEntry;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationAction;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.entity.LtcServiceBookHandoff;
import in.gov.jci.hrms.entity.LtcTadaHandoff;
import in.gov.jci.hrms.entity.LtcWithdrawal;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LtcApplicationActionRepository;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcSanctionLedgerRepository;
import in.gov.jci.hrms.repository.LtcServiceBookHandoffRepository;
import in.gov.jci.hrms.repository.LtcTadaHandoffRepository;
import in.gov.jci.hrms.repository.LtcWithdrawalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * LTC-9 Audit Service.
 *
 * <p>Produces a read-only chronological audit trail for a single LTC application
 * by aggregating from existing immutable records. Does NOT create a competing
 * audit source — all data comes from LTC-3 through LTC-8 tables.
 */
@Service
@Transactional(readOnly = true)
public class LtcAuditService {

    private final LtcApplicationRepository applicationRepository;
    private final LtcApplicationActionRepository actionRepository;
    private final LtcSanctionLedgerRepository sanctionLedgerRepository;
    private final LtcWithdrawalRepository withdrawalRepository;
    private final LtcServiceBookHandoffRepository serviceBookHandoffRepository;
    private final LtcTadaHandoffRepository tadaHandoffRepository;

    public LtcAuditService(
            LtcApplicationRepository applicationRepository,
            LtcApplicationActionRepository actionRepository,
            LtcSanctionLedgerRepository sanctionLedgerRepository,
            LtcWithdrawalRepository withdrawalRepository,
            LtcServiceBookHandoffRepository serviceBookHandoffRepository,
            LtcTadaHandoffRepository tadaHandoffRepository) {
        this.applicationRepository = applicationRepository;
        this.actionRepository = actionRepository;
        this.sanctionLedgerRepository = sanctionLedgerRepository;
        this.withdrawalRepository = withdrawalRepository;
        this.serviceBookHandoffRepository = serviceBookHandoffRepository;
        this.tadaHandoffRepository = tadaHandoffRepository;
    }

    /**
     * Full chronological audit trail for a single LTC application.
     * Uses the application's internal ID for lookup.
     */
    public List<LtcAuditEntry> getAuditTrail(Long applicationId) {
        LtcApplication app = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));

        List<LtcAuditEntry> entries = new ArrayList<>();

        // 1. Application created
        entries.add(new LtcAuditEntry(
                app.getCreatedAt(), "APPLICATION_ACTION", "CREATE",
                app.getEmployeeCode(),
                "LTC application created (DRAFT)",
                "ref=" + app.getApplicationRef() + " type=" + app.getLtcType(),
                app.getId()));

        // 2. Workflow action history (immutable)
        List<LtcApplicationAction> actions = actionRepository
                .findByApplication_IdOrderByActedAtAsc(applicationId);
        for (LtcApplicationAction action : actions) {
            entries.add(new LtcAuditEntry(
                    action.getActedAt(), "APPLICATION_ACTION", action.getActionType().name(),
                    action.getActorEmployeeCode(),
                    action.getFromStatus().name() + " → " + action.getToStatus().name(),
                    action.getActionReason(),
                    action.getId()));
        }

        // 3. Sanction record (if sanctioned)
        if (app.getSanctionId() != null) {
            Optional<LtcSanctionLedger> sanction = sanctionLedgerRepository.findById(app.getSanctionId());
            sanction.ifPresent(s -> {
                entries.add(new LtcAuditEntry(
                        s.getSanctionedAt(), "SANCTION", "SANCTIONED",
                        s.getSanctioningAuthorityName() != null ? s.getSanctioningAuthorityName() : null,
                        "LTC sanctioned: ref=" + s.getSanctionReference(),
                        "regime=" + s.getRegime() + " entitlementType=" + s.getEntitlementType(),
                        s.getId()));

                // Service book handoff
                serviceBookHandoffRepository.findBySanction_Id(s.getId()).ifPresent(sbh -> entries.add(
                        new LtcAuditEntry(
                                sbh.getCreatedAt(), "SERVICE_BOOK_HANDOFF",
                                sbh.getHandoffStatus().name(),
                                null,
                                "Service book handoff: " + sbh.getHandoffStatus(),
                                sbh.getFailureReason(),
                                sbh.getId())));

                // TA/DA handoff
                tadaHandoffRepository.findBySanction_Id(s.getId()).ifPresent(tada -> entries.add(
                        new LtcAuditEntry(
                                tada.getCreatedAt(), "TADA_HANDOFF",
                                tada.getHandoffStatus().name(),
                                null,
                                "TA/DA handoff: " + tada.getHandoffStatus(),
                                tada.getFailureReason() != null ? tada.getFailureReason()
                                        : tada.getCancellationStatus(),
                                tada.getId())));
            });
        }

        // 4. Withdrawal records
        List<LtcWithdrawal> withdrawals = withdrawalRepository
                .findLatestByApplicationIds(List.of(applicationId));
        for (LtcWithdrawal wd : withdrawals) {
            entries.add(new LtcAuditEntry(
                    wd.getRequestedAt(), "WITHDRAWAL", "WITHDRAW_REQUEST",
                    wd.getRequestedByEmployeeCode(),
                    "Withdrawal requested: " + (wd.isPostSanction() ? "post-sanction" : "pre-sanction"),
                    wd.getWithdrawalReason(),
                    wd.getId()));
            if (wd.getReviewedAt() != null) {
                entries.add(new LtcAuditEntry(
                        wd.getReviewedAt(), "WITHDRAWAL", wd.getStatus().name(),
                        wd.getReviewedByEmployeeCode(),
                        "Withdrawal " + wd.getStatus().name().toLowerCase() + " by HR",
                        wd.getReviewRemarks(),
                        wd.getId()));
            }
        }

        // Sort chronologically
        entries.sort(Comparator.comparing(LtcAuditEntry::getEventAt));
        return entries;
    }
}
