package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.HistoricalHalfDayRhAuditResponse;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class HistoricalRhAuditService {
    private final LeaveApplicationRepository applicationRepository;
    private final LeaveBalanceRepository balanceRepository;
    private final LeaveLedgerEntryRepository ledgerRepository;

    public HistoricalRhAuditService(LeaveApplicationRepository applicationRepository,
            LeaveBalanceRepository balanceRepository, LeaveLedgerEntryRepository ledgerRepository) {
        this.applicationRepository = applicationRepository;
        this.balanceRepository = balanceRepository;
        this.ledgerRepository = ledgerRepository;
    }

    public List<HistoricalHalfDayRhAuditResponse> audit() {
        return applicationRepository.findAll().stream()
                .filter(a -> "RH".equals(a.getLeaveType().getCode()))
                .filter(a -> a.getTotalDays().compareTo(new BigDecimal("0.5")) == 0
                        || a.getLeaveSession() != LeaveSession.FULL_DAY)
                .map(a -> {
                    LeaveBalance balance = balanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(
                            a.getEmployee().getId(), a.getLeaveType().getId(), a.getStartDate().getYear()).orElse(null);
                    List<String> effects = ledgerRepository.findByEmployeeId(a.getEmployee().getId()).stream()
                            .filter(e -> e.getRelatedLeaveApplication() != null
                                    && e.getRelatedLeaveApplication().getId().equals(a.getId()))
                            .map(e -> e.getEntryDate() + ": " + e.getSource() + " " + e.getDeltaDays()
                                    + " days — " + e.getDescription())
                            .toList();
                    return new HistoricalHalfDayRhAuditResponse(a.getId(), a.getEmployee().getId(),
                            a.getEmployee().getEmployeeCode(), a.getStartDate(), a.getTotalDays(), a.getLeaveSession(),
                            a.getStatus(), a.getStatus() == LeaveApplicationStatus.APPROVED,
                            balance != null ? balance.getUsedDays() : null,
                            balance != null ? balance.getReservedDays() : null, effects,
                            "PRESERVE_AS_HISTORICAL_EXCEPTION_REQUIRES_HR_REVIEW_NO_AUTOMATIC_REWRITE");
                }).toList();
    }
}
