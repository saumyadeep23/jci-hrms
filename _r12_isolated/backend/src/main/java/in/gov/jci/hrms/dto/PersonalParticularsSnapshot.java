package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.DisabilityPercentageBand;
import in.gov.jci.hrms.entity.MinorityClassification;

import java.math.BigDecimal;

/**
 * The full related-field group a {@code PersonalParticularsChangeRequest}
 * carries for one {@code particularType} (Spec Section 92 - a request is
 * always atomic/composite, never a single bare field, even when only one
 * field of the group is actually meaningful for a single-field type like
 * EWS/EX_SERVICEMEN/RELIGION/MOTHER_LANGUAGE). Serialized as JSON
 * into current_snapshot/requested_values (see
 * PersonalParticularsChangeRequestService) - a plain record so structural
 * {@code equals()} can be used directly for the DIS29 staleness comparison
 * between a request's stored currentSnapshot and the employee's actual live
 * state at approval time.
 *
 * <p>disabilityTypeCode/Label/disabilityPercentageBand/religionCode/Label/
 * nationalMinorityClassification/motherLanguageLabel are always DERIVED
 * (never independently supplied by a client) - see
 * PersonalParticularsChangeRequestService.currentSnapshotFor/requestedSnapshotFrom.
 * nationalMinorityClassification is carried here purely for display (V128) -
 * it is never itself applied on approval; only religionId ever gets written
 * to Employee.religion, and the classification is recomputed fresh from that
 * on every subsequent read (Employee.deriveNationalMinorityClassification()).
 */
public record PersonalParticularsSnapshot(
        Boolean ews,
        Boolean exServiceman,
        Boolean isPwbd,
        Long disabilityTypeId,
        String disabilityTypeCode,
        String disabilityTypeLabel,
        BigDecimal disabilityPercentage,
        DisabilityPercentageBand disabilityPercentageBand,
        Long religionId,
        String religionCode,
        String religionLabel,
        MinorityClassification nationalMinorityClassification,
        Long motherLanguageId,
        String motherLanguageLabel
) {
}
