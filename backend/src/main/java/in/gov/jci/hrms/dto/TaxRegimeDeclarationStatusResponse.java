package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.TaxRegimeType;

import java.time.Instant;

/**
 * selectedRegime is always populated (NEW when the employee never declared, matching
 * PayrollTdsEngine's own fallback) - declared/declaredAt/remarks distinguish an employee's own
 * submitted NEW election from that unselected default.
 */
public record TaxRegimeDeclarationStatusResponse(
        Long employeeId,
        String employeeCode,
        String financialYear,
        String assessmentYear,
        TaxRegimeType selectedRegime,
        boolean declared,
        Instant declaredAt,
        String remarks,
        boolean declarationsOpen,
        Instant opensAt,
        Instant deadline
) {
}
