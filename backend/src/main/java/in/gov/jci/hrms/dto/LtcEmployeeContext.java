package in.gov.jci.hrms.dto;

import java.time.LocalDate;

/**
 * PIMS Core employee service facts consumed by LTC integration.
 * Read-only projection — LTC must not create or modify employee data.
 */
public record LtcEmployeeContext(
        Long employeeId,
        String employeeCode,
        String fullName,
        LocalDate dateOfJoining,
        String departmentCode,
        String departmentName,
        String designationTitle,
        String gradeScaleCode,   // null when no grade scale is assigned
        String cadre,            // BOARD / EXECUTIVE / STAFF, or null
        boolean boardLevel,
        Integer hierarchyLevel,  // null when no grade scale is assigned
        String employeeStatus,   // ACTIVE / INACTIVE / TERMINATED …
        String mobile            // officialMobile if set, else phone
) {}
