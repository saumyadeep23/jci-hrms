package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.CeaClaimActionResponse;
import in.gov.jci.hrms.dto.CeaClaimBillPassRequest;
import in.gov.jci.hrms.dto.CeaClaimDashboardResponse;
import in.gov.jci.hrms.dto.CeaClaimDocumentResponse;
import in.gov.jci.hrms.dto.CeaClaimRegisterResponse;
import in.gov.jci.hrms.dto.CeaClaimResponse;
import in.gov.jci.hrms.dto.CeaClaimSubmitRequest;
import in.gov.jci.hrms.dto.CeaClaimVerifyRequest;
import in.gov.jci.hrms.dto.CeaEligibilityItemResponse;
import in.gov.jci.hrms.dto.CeaProvisionalAdmissibilityResponse;
import in.gov.jci.hrms.dto.DependentResponse;
import in.gov.jci.hrms.entity.CeaClaimActionType;
import in.gov.jci.hrms.entity.CeaClaimStatus;
import in.gov.jci.hrms.entity.CeaClaimType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeCeaClaim;
import in.gov.jci.hrms.entity.EmployeeCeaClaimAction;
import in.gov.jci.hrms.entity.EmployeeDependent;
import in.gov.jci.hrms.entity.FamilyRelationshipType;
import in.gov.jci.hrms.entity.PayrollStatutoryParameter;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeCeaClaimActionRepository;
import in.gov.jci.hrms.repository.EmployeeCeaClaimRepository;
import in.gov.jci.hrms.repository.EmployeeDependentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollStatutoryParameterRepository;
import org.springframework.stereotype.Service;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Children Education Allowance / Hostel Subsidy claim lifecycle: SUBMITTED -&gt; VERIFIED ->
 * BILL_PASSED, at which point PayrollBatchComputationService.processBatch() picks it up on its next
 * run and moves it to DISBURSED (see EmployeeCeaClaimRepository.findPendingPayrollDisbursement()).
 * Rates are sourced from payroll_statutory_parameters (CEA_STANDARD_RATE/CEA_DIVYANG_RATE/
 * CEA_HOSTEL_SUBSIDY_RATE, seeded in V72), falling back to the same hardcoded values if a row is ever
 * removed - same pattern as PayrollBatchComputationService's own GIS/LWF/EPS rates.
 *
 * <p>V263/V264: claims now require at least one uploaded supporting document (attached atomically
 * with submission via {@link CeaClaimDocumentService}) and every lifecycle step is recorded into
 * {@code employee_cea_claim_actions} - the Claim Log &amp; Trail / Claim Register tabs' audit source.
 */
@Service
@Transactional(readOnly = true)
public class CeaClaimService {

    private static final String ENTITY_NAME = "CEA Claim";
    private static final int MAX_CHILDREN_PER_ACADEMIC_YEAR = 2;
    private static final int STANDARD_MAX_AGE = 20;
    private static final int DIVYANG_MAX_AGE = 22;
    private static final BigDecimal DEFAULT_CEA_STANDARD_RATE = new BigDecimal("2812.50");
    private static final BigDecimal DEFAULT_CEA_DIVYANG_RATE = new BigDecimal("5625.00");
    private static final BigDecimal DEFAULT_CEA_HOSTEL_SUBSIDY_RATE = new BigDecimal("8437.50");

    private final EmployeeCeaClaimRepository claimRepository;
    private final EmployeeRepository employeeRepository;
    private final EmployeeDependentRepository dependentRepository;
    private final PayrollStatutoryParameterRepository payrollStatutoryParameterRepository;
    private final CeaClaimDocumentService documentService;
    private final EmployeeCeaClaimActionRepository actionRepository;

