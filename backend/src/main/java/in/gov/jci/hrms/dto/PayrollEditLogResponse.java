package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PayrollEditLog;

import java.math.BigDecimal;
import java.time.Instant;

/** Payroll Workspace Review & Edit / History & Audit tabs' audit-trail view of one PayrollEditLog (V78) row - before/after value, actor, timestamp. */
public record PayrollEditLogResponse(
        Long id,
        Long tranId,
        Long employeeId,
        String employeeName,
        String empCode,
        int headCount,
        BigDecimal oldAmount,
        BigDecimal newAmount,
        String changeReason,
        Long editedByEmployeeId,
        String editedByName,
        Instant editedAt) {

    public static PayrollEditLogResponse from(PayrollEditLog log) {
        return new PayrollEditLogResponse(
                log.getId(),
                log.getRecord().getTranId(),
                log.getEmployee().getId(),
                log.getEmployee().getFullName(),
                log.getRecord().getEmpCode(),
                log.getHeadCount(),
                log.getOldAmount(),
                log.getNewAmount(),
                log.getChangeReason(),
                log.getEditedBy() != null ? log.getEditedBy().getId() : null,
                log.getEditedBy() != null ? log.getEditedBy().getFullName() : null,
                log.getEditedAt());
    }
}
