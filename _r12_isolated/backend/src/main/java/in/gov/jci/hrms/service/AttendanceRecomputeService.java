package in.gov.jci.hrms.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;

/**
 * Re-derives the authoritative daily result of a date range from the evidence, after the evidence or a Leave-owned fact changed (a cancelled / converted sanctioned leave, a
 * regularization decision, a V115 condonation reversal, a roster correction). It runs AFTER the triggering transaction commits (so it reads the committed truth), one date per
 * transaction, best-effort: a failure of one day is logged and never fails or rolls back the business action that caused it.
 *
 * If a recomputed day falls in an already FINALISED period, {@link AttendanceAggregationService} hands it to {@link AttendanceCorrectionService}, which raises the single
 * canonical correction requirement - the snapshot itself is never altered.
 */
@Service
public class AttendanceRecomputeService {

    private static final Logger log = LoggerFactory.getLogger(AttendanceRecomputeService.class);

    private final AttendanceAggregationService aggregationService;

    public AttendanceRecomputeService(AttendanceAggregationService aggregationService) {
        this.aggregationService = aggregationService;
    }

    public void recomputeAfterCommit(Long employeeId, LocalDate from, LocalDate to, String reason) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            recompute(employeeId, from, to, reason);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                recompute(employeeId, from, to, reason);
            }
        });
    }

    public void recompute(Long employeeId, LocalDate from, LocalDate to, String reason) {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        for (LocalDate d = from; !d.isAfter(to) && !d.isAfter(today); d = d.plusDays(1)) {
            try {
                aggregationService.evaluateDay(employeeId, d, reason);
            } catch (RuntimeException e) {
                log.warn("Recompute of {} for employee {} ({}) skipped: {}", d, employeeId, reason, e.getMessage());
            }
        }
    }
}
