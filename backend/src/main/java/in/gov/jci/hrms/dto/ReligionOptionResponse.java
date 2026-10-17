package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.MinorityClassification;
import in.gov.jci.hrms.entity.ReligionMaster;

/**
 * Read-only, any-authenticated-user projection of ReligionMaster for
 * dropdown population - mirrors StateOptionResponse. minorityClassification
 * is included purely for display (e.g. a "this selection is a notified
 * national minority" hint next to the dropdown); it is never accepted back
 * from the client - see EmployeeRequest, which only ever carries religionId.
 */
public record ReligionOptionResponse(
        Long id,
        String code,
        String label,
        MinorityClassification minorityClassification
) {
    public static ReligionOptionResponse from(ReligionMaster religion) {
        return new ReligionOptionResponse(religion.getId(), religion.getCode(), religion.getLabel(), religion.getMinorityClassification());
    }
}
