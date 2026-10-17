package in.gov.jci.hrms.dto;

import jakarta.validation.constraints.NotNull;

public record EmployeeAparRequest(
        @NotNull Long aparCycleId,
        @NotNull Long employeeId,
        @NotNull Long reportingOfficerId,
        @NotNull Long reviewingOfficerId,
        @NotNull Long acceptingAuthorityId,
        /**
         * Optional, free text: the initiation UI's summary of which of reportingOfficer/
         * reviewingOfficer/acceptingAuthority above were accepted as suggested (from the post
         * hierarchy / PostAuthorityResolver) vs explicitly chosen/overridden by HR, e.g.
         * "reportingOfficer: suggested; reviewingOfficer: suggested; acceptingAuthority: HR override
         * (suggested EMP-123, chose EMP-456)". Never affects the frozen officer columns themselves -
         * recorded only in the audit trail (EmployeeApar.authorityDerivationNote), so an override is
         * never silent. Absent/blank is treated as "not recorded" - initiate() still succeeds.
         */
        String derivationNote
) {
}