    public CeaClaimService(EmployeeCeaClaimRepository claimRepository, EmployeeRepository employeeRepository,
                            EmployeeDependentRepository dependentRepository,
                            PayrollStatutoryParameterRepository payrollStatutoryParameterRepository,
                            CeaClaimDocumentService documentService,
                            EmployeeCeaClaimActionRepository actionRepository) {
        this.claimRepository = claimRepository;
        this.employeeRepository = employeeRepository;
        this.dependentRepository = dependentRepository;
        this.payrollStatutoryParameterRepository = payrollStatutoryParameterRepository;
        this.documentService = documentService;
        this.actionRepository = actionRepository;
    }

    @Transactional
    public CeaClaimResponse submitClaim(Long employeeId, CeaClaimSubmitRequest request,
                                         List<MultipartFile> files, List<String> documentTypes) {
        Employee employee = resolveEmployee(employeeId);
        EmployeeDependent dependent = resolveDependent(employeeId, request.dependentId());

        if (claimRepository.existsByClaimNo(request.claimNo())) {
            throw new MasterDataConflictException("A CEA claim with claim number " + request.claimNo() + " already exists.");
        }
        if (dependent.getRelationship() != FamilyRelationshipType.SON && dependent.getRelationship() != FamilyRelationshipType.DAUGHTER) {
            throw new BusinessRuleViolationException("CEA/Hostel Subsidy claims may only be submitted for a SON or DAUGHTER dependent");
        }
        if (!dependent.isDependent()) {
            throw new BusinessRuleViolationException("Dependent " + dependent.getId() + " is not currently marked as a dependent");
        }
        if (dependent.getDateOfBirth() == null) {
            throw new BusinessRuleViolationException("The dependent's date of birth is required to determine CEA age eligibility");
        }
        if (request.periodTo().isBefore(request.periodFrom())) {
            throw new BusinessRuleViolationException("periodTo must not be before periodFrom");
        }
        if (files == null || files.isEmpty()) {
            throw new BusinessRuleViolationException("At least one supporting document (school certificate, fee receipt, etc.) is required");
        }
        if (documentTypes == null || documentTypes.size() != files.size()) {
            throw new BusinessRuleViolationException("Each uploaded file must have a matching document type");
        }

        int age = Period.between(dependent.getDateOfBirth(), request.periodTo()).getYears();
        int maxAge = dependent.isDivyang() ? DIVYANG_MAX_AGE : STANDARD_MAX_AGE;
        if (age > maxAge) {
            throw new BusinessRuleViolationException("Dependent's age (" + age + ") as of " + request.periodTo()
                    + " exceeds the CEA eligibility limit of " + maxAge + " years" + (dependent.isDivyang() ? " (Divyang)" : ""));
        }

        enforceTwoChildRule(employeeId, dependent, request.academicYear());
        enforceNoOverlap(dependent.getId(), request.claimType(), request.academicYear(), request.periodFrom(), request.periodTo());

        AdmissibilityCalculation calculation = calculateAdmissibility(
                request.claimType(), dependent.isDivyang(), request.periodFrom(), request.periodTo(), request.claimedAmount());

        EmployeeCeaClaim claim = new EmployeeCeaClaim(request.claimNo(), employee, dependent, request.academicYear(),
                request.claimType(), request.schoolName(), request.standardClass(), request.periodFrom(), request.periodTo(),
                request.claimedAmount(), calculation.admissibleAmount());
        claim.setSchoolRegNo(request.schoolRegNo());
        claim.setSupportingDocRef(request.supportingDocRef());
        claim.setSpousalDeclarationAccepted(request.spousalDeclarationAccepted());
        claim = claimRepository.saveAndFlush(claim);

        for (int i = 0; i < files.size(); i++) {
            documentService.attach(claim, employee, documentTypes.get(i), files.get(i));
        }

        recordAction(claim, CeaClaimActionType.SUBMIT, employee, null, CeaClaimStatus.SUBMITTED,
                claim.getClaimedAmount(), claim.getAdmissibleAmount(), null,
                "Claim submitted with " + files.size() + " supporting document(s)");

        return CeaClaimResponse.from(claim, documentService.list(claim.getId()));
    }

