package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeSocialProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single, server-side source of truth for Double Transport Allowance eligibility - the eligibility flag and the validation guard
 * ONLY. There is no Double TA payroll calculation in this system today and none is added here; whichever future code processes a
 * Double TA (claim, payroll component, adjustment) must call {@link #assertEligible(Long)} first and must never accept an
 * eligibility value from a client.
 *
 * <pre>
 *   disability not declared        -> not eligible
 *   BELOW_40                       -> not eligible
 *   AT_LEAST_40                    -> eligible
 *   declared but no band/percentage on record -> not eligible (fail closed; flagged for HR to complete)
 * </pre>
 * The band comes from the stored two-value band, else is derived from a historical certified percentage (see
 * {@link EmployeeSocialProfile#effectiveDisabilityBand()}). Historical salary/payroll transactions are never touched by this.
 */
@Service
@Transactional(readOnly = true)
public class DoubleTaEligibilityService {

    private final EmployeeSocialProfileRepository socialProfileRepository;

    public DoubleTaEligibilityService(EmployeeSocialProfileRepository socialProfileRepository) {
        this.socialProfileRepository = socialProfileRepository;
    }

    public boolean isEligible(Long employeeId) {
        return socialProfileRepository.findByEmployeeId(employeeId)
                .map(EmployeeSocialProfile::isDoubleTaEligible)
                .orElse(false);
    }

    /** Validation guard for any future Double TA processing: rejects the attempt unless the employee's server-derived band is AT_LEAST_40. */
    public void assertEligible(Long employeeId) {
        EmployeeSocialProfile profile = socialProfileRepository.findByEmployeeId(employeeId).orElse(null);
        if (profile != null && profile.isDoubleTaEligible()) {
            return;
        }
        DisabilityBand band = profile == null ? null : profile.effectiveDisabilityBand();
        String reason = band == DisabilityBand.BELOW_40
                ? "the recorded disability percentage band is below 40%"
                : profile == null || !profile.isPwbd()
                        ? "no disability is declared for this employee"
                        : "no disability percentage band is recorded for this employee";
        throw new BusinessRuleViolationException("Double TA is not permitted: " + reason + ".");
    }
}
