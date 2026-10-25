package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.PayrollSalarySlipDispatchRecipient;

import java.time.Instant;

public record PayrollSalarySlipDispatchRecipientResponse(
        Long id,
        Long employeeId,
        String employeeName,
        String empCode,
        String emailAddress,
        String status,
        String errorMessage,
        int attemptCount,
        Instant sentAt,
        String attachmentName) {

    public static PayrollSalarySlipDispatchRecipientResponse from(PayrollSalarySlipDispatchRecipient recipient) {
        return new PayrollSalarySlipDispatchRecipientResponse(
                recipient.getId(),
                recipient.getEmployee() != null ? recipient.getEmployee().getId() : null,
                recipient.getEmployee() != null ? recipient.getEmployee().getFullName() : null,
                recipient.getEmployee() != null ? recipient.getEmployee().getEmployeeCode() : null,
                recipient.getEmailAddress(),
                recipient.getStatus().name(),
                recipient.getErrorMessage(),
                recipient.getAttemptCount(),
                recipient.getSentAt(),
                recipient.getAttachmentName());
    }
}
