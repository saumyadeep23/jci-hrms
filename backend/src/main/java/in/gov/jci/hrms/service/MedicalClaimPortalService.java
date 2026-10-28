package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.MedicalClaimDraftRequest;
import in.gov.jci.hrms.dto.MedicalClaimResponse;
import in.gov.jci.hrms.dto.MedicalClaimTreatmentEpisodeRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.MedicalClaim;
import in.gov.jci.hrms.entity.ReimbursementClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.MedicalClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Year;
import java.time.Instant;
import java.util.List;

/**
 * MED-2: fixes the ownership-scoping defect {@code MedicalClaimController}'s own Javadoc
 * describes (create/getById/list had no check that the claim belonged to the caller) by giving
 * the employee portal its own, SELF-scope-gated ({@code MEDICAL_CLAIM_SUBMIT}) surface, resolved
 * by {@code employeeCode} from the URL path the same way {@code TravelClaimDocumentService} does.
 * This service only creates the claim shell and resolves ownership; itemized bill lines are
 * MED-3's job (the pre-existing, disabled {@code MedicalClaimService} is left untouched).
 */
@Service
@Transactional(readOnly = true)
public class MedicalClaimPortalService {

    private final MedicalClaimRepository claimRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeDependentRepository dependentRepository;
    private final MedicalDraftDeletionService draftDeletionService;

    public MedicalClaimPortalService(MedicalClaimRepository claimRepository, EmployeeRepository employeeRepository,
                                      EmployeeDependentRepository dependentRepository, MedicalDraftDeletionService draftDeletionService) {
        this.claimRepository = claimRepository;
        this.employeeRepository = employeeRepository;
        this.dependentRepository = dependentRepository;
        this.draftDeletionService = draftDeletionService;
    }

    @Transactional
    public MedicalClaimResponse createDraft(String employeeCode, MedicalClaimDraftRequest request) {
        Employee employee = requireEmployee(employeeCode);
        EmployeeDependent dependent = null;
        if (request != null && request.dependentId() != null) {
            dependent = dependentRepository.findById(request.dependentId())
                    .orElseThrow(() -> new MasterDataNotFoundException("Employee Dependent", request.dependentId()));
            if (!dependent.getEmployee().getId().equals(employee.getId())) {
                throw new BusinessRuleViolationException(
                        "Dependent " + request.dependentId() + " does not belong to employee " + employeeCode);
            }
        }

        long seq = claimRepository.nextClaimRefSeq();
        String claimNumber = "MED-" + Year.now() + "-" + String.format("%04d", seq);
        MedicalClaim claim = new MedicalClaim(claimNumber, employee, dependent);
        return MedicalClaimResponse.from(claimRepository.saveAndFlush(claim), List.of());
    }

    public List<MedicalClaimResponse> listOwn(String employeeCode) {
        requireEmployee(employeeCode);
        return claimRepository.findByEmployee_EmployeeCodeOrderByCreatedAtDesc(employeeCode).stream()
                .map(claim -> MedicalClaimResponse.from(claim, List.of()))
                .toList();
    }

    public MedicalClaimResponse getOwn(Long claimId, String employeeCode) {
        return MedicalClaimResponse.from(requireOwnedClaim(claimId, employeeCode), List.of());
    }

    /** MED-3: treatment-episode fields (description/illness location/dates/continuing indicator) - DRAFT-only. */
    @Transactional
    public MedicalClaimResponse updateTreatmentEpisode(Long claimId, String employeeCode, MedicalClaimTreatmentEpisodeRequest request) {
        MedicalClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        if (request.treatmentStartDate() != null && request.treatmentCompletionDate() != null
                && request.treatmentCompletionDate().isBefore(request.treatmentStartDate())) {
            throw new BusinessRuleViolationException("treatmentCompletionDate cannot be before treatmentStartDate");
        }
        claim.setTreatmentDescription(request.treatmentDescription());
        claim.setIllnessLocation(request.illnessLocation());
        claim.setTreatmentStartDate(request.treatmentStartDate());
        claim.setTreatmentCompletionDate(request.treatmentCompletionDate());
        claim.setContinuingTreatment(request.continuingTreatment());
        return MedicalClaimResponse.from(claim, List.of());
    }

    /** Delete an own never-submitted draft and its attachments, retaining the claim's deletion audit. */
    @Transactional
    public void deleteDraft(Long claimId, String employeeCode) {
        MedicalClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        if (claim.isPickedUpForPayment()) {
            throw new BusinessRuleViolationException("A claim reserved for payment cannot be deleted");
        }
        if (claim.getCurrentVersion() > 0) {
            throw new BusinessRuleViolationException("Previously submitted claims cannot be deleted; their evidence must be retained");
        }
        draftDeletionService.removeAttachments(claim);
        claim.setDeletedAt(Instant.now());
        claimRepository.saveAndFlush(claim);
    }

    MedicalClaim requireOwnedClaim(Long claimId, String employeeCode) {
        return claimRepository.findByIdAndEmployee_EmployeeCode(claimId, employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Medical claim " + claimId + " not found for employee " + employeeCode));
    }

    MedicalClaim requireOwnedEditableClaim(Long claimId, String employeeCode) {
        // Serialize draft edits/deletion with submission's existing claim-row lock.
        MedicalClaim claim = claimRepository.findByIdForUpdate(claimId)
                .filter(c -> c.getEmployee().getEmployeeCode().equals(employeeCode))
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Medical claim " + claimId + " not found for employee " + employeeCode));
        if (claim.getStatus() != ReimbursementClaimStatus.DRAFT) {
            throw new BusinessRuleViolationException(
                    "Medical claim " + claimId + " cannot be edited while it is " + claim.getStatus());
        }
        return claim;
    }

    private Employee requireEmployee(String employeeCode) {
        return employeeRepository.findByEmployeeCode(employeeCode)
                .orElseThrow(() -> new BusinessRuleViolationException("Employee not found: employee code " + employeeCode));
    }
}
