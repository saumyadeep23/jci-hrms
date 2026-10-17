package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * An approved PIMS Core dependent eligible for inclusion as an LTC traveller.
 * Only dependants with is_dependent=true are returned as candidates.
 * LTC must not create or modify dependent records.
 */
public record LtcTravellerCandidate(
        Long dependentId,
        String name,
        String relationship,   // FamilyRelationshipType name
        LocalDate dateOfBirth, // may be null if not recorded
        String gender,         // may be null
        boolean divyang
) {}