    /**
     * At most 2 distinct children per academic year, regardless of how many separate claims each
     * files - a second claim (e.g. CEA and HOSTEL_SUBSIDY, or a resubmission) for a child already
     * counted this year never consumes another slot. A 3rd+ distinct child is only allowed when THAT
     * child's own isMultipleBirthSecondDelivery flag is set - deliberately relying solely on that
     * explicit flag (added for exactly this purpose) rather than also heuristically matching DOBs
     * across dependents, which risks both false positives (unrelated children who happen to share a
     * recorded DOB) and false negatives (genuine multiples whose DOB was entered a day apart).
     */
    private void enforceTwoChildRule(Long employeeId, EmployeeDependent dependent, String academicYear) {
        List<EmployeeCeaClaim> existing = claimRepository.findByEmployeeIdAndAcademicYearAndClaimStatusNot(
                employeeId, academicYear, CeaClaimStatus.REJECTED);
        Set<Long> distinctChildren = existing.stream()
                .map(c -> c.getDependent().getId())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        if (distinctChildren.contains(dependent.getId())) {
            return;
        }
        if (distinctChildren.size() >= MAX_CHILDREN_PER_ACADEMIC_YEAR && !dependent.isMultipleBirthSecondDelivery()) {
            throw new BusinessRuleViolationException("CEA/Hostel Subsidy is admissible for at most " + MAX_CHILDREN_PER_ACADEMIC_YEAR
                    + " children per academic year (" + academicYear + ") - mark the dependent as a multiple-birth delivery to claim beyond the limit");
        }
    }

    /**
     * Prevents double-billing the same months under the same benefit: a new claim's period may not
     * overlap any existing non-REJECTED claim of the SAME claimType for the SAME dependent in the
     * SAME academic year. A CEA claim and a Hostel Subsidy claim for the same child/period are
     * different benefits and are both still allowed; non-overlapping terms within one academic year
     * (e.g. two separate periods) are also allowed.
     */
    private void enforceNoOverlap(Long dependentId, CeaClaimType claimType, String academicYear,
                                   LocalDate periodFrom, LocalDate periodTo) {
        List<EmployeeCeaClaim> existing = claimRepository.findByDependentIdAndClaimTypeAndAcademicYearAndClaimStatusNot(
                dependentId, claimType, academicYear, CeaClaimStatus.REJECTED);
        for (EmployeeCeaClaim other : existing) {
            boolean overlaps = !periodTo.isBefore(other.getPeriodFrom()) && !periodFrom.isAfter(other.getPeriodTo());
            if (overlaps) {
                throw new BusinessRuleViolationException("A " + claimType + " claim (" + other.getClaimNo() + ") already covers an "
                        + "overlapping period (" + other.getPeriodFrom() + " to " + other.getPeriodTo() + ") for this dependent in " + academicYear);
            }
        }
    }

    /** Employee Claim Form's live preview - same calculation and statutory rates as the real submission. */
    public CeaProvisionalAdmissibilityResponse provisionalAdmissibility(Long employeeId, Long dependentId, CeaClaimType claimType,
                                                                          LocalDate periodFrom, LocalDate periodTo, BigDecimal claimedAmount) {
        EmployeeDependent dependent = resolveDependent(employeeId, dependentId);
        AdmissibilityCalculation calculation = calculateAdmissibility(claimType, dependent.isDivyang(), periodFrom, periodTo, claimedAmount);
        String basis = "%s monthly rate x %d month(s), capped at the claimed amount".formatted(
                claimType == CeaClaimType.HOSTEL_SUBSIDY ? "Hostel Subsidy" : dependent.isDivyang() ? "Divyang CEA" : "Standard CEA",
                calculation.totalMonths());
        return new CeaProvisionalAdmissibilityResponse(calculation.admissibleAmount(), calculation.monthlyRate(), calculation.totalMonths(), basis);
    }

