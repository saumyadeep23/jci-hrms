package in.gov.jci.hrms.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Employee portal: create/update draft TA/DA claim (Step 1 - claim and journey details).
 * All fields are validated at submit time; DRAFT creation accepts partial input.
 */
public record TravelClaimRequest(
        String priorApprovalReference,
        LocalDate priorApprovalDate,
        String purpose,
        String approvalParticulars,
        LocalDate tourStartDate,
        LocalDate tourEndDate,
        BigDecimal advanceReceived,
        String claimRemarks,
        String tourNature
) {
    /** Compatibility constructor for TA1 clients/tests predating claim-level tour nature. */
    public TravelClaimRequest(String priorApprovalReference, LocalDate priorApprovalDate, String purpose,
                              String approvalParticulars, LocalDate tourStartDate, LocalDate tourEndDate,
                              BigDecimal advanceReceived, String claimRemarks) {
        this(priorApprovalReference, priorApprovalDate, purpose, approvalParticulars, tourStartDate, tourEndDate,
                advanceReceived, claimRemarks, null);
    }
}
