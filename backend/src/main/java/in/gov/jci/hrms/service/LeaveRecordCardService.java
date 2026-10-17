package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LeaveRecordCardEntryResponse;
import in.gov.jci.hrms.dto.LeaveRecordCardResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class LeaveRecordCardService {
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final LeaveTypeRepository typeRepository;
    private final LeaveBalanceRepository balanceRepository;
    private final LeaveApplicationRepository applicationRepository;
    private final LeaveLedgerEntryRepository ledgerRepository;
    private final LeaveApplicationActionRepository actionRepository;

    public LeaveRecordCardService(LeaveTypeRepository typeRepository, LeaveBalanceRepository balanceRepository,
            LeaveApplicationRepository applicationRepository, LeaveLedgerEntryRepository ledgerRepository,
            LeaveApplicationActionRepository actionRepository) {
        this.typeRepository = typeRepository;
        this.balanceRepository = balanceRepository;
        this.applicationRepository = applicationRepository;
        this.ledgerRepository = ledgerRepository;
        this.actionRepository = actionRepository;
    }

    public List<LeaveRecordCardResponse> get(Long employeeId, int year) {
        return List.of("CL", "RH").stream().map(code -> build(employeeId, year,
                typeRepository.findByCode(code).orElse(null))).filter(java.util.Objects::nonNull).toList();
    }

    private LeaveRecordCardResponse build(Long employeeId, int year, LeaveType type) {
        if (type == null) return null;
        BigDecimal opening = balanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(employeeId, type.getId(), year)
                .map(LeaveBalance::getCreditedDays).orElse(BigDecimal.ZERO);
        List<RawEntry> raw = new ArrayList<>();

        applicationRepository.findByEmployeeId(employeeId).stream()
                .filter(a -> a.getLeaveType().getId().equals(type.getId()))
                .filter(a -> a.getStatus() == LeaveApplicationStatus.APPROVED)
                .filter(a -> a.getStartDate().getYear() == year)
                .forEach(a -> {
                    List<LeaveApplicationAction> actions = actionRepository.findByApplicationIdOrderByCreatedAtAsc(a.getId());
                    LeaveApplicationAction sanction = actions.stream()
                            .filter(x -> x.getActionType() == LeaveActionType.SANCTION).reduce((x, y) -> y).orElse(null);
                    String authority = sanction != null ? sanction.getActionBy().getFullName()
                            : a.getApproverEmployee() != null ? a.getApproverEmployee().getFullName() : "Sanctioning authority";
                    var date = sanction != null ? sanction.getCreatedAt().atZone(IST).toLocalDate()
                            : a.getUpdatedAt().atZone(IST).toLocalDate();
                    raw.add(new RawEntry(date, a.getTotalDays().negate(), "APPROVED_LEAVE",
                            a.getReason(), authority, a.getId(), null));
                });

        ledgerRepository.findByEmployeeId(employeeId).stream()
                .filter(e -> e.getLeaveType().getId().equals(type.getId()))
                .filter(e -> e.getEntryDate().getYear() == year)
                .filter(e -> e.getSource() == LeaveLedgerSource.AUTO_LATE_DEDUCTION
                        || e.getSource() == LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND)
                .forEach(e -> {
                    boolean reversal = e.getSource() == LeaveLedgerSource.ATTENDANCE_PENALTY_REFUND;
                    // A linked reversal names who authorised it and which penalty it neutralises; the original debit row stays exactly as posted.
                    var by = e.getApproverEmployee() != null ? e.getApproverEmployee() : e.getActorEmployee();
                    var poster = e.getActorEmployee();
                    String reason = reversal && e.getReversalOf() != null ? e.getDescription() + " [reverses ledger #" + e.getReversalOf().getId() + "]" : e.getDescription();
                    raw.add(new RawEntry(e.getEntryDate(), e.getDeltaDays(), reversal ? "REVERSAL" : "LATE_ATTENDANCE_DEDUCTION",
                            reason, !reversal || by == null ? "Attendance system"
                                    : poster != null && !poster.getId().equals(by.getId()) ? "Approved: " + by.getFullName() + " | Posted by: " + poster.getFullName() : by.getFullName(), null, e.getId()));
                });

        raw.sort(Comparator.comparing(RawEntry::date)
                .thenComparing(e -> e.applicationId() != null ? e.applicationId() : Long.MAX_VALUE)
                .thenComparing(e -> e.ledgerId() != null ? e.ledgerId() : Long.MAX_VALUE));
        BigDecimal running = opening;
        List<LeaveRecordCardEntryResponse> entries = new ArrayList<>();
        for (RawEntry entry : raw) {
            running = running.add(entry.delta());
            entries.add(new LeaveRecordCardEntryResponse(entry.date(), entry.delta(), entry.type(), entry.reason(),
                    entry.authority(), running, entry.applicationId(), entry.ledgerId()));
        }
        return new LeaveRecordCardResponse(year, type.getId(), type.getCode(), type.getName(), opening, running, entries);
    }

    private record RawEntry(java.time.LocalDate date, BigDecimal delta, String type, String reason,
            String authority, Long applicationId, Long ledgerId) { }
}