    private record AdmissibilityCalculation(BigDecimal admissibleAmount, BigDecimal monthlyRate, long totalMonths) {
    }

    private AdmissibilityCalculation calculateAdmissibility(CeaClaimType claimType, boolean divyang, LocalDate periodFrom, LocalDate periodTo,
                                                              BigDecimal claimedAmount) {
        BigDecimal monthlyRate = resolveMonthlyRate(claimType, divyang);
        long totalMonths = ChronoUnit.MONTHS.between(YearMonth.from(periodFrom), YearMonth.from(periodTo)) + 1;
        BigDecimal cap = monthlyRate.multiply(BigDecimal.valueOf(totalMonths));
        return new AdmissibilityCalculation(claimedAmount.min(cap), monthlyRate, totalMonths);
    }

    private BigDecimal resolveMonthlyRate(CeaClaimType claimType, boolean divyang) {
        if (claimType == CeaClaimType.HOSTEL_SUBSIDY) {
            return statutoryRate("CEA_HOSTEL_SUBSIDY_RATE", DEFAULT_CEA_HOSTEL_SUBSIDY_RATE);
        }
        return divyang ? statutoryRate("CEA_DIVYANG_RATE", DEFAULT_CEA_DIVYANG_RATE) : statutoryRate("CEA_STANDARD_RATE", DEFAULT_CEA_STANDARD_RATE);
    }

    private BigDecimal statutoryRate(String paramKey, BigDecimal fallback) {
        return payrollStatutoryParameterRepository.findByParamKeyAndEffectiveToIsNull(paramKey)
                .map(PayrollStatutoryParameter::getParamValue)
                .orElse(fallback);
    }

    @Transactional
    public CeaClaimResponse verifyClaim(Long claimId, Long verifierId, CeaClaimVerifyRequest request) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        if (claim.getClaimStatus() != CeaClaimStatus.SUBMITTED) {
            throw new BusinessRuleViolationException("CEA claim " + claimId + " must be SUBMITTED to verify but is " + claim.getClaimStatus());
        }
        Employee verifier = resolveEmployee(verifierId);
        if (request.adjustedAdmissibleAmount() != null) {
            claim.setAdmissibleAmount(request.adjustedAdmissibleAmount());
        }
        claim.setClaimStatus(CeaClaimStatus.VERIFIED);
        claim.setVerifiedByOfficer(verifier);
        claim.setVerifiedAt(Instant.now());

