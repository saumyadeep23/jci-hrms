package in.gov.jci.hrms.dto;

import java.time.Instant;
import java.time.LocalDate;

/**
 * LTC application state snapshot returned by all portal and workbench endpoints.
 */
public record LtcApplicationResponse(
        Long id,
        String applicationRef,

        // Employee
        Long employeeInternalId,
        String employeeCode,

        // Entitlement
        Long entitlementId,
        String ltcType,
        String entitlementRegime,
        Integer blockStartYear,
        Integer blockEndYear,
        Integer subBlockStartYear,
        Integer subBlockEndYear,
        LocalDate entitlementValidityStart,
        LocalDate entitlementValidityEnd,

        // Workflow
        String status,
        String scrutinyRoute,
        boolean advance,

        // Journey
        String journeyFrom,
        String journeyTo,
        LocalDate journeyStartDate,
        LocalDate journeyEndDate,
        String journeyMode,
        String travelCategory,
        LocalDate journeyBusinessDate,
        Boolean advanceRequested,
        String placeToBeVisited,

        // ALMS
        Long almsLeaveApplicationId,

        // Travellers (JSON snapshot)
        String travellersSnapshot,

        String applicationRemarks,

        // Authority
        String scrutinyOfficerCode,

        // Sanction
        Long sanctionId,

        // Timestamps
        Instant createdAt,
        Instant submittedAt,

        Long version
) {}
