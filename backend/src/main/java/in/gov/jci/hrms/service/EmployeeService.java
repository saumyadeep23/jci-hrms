package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.ContactSelfUpdateRequest;
import in.gov.jci.hrms.dto.EmployeeRequest;
import in.gov.jci.hrms.dto.EmployeeResponse;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeEmploymentCategory;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmployeeSuperannuationDetails;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.LanguageMaster;
import in.gov.jci.hrms.entity.PostIncumbency;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.ReligionMaster;
import in.gov.jci.hrms.entity.VacancyStatus;
import in.gov.jci.hrms.dto.PostIncumbencyRequest;
import in.gov.jci.hrms.entity.AssignmentType;
import in.gov.jci.hrms.exception.DuplicateEmployeeException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSpecification;
import in.gov.jci.hrms.repository.EmployeeSuperannuationDetailsRepository;
import in.gov.jci.hrms.repository.LanguageMasterRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.ReligionMasterRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final DepartmentRepository departmentRepository;
    private final DesignationRepository designationRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;
    private final EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    private final EmployeeSuperannuationDetailsRepository superannuationDetailsRepository;
    private final EmployeeCodeGeneratorService employeeCodeGeneratorService;
    private final CpfAcNoGeneratorService cpfAcNoGeneratorService;
    private final PostMasterRepository postMasterRepository;
    private final PostIncumbencyRepository postIncumbencyRepository;
    private final PostIncumbencyService postIncumbencyService;
    /** PIMS -> ALMS: announces a persisted Employee Code / a corrected Date of Joining without knowing anything about Leave (optional: absent in plain unit tests). */
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setEventPublisher(org.springframework.context.ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    /**
     * PIMS Personal Particulars enhancement (V126) - setter-injected (same
     * pattern as eventPublisher above) rather than added to the constructor,
     * so the existing EmployeeServiceTest manual-construction call site
     * doesn't need touching. Real Spring wiring always supplies both; only
     * absent in that one unit test, which never supplies a religionId/
     * motherLanguageId, so resolveReligion/resolveMotherLanguage never
     * actually dereference a null repository there.
     */
    private ReligionMasterRepository religionMasterRepository;
    private LanguageMasterRepository languageMasterRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setReligionMasterRepository(ReligionMasterRepository religionMasterRepository) {
        this.religionMasterRepository = religionMasterRepository;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setLanguageMasterRepository(LanguageMasterRepository languageMasterRepository) {
        this.languageMasterRepository = languageMasterRepository;
    }

    private final RbacSecurity rbac;

    public EmployeeService(EmployeeRepository employeeRepository,
                            DepartmentRepository departmentRepository,
                            DesignationRepository designationRepository,
                            RegionalOfficeRepository regionalOfficeRepository,
                            DepartmentalPurchaseCentreRepository dpcRepository,
                            EmployeeEmploymentCategoryRepository employmentCategoryRepository,
                            EmployeeSuperannuationDetailsRepository superannuationDetailsRepository,
                            EmployeeCodeGeneratorService employeeCodeGeneratorService,
                            CpfAcNoGeneratorService cpfAcNoGeneratorService,
                            PostMasterRepository postMasterRepository,
                            PostIncumbencyRepository postIncumbencyRepository,
                            PostIncumbencyService postIncumbencyService,
                            RbacSecurity rbac) {
        this.employeeRepository = employeeRepository;
        this.departmentRepository = departmentRepository;
        this.designationRepository = designationRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.dpcRepository = dpcRepository;
        this.employmentCategoryRepository = employmentCategoryRepository;
        this.superannuationDetailsRepository = superannuationDetailsRepository;
        this.employeeCodeGeneratorService = employeeCodeGeneratorService;
        this.cpfAcNoGeneratorService = cpfAcNoGeneratorService;
        this.postMasterRepository = postMasterRepository;
        this.postIncumbencyRepository = postIncumbencyRepository;
        this.postIncumbencyService = postIncumbencyService;
        this.rbac = rbac;
    }

    @Transactional
    public EmployeeResponse create(EmployeeRequest request) {
        return create(request, employeeCodeGeneratorService.generateNext());
    }

    /** GET /api/employees/next-cpf-ac-no - a preview/placeholder only (see Step1Personal's use of it), never reserved - the real value is resolved fresh in create() below to avoid a stale suggestion colliding with one assigned in the meantime. */
    public String generateNextCpfAcNo() {
        return cpfAcNoGeneratorService.generateNext();
    }

    /** Used by EmployeeOnboardingService, which allocates the code once up front at draft-start time. */
    @Transactional
    public EmployeeResponse create(EmployeeRequest request, String employeeCode) {
        PersonNameRules.assertValidForCreate(request.firstName(), request.middleName(), request.lastName());
        String cpfAcNo = request.cpfAcNo() == null || request.cpfAcNo().isBlank()
                ? cpfAcNoGeneratorService.generateNext()
                : request.cpfAcNo().trim();
        Employee employee = new Employee(
                employeeCode, request.salutation(), PersonNameRules.normalise(request.firstName()), PersonNameRules.normalise(request.lastName()), request.gender(),
                request.dateOfBirth(), request.maritalStatus(), request.panNumber(), cpfAcNo, request.personalEmail(),
                request.phone(), request.dateOfJoining(),
                resolveDepartment(request.departmentId()), resolveDesignation(request.designationId())
        );
        applyOptionalFields(employee, request);
        Employee saved = save(employee);
        syncPostAssignment(saved, request.postId());
        // Successful onboarding -> Employee Code persisted: the activation signal for ALMS. Same transaction (outbox), initialization runs after commit.
        if (eventPublisher != null) {
            eventPublisher.publishEvent(new LeaveInitializationEvents.EmployeeCodeGenerated(saved.getId(), saved.getEmployeeCode()));
        }

        return EmployeeResponse.from(saved, null, null, resolveCurrentPost(saved.getId()));
    }

    public EmployeeResponse getById(Long id) {
        Employee employee = findEmployeeOrThrow(id);
        EmployeeEmploymentCategory category = employmentCategoryRepository.findByEmployeeId(id).orElse(null);
        EmployeeSuperannuationDetails superannuation = superannuationDetailsRepository.findByEmployeeId(id).orElse(null);
        return EmployeeResponse.from(employee, category != null ? category.getEmploymentCategory() : null,
                superannuation != null ? superannuation.getSuperannuationDate() : null, resolveCurrentPost(id));
    }

    /**
     * Employee Directory listing - search (employeeCode/fullName), roId/designationId/departmentId/
     * employmentType filters, and a status filter defaulting to ACTIVE (so terminated/inactive
     * employees don't clutter the directory unless explicitly asked for). employmentCategory is
     * still resolved with one batched (not per-row) query, same as before, for the Renew-vs-
     * View-Profile action gate.
     */
    public Page<EmployeeResponse> list(String search, Long roId, Long designationId, Long departmentId,
                                        EmploymentCategory employmentType, String status, Pageable pageable,
                                        Authentication authentication) {
        // Office-access scope enforcement (VAPT VRA-H1): filtered at the query level, before
        // pagination - an explicit roId outside the resolved scope naturally yields an empty page
        // (not a 403), consistent with "don't reveal existence" for a list endpoint.
        // The controller's @PreAuthorize also admits a caller via an org-wide (ALL_JCI) CPF_VIEW
        // grant alone (CPF Trust users needing the picker to open another member's passbook/loan/
        // transfer record) - preserved here exactly, since that path never carried an
        // EMPLOYEE_DIRECTORY_VIEW grant at all and would otherwise see zero rows despite being
        // legitimately admitted.
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.EMPLOYEE_DIRECTORY_VIEW);
        if (!(access instanceof ScopedAccess.AllJci) && rbac.hasPermissionAllJci(authentication, "CPF_VIEW")) {
            access = ScopedAccess.allJci();
        }
        Specification<Employee> spec = EmployeeSpecification.filterEmployees(search, roId, designationId, departmentId, employmentType, status)
                .and(EmployeeSpecification.officeScope(access));
        Page<Employee> employees = employeeRepository.findAll(spec, pageable);
        List<Long> employeeIds = employees.getContent().stream().map(Employee::getId).toList();
        Map<Long, EmploymentCategory> categoryByEmployeeId = employmentCategoryRepository.findByEmployeeIdIn(employeeIds).stream()
                .collect(Collectors.toMap(cat -> cat.getEmployee().getId(), EmployeeEmploymentCategory::getEmploymentCategory));
        // includeRestrictedParticulars=false: Religion/derived minority classification/Height/Service Book
        // Number/Mother Language/Personal Mark of Identification must not appear on the broad Employee
        // Directory listing (Spec Section 21-22/43), regardless of what's actually recorded for a row.
        return employees.map(employee -> EmployeeResponse.from(employee, categoryByEmployeeId.get(employee.getId()), null, null, false));
    }

    @Transactional
    public EmployeeResponse update(Long id, EmployeeRequest request) {
        Employee employee = findEmployeeOrThrow(id);
        rejectWorkflowControlledMutation(employee, request);
        // Only the name parts the user changed are held to the letters-only rule, so a legacy name never blocks an unrelated edit.
        PersonNameRules.assertValidForUpdate(request.firstName(), request.middleName(), request.lastName(),
                employee.getFirstName(), employee.getMiddleName(), employee.getLastName());

        employee.setSalutation(request.salutation());
        employee.setFirstName(PersonNameRules.normalise(request.firstName()));
        employee.setLastName(PersonNameRules.normalise(request.lastName()));
        employee.setGender(request.gender());
        employee.setDateOfBirth(request.dateOfBirth());
        employee.setMaritalStatus(request.maritalStatus());
        employee.setPanNumber(request.panNumber());
        if (request.cpfAcNo() != null && !request.cpfAcNo().isBlank()) {
            employee.setCpfAcNo(request.cpfAcNo().trim());
        }
        employee.setPersonalEmail(request.personalEmail());
        employee.setPhone(request.phone());
        java.time.LocalDate previousDoj = employee.getDateOfJoining();
        employee.setDateOfJoining(request.dateOfJoining());
        if (eventPublisher != null && previousDoj != null && !previousDoj.equals(request.dateOfJoining())) {
            eventPublisher.publishEvent(new LeaveInitializationEvents.DateOfJoiningChanged(employee.getId(), previousDoj, request.dateOfJoining()));
        }
        employee.setDepartment(resolveDepartment(request.departmentId()));
        employee.setDesignation(resolveDesignation(request.designationId()));
        applyOptionalFields(employee, request);
        Employee saved = save(employee);

        return EmployeeResponse.from(saved, null, null, resolveCurrentPost(saved.getId()));
    }

    /**
     * PIMS Personal Particulars Phase 2 continuation - the ONLY two methods that mutate
     * Employee.religion/motherLanguage on behalf of an approved PersonalParticularsChangeRequest
     * (RELIGION/MOTHER_LANGUAGE particular types). Deliberately narrow (one FK each) rather than
     * routing through the general update() - a change-request approval must only ever apply the
     * one field it was raised for, never any other field a stale EmployeeRequest payload might
     * carry. National Minority Classification is never set here - it has no setter and no column;
     * Employee.deriveNationalMinorityClassification() recomputes it from religion on every read.
     */
    @Transactional
    public EmployeeResponse applyReligionChange(Long employeeId, Long religionId) {
        Employee employee = findEmployeeOrThrow(employeeId);
        employee.setReligion(resolveReligion(religionId));
        Employee saved = save(employee);
        return EmployeeResponse.from(saved, null, null, resolveCurrentPost(saved.getId()));
    }

    @Transactional
    public EmployeeResponse applyMotherLanguageChange(Long employeeId, Long motherLanguageId) {
        Employee employee = findEmployeeOrThrow(employeeId);
        employee.setMotherLanguage(resolveMotherLanguage(motherLanguageId));
        Employee saved = save(employee);
        return EmployeeResponse.from(saved, null, null, resolveCurrentPost(saved.getId()));
    }

    /**
     * PIMS Phase 2B-2 (Spec Section 4, DIRECT_SELF_UPDATE) - the only two
     * Employee fields an employee can write for themselves without going
     * through a change-request or HR at all: personalEmail and phone
     * (personal mobile). Deliberately narrow, like applyReligionChange/
     * applyMotherLanguageChange above - never routes through the general
     * update()/applyOptionalFields(), so a caller here can never touch
     * officialEmail/officialMobile (assigned/institutional identifiers,
     * still HR-only) or any other field.
     */
    @Transactional
    public EmployeeResponse updateOwnContact(Long employeeId, ContactSelfUpdateRequest request) {
        Employee employee = findEmployeeOrThrow(employeeId);
        employee.setPersonalEmail(request.personalEmail());
        employee.setPhone(request.phone());
        Employee saved = save(employee);
        return EmployeeResponse.from(saved, null, null, resolveCurrentPost(saved.getId()));
    }

    /**
     * Assigns/releases the employee's Sanctioned Post (post_master), keeping
     * vacancy_status in sync. Neither PostIncumbencyService.create()/end()
     * nor the DB (trg_sync_post_vacancy only fires for assignment_type =
     * 'REGULAR', a value post_incumbency's own CHECK constraint doesn't
     * actually permit) ever flip post_master.vacancy_status for a
     * SUBSTANTIVE incumbency - see EmployeeOnboardingService.finalizeOnboarding()
     * for the same explicit-flip workaround this mirrors. newPostId == null
     * means "release the currently held post, assign none"; a no-op if the
     * employee already holds newPostId.
     */
    @Transactional
    void syncPostAssignment(Employee employee, Long newPostId) {
        PostIncumbency currentSubstantive = postIncumbencyRepository.findByEmployeeIdAndActiveTrue(employee.getId()).stream()
                .filter(pi -> pi.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .findFirst()
                .orElse(null);
        Long currentPostId = currentSubstantive != null ? currentSubstantive.getPost().getId() : null;

        if (Objects.equals(currentPostId, newPostId)) {
            return;
        }

        if (currentSubstantive != null) {
            PostMaster oldPost = currentSubstantive.getPost();
            postIncumbencyService.end(currentSubstantive.getId(), LocalDate.now());
            oldPost.setVacancyStatus(VacancyStatus.VACANT);
            postMasterRepository.save(oldPost);
        }

        if (newPostId != null) {
            PostMaster newPost = postMasterRepository.findById(newPostId)
                    .orElseThrow(() -> new MasterDataNotFoundException("Post", newPostId));
            postIncumbencyService.create(new PostIncumbencyRequest(
                    newPost.getId(), employee.getId(), AssignmentType.SUBSTANTIVE, LocalDate.now(), null,
                    "Assigned via Edit Employee"));
            newPost.setVacancyStatus(VacancyStatus.OCCUPIED);
            postMasterRepository.save(newPost);

            employee.setDepartment(newPost.getDepartment());
            employee.setDesignation(newPost.getDesignation());
            employee.setRegionalOffice(newPost.getRegionalOffice());
            employee.setDepartmentalPurchaseCentre(newPost.getDepartmentalPurchaseCentre());
            employeeRepository.saveAndFlush(employee);
        }
    }

    private PostMaster resolveCurrentPost(Long employeeId) {
        return postIncumbencyRepository.findByEmployeeIdAndActiveTrue(employeeId).stream()
                .filter(pi -> pi.getAssignmentType() == AssignmentType.SUBSTANTIVE)
                .map(PostIncumbency::getPost)
                .findFirst()
                .orElse(null);
    }

    @Transactional
    public void delete(Long id) {
        Employee employee = findEmployeeOrThrow(id);
        if(employee.isExternalOfficer()) throw new BusinessRuleViolationException("Retain the external officer's identity and history; relinquish charge through the Charge Register");
        employee.setStatus(EmployeeStatus.TERMINATED);
        employee.setDeletedAt(Instant.now());
    }

    /** "XXXX-XXXX-1234" - PIMS_SPEC.md Step 1 ("Aadhaar Ref (12 digits, stored masked")). */
    static String maskAadhaar(String rawTwelveDigits) {
        if (rawTwelveDigits == null) {
            return null;
        }
        return "XXXX-XXXX-" + rawTwelveDigits.substring(8);
    }

    private void applyOptionalFields(Employee employee, EmployeeRequest request) {
        employee.setMiddleName(PersonNameRules.normalise(request.middleName()));
        employee.setBloodGroup(request.bloodGroup());
        employee.setNationality(request.nationality());
        // motherTongue is a legacy reconciliation value. Forward writes use only motherLanguage.
        employee.setAadhaarRefNumber(maskAadhaar(request.aadhaarNumber()));
        employee.setOfficialEmail(request.officialEmail());
        employee.setOfficialMobile(request.officialMobile());
        employee.setRegionalOffice(resolveRegionalOffice(request.roId()));
        employee.setDepartmentalPurchaseCentre(resolveDpc(request.dpcId()));
        // request.payScaleId() is deliberately never read here - V60 dropped employees.pay_scale_id/
        // Employee.payScale entirely (see that migration's header); the field survives on
        // EmployeeRequest only because removing it would ripple through every positional-constructor
        // test, same reasoning as OnboardingPersonalDetailsRequest's own now-inert fields.
        employee.setStatus(request.status());
        employee.setGeofenceExempted(request.geofenceExempted());

        boolean epsEligible = Boolean.TRUE.equals(request.isEpsEligible());
        employee.setNpsEligible(request.isNpsEligible() == null || request.isNpsEligible());
        employee.setEpsEligible(epsEligible);
        // Higher pension only ever makes sense when EPS itself applies - force-cleared rather than
        // rejected, since a client that flips EPS off isn't expected to also remember to clear this.
        employee.setEpsHigherPensionEligible(epsEligible && Boolean.TRUE.equals(request.isEpsHigherPensionEligible()));
        employee.setPranNumber(request.pranNumber());
        employee.setUanNo(request.uanNo());

        // PIMS Personal Particulars enhancement (V126).
        employee.setReligion(resolveReligion(request.religionId()));
        employee.setHeightFeet(request.heightFeet());
        employee.setHeightInches(request.heightInches());
        employee.setServiceBookNumber(request.serviceBookNumber());
        employee.setMotherLanguage(resolveMotherLanguage(request.motherLanguageId()));
        employee.setPersonalMarkOfIdentification(normalizeToNull(request.personalMarkOfIdentification()));
    }

    private void rejectWorkflowControlledMutation(Employee employee, EmployeeRequest request) {
        boolean changed = !Objects.equals(employee.getDepartment().getId(), request.departmentId())
                || !Objects.equals(employee.getDesignation().getId(), request.designationId())
                || !Objects.equals(employee.getDateOfJoining(), request.dateOfJoining())
                || employee.getStatus() != request.status()
                || !Objects.equals(employee.getRegionalOffice() == null ? null : employee.getRegionalOffice().getId(), request.roId())
                || !Objects.equals(employee.getDepartmentalPurchaseCentre() == null ? null : employee.getDepartmentalPurchaseCentre().getId(), request.dpcId())
                || request.postId() != null;
        if (changed) throw new BusinessRuleViolationException("Employment, posting, office, status and date-of-joining changes require their dedicated workflow.");
    }

    /** Blank -> null (Spec Section 21) - never persists "N/A"/"None" merely to avoid NULL. */
    private String normalizeToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private ReligionMaster resolveReligion(Long id) {
        if (id == null) {
            return null;
        }
        return religionMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Religion", id));
    }

    private LanguageMaster resolveMotherLanguage(Long id) {
        if (id == null) {
            return null;
        }
        return languageMasterRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Mother Language", id));
    }

    private Department resolveDepartment(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Department", id));
    }

    private Designation resolveDesignation(Long id) {
        return designationRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Designation", id));
    }

    private RegionalOffice resolveRegionalOffice(Long id) {
        if (id == null) {
            return null;
        }
        return regionalOfficeRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("Regional Office", id));
    }

    private DepartmentalPurchaseCentre resolveDpc(Long id) {
        if (id == null) {
            return null;
        }
        return dpcRepository.findById(id)
                .orElseThrow(() -> new MasterDataNotFoundException("DPC", id));
    }


    private Employee findEmployeeOrThrow(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new EmployeeNotFoundException(id));
    }

    private Employee save(Employee employee) {
        try {
            return employeeRepository.saveAndFlush(employee);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateEmployeeException(
                    "Employee code, PAN, personal email, or Service Book Number already in use: "
                            + employee.getEmployeeCode() + " / " + employee.getPanNumber() + " / " + employee.getServiceBookNumber());
        }
    }
}
