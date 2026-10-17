package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SocialProfileRequest;
import in.gov.jci.hrms.dto.SocialProfileResponse;
import in.gov.jci.hrms.entity.DisabilityBand;
import in.gov.jci.hrms.entity.DisabilityTypeMaster;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeSocialProfile;
import in.gov.jci.hrms.entity.SocialCategory;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DisabilityTypeMasterRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSocialProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * One row per employee (employee_social_profiles, V31/V32) - optional, feeds
 * vw_jci_employee_master_360 and the Reservation Roster report. Onboarding
 * only creates a row if Step 1/7's fields were filled in; this service backs
 * Edit Employee's Personal Details tab for an already-onboarded
 * employee - get() returns null (not 404) when no row exists yet.
 *
 * <h2>Disability coherence (PIMS Personal Particulars Phase 2, V127, DIS23/24)</h2>
 * Every write path that touches isPwbd funnels through {@link #applyDisabilityState}
 * - whenever isPwbd is set false, disabilityTypeMaster/disabilityPercentage
 * (and the legacy free-text disabilityType) are forced null in the same
 * call, so an employee can never end up with Disability=NO while a type or
 * percentage is still active. This only governs NEW writes; a legacy row
 * already in that state from before this rule existed is left as-is (no
 * silent data loss on an unrelated read).
 *
 * <h2>Change-request approval (PersonalParticularsChangeRequestService)</h2>
 * applyEws/applyExServiceman/applyDisabilityParticulars are the ONLY
 * methods that mutate this table on behalf of an approved
 * PersonalParticularsChangeRequest - approving a request never bypasses this
 * service's own coherence rules.
 */
@Service
@Transactional(readOnly = true)
public class EmployeeSocialProfileService {

    private final EmployeeSocialProfileRepository socialProfileRepository;
    private final EmployeeRepository employeeRepository;
    private final DisabilityTypeMasterRepository disabilityTypeMasterRepository;

    public EmployeeSocialProfileService(EmployeeSocialProfileRepository socialProfileRepository, EmployeeRepository employeeRepository,
                                         DisabilityTypeMasterRepository disabilityTypeMasterRepository) {
        this.socialProfileRepository = socialProfileRepository;
        this.employeeRepository = employeeRepository;
        this.disabilityTypeMasterRepository = disabilityTypeMasterRepository;
    }

    public SocialProfileResponse getByEmployee(Long employeeId) {
        resolveEmployee(employeeId);
        return socialProfileRepository.findByEmployeeId(employeeId)
                .map(SocialProfileResponse::from)
                .orElse(null);
    }

    /**
     * Same as getByEmployee, but never returns null - a zero-value
     * (GEN/false/false/no disability) response stands in for "no row yet",
     * without persisting one. Used by PersonalParticularsChangeRequestService
     * to build a request's currentSnapshot even for an employee who has
     * never filled in this optional group - raising a request must not
     * itself create/mutate a profile row (DIS26).
     */
    public SocialProfileResponse getByEmployeeOrDefault(Long employeeId) {
        Employee employee = resolveEmployee(employeeId);
        return socialProfileRepository.findByEmployeeId(employeeId)
                .map(SocialProfileResponse::from)
                .orElseGet(() -> SocialProfileResponse.from(new EmployeeSocialProfile(employee, SocialCategory.GEN)));
    }

    @Transactional
    public SocialProfileResponse upsert(Long employeeId, SocialProfileRequest request) {
        EmployeeSocialProfile profile = socialProfileRepository.findByEmployeeId(employeeId)
                .orElseGet(() -> new EmployeeSocialProfile(resolveEmployee(employeeId), request.socialCategory()));
        profile.setSocialCategory(request.socialCategory());
        profile.setSubCasteCommunity(request.subCasteCommunity());
        profile.setExServiceman(request.isExServiceman());
        profile.setEws(request.isEws());
        // Same Disability rules as Onboarding (DisabilityProfileRules): type + band + UDID when declared, the certified percentage preserved.
        DisabilityProfileRules.applyFromForm(profile, request.isPwbd(), request.disabilityType(), request.disabilityTypeId(),
                request.disabilityBand(), request.udid(), this::resolveDisabilityType,
                udid -> socialProfileRepository.existsByUdidAndEmployeeIdNot(udid, employeeId));
        return SocialProfileResponse.from(socialProfileRepository.saveAndFlush(profile));
    }

    // ---------------------------------------------------------------------------------------------- Change-request approval (single-field group per call - Spec Section 92)

    @Transactional
    public SocialProfileResponse applyEws(Long employeeId, boolean ews) {
        EmployeeSocialProfile profile = resolveOrCreateProfile(employeeId);
        profile.setEws(ews);
        return SocialProfileResponse.from(socialProfileRepository.saveAndFlush(profile));
    }

    @Transactional
    public SocialProfileResponse applyExServiceman(Long employeeId, boolean exServiceman) {
        EmployeeSocialProfile profile = resolveOrCreateProfile(employeeId);
        profile.setExServiceman(exServiceman);
        return SocialProfileResponse.from(socialProfileRepository.saveAndFlush(profile));
    }

    @Transactional
    public SocialProfileResponse applyDisabilityParticulars(Long employeeId, boolean isPwbd, Long disabilityTypeId, BigDecimal disabilityPercentage) {
        EmployeeSocialProfile profile = resolveOrCreateProfile(employeeId);
        applyDisabilityState(profile, isPwbd, null, disabilityTypeId, disabilityPercentage);
        return SocialProfileResponse.from(socialProfileRepository.saveAndFlush(profile));
    }

    // ---------------------------------------------------------------------------------------------- Internals

    /**
     * Self-service change-request approval path (process unchanged): DIS23/24 - isPwbd=false always forces type/percentage/band/UDID
     * to null in the same write; otherwise the requested type and certified percentage are applied and the two-value band is DERIVED
     * from that percentage server-side (0/1/39 -> BELOW_40; 40/100 -> AT_LEAST_40). The UDID is not part of a change request, so a
     * stored one is left untouched.
     */
    private void applyDisabilityState(EmployeeSocialProfile profile, boolean isPwbd, String legacyDisabilityTypeText, Long disabilityTypeId, BigDecimal disabilityPercentage) {
        profile.setPwbd(isPwbd);
        if (!isPwbd) {
            profile.setDisabilityType(null);
            profile.setDisabilityTypeMaster(null);
            profile.setDisabilityPercentage(null);
            profile.setDisabilityBand(null);
            profile.setUdid(null);
            return;
        }
        if (disabilityTypeId != null) {
            profile.setDisabilityTypeMaster(resolveDisabilityType(disabilityTypeId));
        }
        if (legacyDisabilityTypeText != null) {
            profile.setDisabilityType(legacyDisabilityTypeText);
        }
        profile.setDisabilityPercentage(disabilityPercentage);
        DisabilityBand derived = DisabilityBand.fromPercentage(disabilityPercentage);
        if (derived != null) {
            profile.setDisabilityBand(derived);
        }
    }

    private EmployeeSocialProfile resolveOrCreateProfile(Long employeeId) {
        return socialProfileRepository.findByEmployeeId(employeeId)
                .orElseGet(() -> new EmployeeSocialProfile(resolveEmployee(employeeId), SocialCategory.GEN));
    }

    private DisabilityTypeMaster resolveDisabilityType(Long disabilityTypeId) {
        return disabilityTypeMasterRepository.findById(disabilityTypeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Disability Type", disabilityTypeId));
    }

    private Employee resolveEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }
}