        recordAction(claim, CeaClaimActionType.HR_VERIFY, verifier, CeaClaimStatus.SUBMITTED, CeaClaimStatus.VERIFIED,
                null, claim.getAdmissibleAmount(), null, request.remarks());
        return CeaClaimResponse.from(claim, documentService.list(claimId));
    }

    /**
     * Sets claimStatus = BILL_PASSED and records the sanction/bill particulars - this is the terminal
     * manual step; the claim then sits ready for PayrollBatchComputationService.processBatch() to pick
     * up via findPendingPayrollDisbursement() and move to DISBURSED on its own next run.
     */
    @Transactional
    public CeaClaimResponse passBill(Long claimId, Long accountsOfficerId, CeaClaimBillPassRequest request) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        if (claim.getClaimStatus() != CeaClaimStatus.VERIFIED) {
            throw new BusinessRuleViolationException("CEA claim " + claimId + " must be VERIFIED to pass bill but is " + claim.getClaimStatus());
        }
        Employee accountsOfficer = resolveEmployee(accountsOfficerId);
        claim.setClaimStatus(CeaClaimStatus.BILL_PASSED);
        claim.setPassedAmount(request.passedAmount());
        claim.setBillNo(request.billNo());
        claim.setBillDate(request.billDate());
        claim.setSanctionOrderNo(request.sanctionOrderNo());
        claim.setSanctionDate(request.sanctionDate());
        claim.setPassedByOfficer(accountsOfficer);
        claim.setSanctionedByOfficer(accountsOfficer);
        claim.setPassedAt(Instant.now());

        recordAction(claim, CeaClaimActionType.FINANCE_SANCTION, accountsOfficer, CeaClaimStatus.VERIFIED, CeaClaimStatus.BILL_PASSED,
                null, null, claim.getPassedAmount(), request.remarks());
        return CeaClaimResponse.from(claim, documentService.list(claimId));
    }

    @Transactional
    public CeaClaimResponse rejectClaim(Long claimId, Long actorEmployeeId, String reason) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        CeaClaimStatus fromStatus = claim.getClaimStatus();
        if (fromStatus != CeaClaimStatus.SUBMITTED && fromStatus != CeaClaimStatus.VERIFIED) {
            throw new BusinessRuleViolationException("CEA claim " + claimId + " can only be rejected while SUBMITTED or VERIFIED (is " + fromStatus + ")");
        }
        Employee actor = resolveEmployee(actorEmployeeId);
        claim.setClaimStatus(CeaClaimStatus.REJECTED);
        claim.setRejectionReason(reason);

        CeaClaimActionType actionType = fromStatus == CeaClaimStatus.SUBMITTED ? CeaClaimActionType.HR_REJECT : CeaClaimActionType.FINANCE_REJECT;
        recordAction(claim, actionType, actor, fromStatus, CeaClaimStatus.REJECTED, null, null, null, reason);
        return CeaClaimResponse.from(claim, documentService.list(claimId));
    }

    public CeaClaimResponse getById(Long claimId) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        return CeaClaimResponse.from(claim, documentService.list(claimId));
    }

    public CeaClaimResponse getOwnedById(Long claimId, Long employeeId) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        if (!claim.getEmployee().getId().equals(employeeId)) {
            throw new MasterDataNotFoundException(ENTITY_NAME, claimId);
        }
        return CeaClaimResponse.from(claim, documentService.list(claimId));
    }

    public List<CeaClaimResponse> listByEmployee(Long employeeId) {
        resolveEmployee(employeeId);
        return claimRepository.findByEmployeeId(employeeId).stream()
                .map(CeaClaimResponse::from)
                .toList();
    }

    /** HR's review queue - claims awaiting verifyClaim(). Documents are embedded (not the light from(claim) form) since the review panel shows them inline. */
    public List<CeaClaimResponse> pendingVerification() {
        return pendingVerification((root, query, cb) -> cb.conjunction());
    }

    public List<CeaClaimResponse> pendingVerification(Specification<EmployeeCeaClaim> scope) {
        Specification<EmployeeCeaClaim> status = (root, query, cb) -> cb.equal(root.get("claimStatus"), CeaClaimStatus.SUBMITTED);
        return claimRepository.findAll(scope.and(status), Sort.by("createdAt").ascending()).stream()
                .map(c -> CeaClaimResponse.from(c, documentService.list(c.getId())))
                .toList();
    }

    /** Finance's review queue - claims awaiting passBill(). Documents are embedded for the same reason as pendingVerification(). */
    public List<CeaClaimResponse> pendingBillPassing() {
        return pendingBillPassing((root, query, cb) -> cb.conjunction());
    }

    public List<CeaClaimResponse> pendingBillPassing(Specification<EmployeeCeaClaim> scope) {
        Specification<EmployeeCeaClaim> status = (root, query, cb) -> cb.equal(root.get("claimStatus"), CeaClaimStatus.VERIFIED);
        return claimRepository.findAll(scope.and(status), Sort.by("createdAt").ascending()).stream()
                .map(c -> CeaClaimResponse.from(c, documentService.list(c.getId())))
                .toList();
    }

    /** Officers' History / Log view - every claim across every employee, regardless of status, most recent first. */
    public List<CeaClaimResponse> listAll() {
        return listAll((root, query, cb) -> cb.conjunction());
    }

    public List<CeaClaimResponse> listAll(Specification<EmployeeCeaClaim> scope) {
        return claimRepository.findAll(scope, Sort.by("createdAt").descending()).stream()
                .map(CeaClaimResponse::from)
                .toList();
    }

    /** Claim Log & Trail / Claim Register: a claim's full, persisted action history, oldest first. */
    public List<CeaClaimActionResponse> history(Long claimId) {
        findOrThrow(claimId);
        return actionRepository.findByClaim_IdOrderByActedAtAsc(claimId).stream().map(CeaClaimActionResponse::from).toList();
    }

    public List<CeaClaimActionResponse> historyOwned(Long claimId, Long employeeId) {
        EmployeeCeaClaim claim = findOrThrow(claimId);
        if (!claim.getEmployee().getId().equals(employeeId)) {
            throw new MasterDataNotFoundException(ENTITY_NAME, claimId);
        }
        return actionRepository.findByClaim_IdOrderByActedAtAsc(claimId).stream().map(CeaClaimActionResponse::from).toList();
    }

    /** Dashboard tab: organisation-wide counts/totals (HR/Finance view). */
    public CeaClaimDashboardResponse dashboard() {
        return dashboard((root, query, cb) -> cb.conjunction());
    }

    public CeaClaimDashboardResponse dashboard(Specification<EmployeeCeaClaim> scope) {
        return buildDashboard(claimRepository.findAll(scope));
    }

    /** Dashboard tab: the caller's own claims only (employee self-service view). */
    public CeaClaimDashboardResponse dashboardForEmployee(Long employeeId) {
        resolveEmployee(employeeId);
        return buildDashboard(claimRepository.findByEmployeeId(employeeId));
    }

    private CeaClaimDashboardResponse buildDashboard(List<EmployeeCeaClaim> claims) {
        long submitted = claims.stream().filter(c -> c.getClaimStatus() == CeaClaimStatus.SUBMITTED).count();
        long verified = claims.stream().filter(c -> c.getClaimStatus() == CeaClaimStatus.VERIFIED).count();
        long awaitingPayroll = claims.stream()
                .filter(c -> c.getClaimStatus() == CeaClaimStatus.BILL_PASSED && !c.isPayrollProcessed()).count();
        long disbursed = claims.stream().filter(c -> c.getClaimStatus() == CeaClaimStatus.DISBURSED).count();
        BigDecimal totalClaimed = claims.stream().map(EmployeeCeaClaim::getClaimedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSanctioned = claims.stream()
                .filter(c -> c.getClaimStatus() == CeaClaimStatus.BILL_PASSED || c.getClaimStatus() == CeaClaimStatus.DISBURSED)
                .map(EmployeeCeaClaim::getPassedAmount).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CeaClaimDashboardResponse(submitted, verified, awaitingPayroll, disbursed, totalClaimed, totalSanctioned);
    }

    /** Employee Eligibility tab: every dependent on the Family Register plus their claims for the requested academic year. */
    public List<CeaEligibilityItemResponse> eligibility(Long employeeId, String academicYear) {
        resolveEmployee(employeeId);
        return dependentRepository.findByEmployeeId(employeeId).stream()
                .map(dependent -> new CeaEligibilityItemResponse(
                        DependentResponse.from(dependent),
                        academicYear,
                        claimRepository.findByDependentIdAndAcademicYear(dependent.getId(), academicYear).stream()
                                .map(CeaClaimResponse::from).toList()))
                .toList();
    }

    /** Claim Register tab: filtered claim list plus totals for the footer row. */
    public CeaClaimRegisterResponse register(String academicYear, Long regionalOfficeId, CeaClaimStatus status, String search) {
        return register(academicYear, regionalOfficeId, status, search, (root, query, cb) -> cb.conjunction());
    }

    public CeaClaimRegisterResponse register(String academicYear, Long regionalOfficeId, CeaClaimStatus status, String search,
                                             Specification<EmployeeCeaClaim> scope) {
        Specification<EmployeeCeaClaim> filters = (root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (academicYear != null) predicates.add(cb.equal(root.get("academicYear"), academicYear));
            if (regionalOfficeId != null) {
                var employee = root.join("employee", jakarta.persistence.criteria.JoinType.INNER);
                var directOffice = employee.join("regionalOffice", jakarta.persistence.criteria.JoinType.LEFT);
                var dpcOffice = employee.join("departmentalPurchaseCentre", jakarta.persistence.criteria.JoinType.LEFT)
                        .join("regionalOffice", jakarta.persistence.criteria.JoinType.LEFT);
                predicates.add(cb.equal(cb.coalesce(directOffice.<Long>get("id"), dpcOffice.<Long>get("id")), regionalOfficeId));
            }
            if (status != null) predicates.add(cb.equal(root.get("claimStatus"), status));
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.toLowerCase(java.util.Locale.ROOT) + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("claimNo")), pattern),
                        cb.like(cb.lower(root.get("employee").get("employeeCode")), pattern),
                        cb.like(cb.lower(root.get("employee").get("fullName")), pattern), cb.like(cb.lower(root.get("dependent").get("name")), pattern)));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        List<EmployeeCeaClaim> claims = claimRepository.findAll(scope.and(filters), Sort.by("createdAt").descending());
        BigDecimal totalClaimed = claims.stream().map(EmployeeCeaClaim::getClaimedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalAdmissible = claims.stream()
                .filter(c -> c.getClaimStatus() != CeaClaimStatus.SUBMITTED && c.getClaimStatus() != CeaClaimStatus.REJECTED)
                .map(EmployeeCeaClaim::getAdmissibleAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSanctioned = claims.stream()
                .filter(c -> c.getClaimStatus() == CeaClaimStatus.BILL_PASSED || c.getClaimStatus() == CeaClaimStatus.DISBURSED)
                .map(EmployeeCeaClaim::getPassedAmount).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<CeaClaimResponse> responses = claims.stream().map(CeaClaimResponse::from).toList();
        return new CeaClaimRegisterResponse(responses, responses.size(), totalClaimed, totalAdmissible, totalSanctioned);
    }

    public List<CeaClaimDocumentResponse> documents(Long claimId) {
        findOrThrow(claimId);
        return documentService.list(claimId);
    }

    public byte[] downloadDocumentOwned(Long claimId, Long documentId, Long employeeId) {
        return documentService.downloadOwned(claimId, documentId, employeeId);
    }

    public byte[] downloadDocumentAsReviewer(Long claimId, Long documentId) {
        findOrThrow(claimId);
        return documentService.downloadAsReviewer(claimId, documentId);
    }

    public CeaClaimDocumentResponse documentMetadata(Long claimId, Long documentId) {
        return documentService.metadata(claimId, documentId);
    }

    private void recordAction(EmployeeCeaClaim claim, CeaClaimActionType actionType, Employee actor,
                               CeaClaimStatus fromStatus, CeaClaimStatus toStatus,
                               BigDecimal claimedAmount, BigDecimal admissibleAmount, BigDecimal passedAmount, String remarks) {
        actionRepository.save(new EmployeeCeaClaimAction(claim, actionType, actor, fromStatus, toStatus,
                claimedAmount, admissibleAmount, passedAmount, remarks));
    }

    private EmployeeDependent resolveDependent(Long employeeId, Long dependentId) {
        EmployeeDependent dependent = dependentRepository.findById(dependentId)
                .orElseThrow(() -> new MasterDataNotFoundException("Dependent", dependentId));
        if (!dependent.getEmployee().getId().equals(employeeId)) {
            throw new MasterDataNotFoundException("Dependent", dependentId);
        }
        return dependent;
    }

    private EmployeeCeaClaim findOrThrow(Long id) {
        return claimRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException(ENTITY_NAME, id));
    }

    private Employee resolveEmployee(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new EmployeeNotFoundException(id));
    }
}
