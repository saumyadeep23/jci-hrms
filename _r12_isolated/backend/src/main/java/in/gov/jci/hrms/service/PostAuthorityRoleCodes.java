package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PostAuthorityType;

import java.util.Map;
import java.util.Optional;

/**
 * Maps the functional-role-code strings historically used for MD/HoD/RM authority routing
 * (leave sanction rules, late-condonation batches, functional-role assignments) onto the five
 * canonical POST-08 authority types, so an existing call site can detect "this role code names
 * one of the five POST-08 types" and switch to {@link PostAuthorityResolver} - while every OTHER
 * role code (CVO, GM_OPERATIONS_MARKETING, LIAISON_OFFICER, ...) keeps using
 * whatever Functional Role / LeaveAuthorityPostAssignment mechanism it already used, unchanged.
 *
 * <p>Note MANAGING_DIRECTOR (the pre-existing role code for the top of the organisation) maps to
 * PostAuthorityType.HEAD_OF_ORGANISATION - the two names refer to the same authority, coined at
 * different times by different subsystems.
 */
public final class PostAuthorityRoleCodes {

    private PostAuthorityRoleCodes() {
    }

    private static final Map<String, PostAuthorityType> BY_ROLE_CODE = Map.of(
            "MANAGING_DIRECTOR", PostAuthorityType.HEAD_OF_ORGANISATION,
            "HOD", PostAuthorityType.HOD,
            "DIRECTOR", PostAuthorityType.DIRECTOR,
            // DIRECTOR_FINANCE is a leave-policy role code (LeaveSanctionRule.sanctionFunctionalRole)
            // kept for backward compatibility with existing rules; it names the same POST-08 DIRECTOR
            // authority type as plain DIRECTOR - department-scoped, resolved via approved Director
            // configuration + effective post incumbency, never via a DIRECTOR_FINANCE Functional Role
            // assignment (there is no such role-holder check anywhere in this bridge).
            "DIRECTOR_FINANCE", PostAuthorityType.DIRECTOR,
            "REGIONAL_MANAGER", PostAuthorityType.REGIONAL_MANAGER,
            "DPC_MANAGER", PostAuthorityType.DPC_MANAGER
    );

    public static Optional<PostAuthorityType> forRoleCode(String roleCode) {
        return Optional.ofNullable(BY_ROLE_CODE.get(roleCode));
    }
}
