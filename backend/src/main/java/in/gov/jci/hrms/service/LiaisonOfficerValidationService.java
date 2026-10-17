package in.gov.jci.hrms.service;

import in.gov.jci.hrms.exception.MasterDataValidationException;
import in.gov.jci.hrms.repository.EmployeeFunctionalRoleAssignmentRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * Validates that a named Liaison Officer holds an active {@code LIAISON_OFFICER}
 * Functional Role assignment as of a given verification date.
 *
 * <p>The LIAISON_OFFICER role code is resolved from the Functional Role catalogue seeded
 * in V144; it is never an RBAC role. If the employee's assignment is inactive, expired,
 * or absent, the validation throws {@link MasterDataValidationException}.
 *
 * <p>Roster point / category auto-assignment is explicitly out of scope; this service
 * only performs identity-and-date validation. The actual roster values in the request
 * are provided by the maker and externally verified.
 */
@Service
public class LiaisonOfficerValidationService {

    static final String LIAISON_OFFICER_ROLE_CODE = "LIAISON_OFFICER";

    private final EmployeeFunctionalRoleAssignmentRepository assignmentRepository;

    public LiaisonOfficerValidationService(EmployeeFunctionalRoleAssignmentRepository assignmentRepository) {
        this.assignmentRepository = assignmentRepository;
    }

    /**
     * Asserts that {@code employeeId} holds an active LIAISON_OFFICER Functional Role
     * assignment as of {@code verifiedOn}. Throws {@link MasterDataValidationException}
     * with an audit-friendly message if the assertion fails.
     *
     * @param employeeId the employee claimed to be the Liaison Officer
     * @param verifiedOn the date of verification stated in the roster mapping request
     */
    public void assertActiveLiaisonOfficer(Long employeeId, LocalDate verifiedOn) {
        if (employeeId == null) {
            throw new MasterDataValidationException(
                    "liaisonOfficerEmployeeId is required when submitting a roster mapping request.");
        }
        if (verifiedOn == null) {
            throw new MasterDataValidationException(
                    "verifiedOn is required to check Liaison Officer assignment.");
        }

        boolean isLo = assignmentRepository.existsActiveByRoleCodeAndEmployeeId(
                LIAISON_OFFICER_ROLE_CODE, employeeId, verifiedOn);

        if (!isLo) {
            throw new MasterDataValidationException(
                    "The selected employee does not hold an active LIAISON_OFFICER "
                            + "Functional Role assignment as of " + verifiedOn
                            + ". Only an active holder of the LIAISON_OFFICER Functional Role "
                            + "may be cited as verification source. No roster point allocation "
                            + "is performed by this system.");
        }
    }
}
