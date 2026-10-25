package in.gov.jci.hrms.dto;

import java.util.List;

public record TdsDeclarationComplianceResponse(
        String financialYear, int oldCount, int submittedNewCount, int pendingCount, int defaultedNewCount,
        List<TdsDeclarationComplianceRow> rows) {
}
