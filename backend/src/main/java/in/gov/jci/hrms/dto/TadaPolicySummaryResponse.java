package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TadaPolicy;

import java.time.LocalDate;

public record TadaPolicySummaryResponse(
        Long id,
        String policyCode,
        String policyName,
        String status,
        String scope,
        String approvalReference,
        int version,
        LocalDate effectiveFrom,
        LocalDate effectiveTo
) {
    public static TadaPolicySummaryResponse from(TadaPolicy p) {
        return new TadaPolicySummaryResponse(
                p.getId(), p.getPolicyCode(), p.getPolicyName(), p.getStatus(), p.getScope(),
                p.getApprovalReference(), p.getVersion(), p.getEffectiveFrom(), p.getEffectiveTo());
    }
}
