package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.JciEccsCollectionDetail;
import in.gov.jci.hrms.entity.JciEccsDebitStatus;
import in.gov.jci.hrms.entity.Employee;

import java.math.BigDecimal;

public record JciEccsCollectionDetailResponse(
        Long id,
        Long employeeId,
        Long memberId,
        String employeeCode,
        String employeeName,
        String membershipCode,
        BigDecimal thriftAmount,
        Long termLoanId,
        int termPrincipal,
        BigDecimal termInterest,
        Long emergencyLoanId,
        int emergencyPrincipal,
        BigDecimal emergencyInterest,
        BigDecimal totalSnapshotAmount,
        JciEccsDebitStatus debitStatus,
        BigDecimal actualDebitedAmount
) {
    public static JciEccsCollectionDetailResponse from(JciEccsCollectionDetail d) {
        return from(d, null);
    }

    public static JciEccsCollectionDetailResponse from(JciEccsCollectionDetail d, Employee employee) {
        return new JciEccsCollectionDetailResponse(d.getId(), d.getEmployeeId(), d.getMember().getId(),
                employee == null ? String.valueOf(d.getEmployeeId()) : employee.getEmployeeCode(), employee == null ? null : employee.getFullName(), d.getMember().getMembershipCode(), d.getThriftAmount(),
                d.getTermLoan() == null ? null : d.getTermLoan().getId(), d.getTermPrincipal(), d.getTermInterest(),
                d.getEmergencyLoan() == null ? null : d.getEmergencyLoan().getId(), d.getEmergencyPrincipal(), d.getEmergencyInterest(),
                d.getTotalSnapshotAmount(), d.getDebitStatus(), d.getActualDebitedAmount());
    }
}
