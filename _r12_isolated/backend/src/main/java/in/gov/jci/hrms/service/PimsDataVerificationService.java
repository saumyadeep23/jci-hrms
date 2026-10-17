package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PimsDataVerificationDtos.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.exception.VerifiedDomainLockedException;
import in.gov.jci.hrms.repository.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * PIMS P6 - domain-wise take-on and permanent verification of migrated employee data.
 *
 * <p>Lifecycle per (employee, domain): PENDING (no row - migration never implies verification) -> IN_PROGRESS -> VERIFIED_LOCKED (terminal,
 * DB-protected, no unlock). Every entry point re-checks authenticated actor + DB-backed permission + personnel scope over the subject employee;
 * verifier, timestamps and lock ownership come from the principal, never the request. PIMS verification and ePF document verification are
 * independent decisions: evidence links only reference EmployeeDocument and never read-modify its verification state.
 */
@Service
@Transactional(readOnly = true)
public class PimsDataVerificationService {

    private static final Pattern AADHAAR_LIKE = Pattern.compile("(?<!\\d)\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}(?!\\d)");
    private static final Pattern PAN_LIKE = Pattern.compile("(?i)\\b[A-Z]{5}[0-9]{4}[A-Z]\\b");

    private final PimsDomainVerificationRepository verifications;
    private final PimsVerificationEvidenceLinkRepository evidenceLinks;
    private final PimsVerificationIssueRepository issues;
    private final PimsVerificationDomainConfigRepository configs;
    private final EmployeeRepository employees;
    private final EmployeeDocumentRepository documents;
    private final EmployeeAddressRepository addresses;
    private final EmployeeBankAccountRepository bankAccounts;
    private final EmployeeQualificationRepository qualifications;
    private final EmployeePastServiceRecordRepository pastServices;
    private final EmployeeNomineeRepository nominees;
    private final EmployeeDependentRepository dependents;
    private final EmployeeFamilyDetailsRepository familyDetails;
    private final EmployeeSocialProfileRepository socialProfiles;
    private final PermanentAddressChangeRequestRepository permanentAddressRequests;
    private final FamilyNomineeChangeRequestRepository familyRequests;
    private final PersonalParticularsChangeRequestRepository particularRequests;
    private final PimsVerificationAccess access;
    private final PimsVerificationAuditService audit;

    public PimsDataVerificationService(PimsDomainVerificationRepository verifications, PimsVerificationEvidenceLinkRepository evidenceLinks,
                                       PimsVerificationIssueRepository issues, PimsVerificationDomainConfigRepository configs, EmployeeRepository employees,
                                       EmployeeDocumentRepository documents, EmployeeAddressRepository addresses, EmployeeBankAccountRepository bankAccounts,
                                       EmployeeQualificationRepository qualifications, EmployeePastServiceRecordRepository pastServices, EmployeeNomineeRepository nominees,
                                       EmployeeDependentRepository dependents, EmployeeFamilyDetailsRepository familyDetails, EmployeeSocialProfileRepository socialProfiles,
                                       PermanentAddressChangeRequestRepository permanentAddressRequests, FamilyNomineeChangeRequestRepository familyRequests,
                                       PersonalParticularsChangeRequestRepository particularRequests, PimsVerificationAccess access, PimsVerificationAuditService audit) {
        this.verifications = verifications; this.evidenceLinks = evidenceLinks; this.issues = issues; this.configs = configs; this.employees = employees;
        this.documents = documents; this.addresses = addresses; this.bankAccounts = bankAccounts; this.qualifications = qualifications; this.pastServices = pastServices;
        this.nominees = nominees; this.dependents = dependents; this.familyDetails = familyDetails; this.socialProfiles = socialProfiles;
        this.permanentAddressRequests = permanentAddressRequests; this.familyRequests = familyRequests; this.particularRequests = particularRequests;
        this.access = access; this.audit = audit;
    }

    // ---- reads -------------------------------------------------------------------------------------------------------

    public EmployeeVerificationView view(Authentication authentication, Long employeeId) {
        access.require(authentication, PimsVerificationAccess.VIEW, employeeId);
        Employee employee = employee(employeeId);
        Long actorId = access.requireActor(authentication);
        List<PimsVerificationIssue> allIssues = issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId);
        List<DomainView> domainViews = new ArrayList<>();
        int pending = 0, inProgress = 0, locked = 0;
        for (PimsVerificationDomain domain : PimsVerificationDomain.values()) {
            DomainView view = domainView(authentication, actorId, employee, domain, allIssues);
            domainViews.add(view);
            switch (view.state()) {
                case PENDING -> pending++;
                case IN_PROGRESS -> inProgress++;
                case VERIFIED_LOCKED -> locked++;
            }
        }
        return new EmployeeVerificationView(employee.getId(), employee.getEmployeeCode(), employee.getFullName(),
                employee.getRegionalOffice() == null ? null : employee.getRegionalOffice().getName(), String.valueOf(employee.getStatus()),
                pending, inProgress, locked, domainViews, allIssues.stream().map(PimsDataVerificationService::issueView).toList());
    }

    public List<DomainConfigView> configuration(Authentication authentication) {
        access.requireActor(authentication);
        return configs.findAll().stream().sorted(Comparator.comparing(c -> c.getDomain().ordinal()))
                .map(c -> new DomainConfigView(c.getDomain(), c.getDomain().label(), c.isActive(), c.isEvidenceRequired(), c.isDistinctVerifierRequired(), c.getVersion())).toList();
    }

    // ---- take-on lifecycle -------------------------------------------------------------------------------------------

    @Transactional
    public DomainView start(Authentication authentication, Long employeeId, PimsVerificationDomain domain) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        Employee employee = employee(employeeId);
        if (!config(domain).isActive()) {
            throw new BusinessRuleViolationException("The " + domain.label() + " domain is not active for take-on.");
        }
        if (verifications.findByEmployee_IdAndDomain(employeeId, domain).isEmpty()) {
            try {
                verifications.saveAndFlush(new PimsDomainVerification(employee, domain, employee(actorId)));
            } catch (DataIntegrityViolationException raced) {
                // Two HR users started the same domain at once; the unique (employee, domain) row already exists - idempotent.
            }
        }
        return domainView(authentication, actorId, employee, domain, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
    }

    @Transactional
    public DomainView saveDraft(Authentication authentication, Long employeeId, PimsVerificationDomain domain, DraftRequest request) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        PimsDomainVerification row = editableRow(employeeId, domain, request.expectedVersion());
        row.saveDraft(request.nilDeclared(), trim(request.remarks()), employee(actorId));
        verifications.saveAndFlush(row);
        return domainView(authentication, actorId, row.getEmployee(), domain, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
    }

    @Transactional
    public DomainView linkEvidence(Authentication authentication, Long employeeId, PimsVerificationDomain domain, LinkEvidenceRequest request) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        PimsDomainVerification row = editableRow(employeeId, domain, request.expectedVersion());
        EmployeeDocument document = documents.findById(request.documentId()).orElseThrow(() -> new MasterDataNotFoundException("Evidence document", request.documentId()));
        // Resource relationship: the document must belong to the SUBJECT employee. A foreign id looks identical to a missing one.
        if (document.getEmployee() == null || !employeeId.equals(document.getEmployee().getId())) {
            throw new MasterDataNotFoundException("Evidence document", request.documentId());
        }
        if (document.getSupersededAt() != null) {
            throw new BusinessRuleViolationException("A superseded document version cannot be linked as evidence; link its current version.");
        }
        if (document.getVerificationStatus() == DocumentVerificationStatus.REJECTED) {
            throw new BusinessRuleViolationException("A document rejected in the e-Personal File cannot be linked as verification evidence.");
        }
        if (evidenceLinks.existsByVerification_IdAndDocument_IdAndUnlinkedAtIsNull(row.getId(), document.getId())) {
            throw new BusinessRuleViolationException("This document is already linked as evidence for this domain.");
        }
        Employee actor = employee(actorId);
        evidenceLinks.save(new PimsVerificationEvidenceLink(row, document, actor));
        row.touch(actor);
        verifications.saveAndFlush(row);
        return domainView(authentication, actorId, row.getEmployee(), domain, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
    }

    @Transactional
    public DomainView unlinkEvidence(Authentication authentication, Long employeeId, PimsVerificationDomain domain, Long linkId, VersionRequest request) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        PimsDomainVerification row = editableRow(employeeId, domain, request.expectedVersion());
        PimsVerificationEvidenceLink link = evidenceLinks.findByIdAndVerification_Id(linkId, row.getId())
                .filter(PimsVerificationEvidenceLink::isActive).orElseThrow(() -> new MasterDataNotFoundException("Evidence link", linkId));
        Employee actor = employee(actorId);
        link.unlink(actor);
        row.touch(actor);
        verifications.saveAndFlush(row);
        return domainView(authentication, actorId, row.getEmployee(), domain, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
    }

    @Transactional
    public DomainView verifyAndLock(Authentication authentication, Long employeeId, PimsVerificationDomain domain, VerifyRequest request) {
        access.require(authentication, PimsVerificationAccess.LOCK, employeeId);
        Long actorId = access.requireActor(authentication);
        PimsDomainVerification row = editableRow(employeeId, domain, request.expectedVersion());
        Employee employee = row.getEmployee();
        List<ReadinessIssue> blockers = readiness(employee, domain, row, config(domain), actorId, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
        if (!blockers.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("domain", domain); details.put("blockers", blockers.stream().map(ReadinessIssue::code).toList());
            audit.record(employeeId, PimsVerificationAuditService.VERIFICATION_REJECTED, details);
            throw new BusinessRuleViolationException("Verification blocked: " + String.join("; ", blockers.stream().map(ReadinessIssue::message).toList()));
        }
        row.lock(employee(actorId), trim(request.remarks()));
        verifications.saveAndFlush(row);
        return domainView(authentication, actorId, employee, domain, issues.findByEmployee_IdOrderByRaisedAtDesc(employeeId));
    }

    // ---- exceptions / discrepancies ----------------------------------------------------------------------------------

    @Transactional
    public IssueView raiseIssue(Authentication authentication, Long employeeId, PimsVerificationDomain domain, RaiseIssueRequest request) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        assertNoSensitiveIdentifiers(request.description());
        String fieldCode = validFieldCode(request.fieldCode(), domain);
        if (verifications.existsByEmployee_IdAndDomainAndState(employeeId, domain, PimsVerificationState.VERIFIED_LOCKED)) {
            throw new VerifiedDomainLockedException("The " + domain.label() + " baseline is verified and locked; an employee discrepancy report is the route for challenging it.");
        }
        PimsVerificationIssue issue = issues.save(new PimsVerificationIssue(employee(employeeId), domain, PimsIssueSource.HR_REVIEW, fieldCode, request.description().trim(), employee(actorId)));
        return issueView(issue);
    }

    @Transactional
    public IssueView resolveIssue(Authentication authentication, Long employeeId, Long issueId, ResolveIssueRequest request) {
        access.require(authentication, PimsVerificationAccess.PREPARE, employeeId);
        Long actorId = access.requireActor(authentication);
        assertNoSensitiveIdentifiers(request.remarks());
        // Resource relationship: the issue must belong to the subject employee named in the (authorised) path.
        PimsVerificationIssue issue = issues.findByIdAndEmployee_Id(issueId, employeeId).orElseThrow(() -> new MasterDataNotFoundException("Verification issue", issueId));
        if (issue.getStatus() != PimsIssueStatus.OPEN) {
            throw new BusinessRuleViolationException("This exception is already resolved.");
        }
        if (!Objects.equals(issue.getVersion(), request.expectedVersion())) {
            staleConflict(employeeId, "ISSUE", issue.getVersion(), request.expectedVersion());
        }
        issue.resolve(employee(actorId), request.remarks().trim());
        return issueView(issues.saveAndFlush(issue));
    }

    /** Employee self-service (REPORT_DISCREPANCY route): the subject is always the authenticated employee; no permission grant is needed or honoured for others. */
    @Transactional
    public IssueView reportDiscrepancy(Authentication authentication, DiscrepancyRequest request) {
        Long actorId = access.requireActor(authentication);
        assertNoSensitiveIdentifiers(request.description());
        PimsFieldGovernanceCatalogue.FieldRule rule = PimsFieldGovernanceCatalogue.find(request.fieldCode())
                .orElseThrow(() -> new BusinessRuleViolationException("Unknown field for a discrepancy report."));
        if (!PimsFieldGovernanceCatalogue.discrepancyAllowed(rule)) {
            throw new BusinessRuleViolationException("This field can be changed directly by you; a discrepancy report is not required.");
        }
        PimsVerificationIssue issue = issues.save(new PimsVerificationIssue(employee(actorId), rule.domain(), PimsIssueSource.EMPLOYEE_DISCREPANCY, rule.fieldCode(), request.description().trim(), employee(actorId)));
        return issueView(issue);
    }

    public List<IssueView> myDiscrepancies(Authentication authentication) {
        Long actorId = access.requireActor(authentication);
        return issues.findByEmployee_IdOrderByRaisedAtDesc(actorId).stream().filter(i -> i.getSource() == PimsIssueSource.EMPLOYEE_DISCREPANCY).map(PimsDataVerificationService::issueView).toList();
    }

    // ---- configuration (governance-sensitive) ------------------------------------------------------------------------

    @Transactional
    public DomainConfigView updateConfiguration(Authentication authentication, PimsVerificationDomain domain, DomainConfigRequest request) {
        access.requireAllJci(authentication, PimsVerificationAccess.CONFIG);
        Long actorId = access.requireActor(authentication);
        PimsVerificationDomainConfig config = config(domain);
        if (!Objects.equals(config.getVersion(), request.expectedVersion())) {
            throw new ConcurrencyConflictException("The domain configuration has changed; refresh before saving.");
        }
        config.update(request.active(), request.evidenceRequired(), request.distinctVerifierRequired(), employee(actorId));
        PimsVerificationDomainConfig saved = configs.saveAndFlush(config);
        return new DomainConfigView(saved.getDomain(), saved.getDomain().label(), saved.isActive(), saved.isEvidenceRequired(), saved.isDistinctVerifierRequired(), saved.getVersion());
    }

    // ---- internals ---------------------------------------------------------------------------------------------------

    private PimsDomainVerification editableRow(Long employeeId, PimsVerificationDomain domain, Long expectedVersion) {
        PimsDomainVerification row = verifications.findByEmployee_IdAndDomain(employeeId, domain)
                .orElseThrow(() -> new BusinessRuleViolationException("Take-on has not been started for the " + domain.label() + " domain."));
        if (row.isLocked()) {
            throw new VerifiedDomainLockedException("The " + domain.label() + " baseline is already verified and permanently locked.");
        }
        if (!Objects.equals(row.getVersion(), expectedVersion)) {
            staleConflict(employeeId, domain.name(), row.getVersion(), expectedVersion);
        }
        return row;
    }

    private void staleConflict(Long employeeId, String target, Long currentVersion, Long suppliedVersion) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("target", target); details.put("currentVersion", currentVersion); details.put("suppliedVersion", suppliedVersion);
        audit.record(employeeId, PimsVerificationAuditService.STALE_CONFLICT, details);
        throw new ConcurrencyConflictException("This verification record has been changed by another user; refresh before continuing.");
    }

    private DomainView domainView(Authentication authentication, Long actorId, Employee employee, PimsVerificationDomain domain, List<PimsVerificationIssue> allIssues) {
        Optional<PimsDomainVerification> row = verifications.findByEmployee_IdAndDomain(employee.getId(), domain);
        PimsVerificationDomainConfig config = config(domain);
        PimsVerificationState state = row.map(PimsDomainVerification::getState).orElse(PimsVerificationState.PENDING);
        int openIssues = (int) allIssues.stream().filter(i -> i.getDomain() == domain && i.getStatus() == PimsIssueStatus.OPEN).count();
        List<EvidenceView> evidence = row.map(r -> evidenceLinks.findByVerification_IdAndUnlinkedAtIsNull(r.getId()).stream()
                .map(l -> new EvidenceView(l.getId(), l.getDocument().getId(), String.valueOf(l.getDocument().getDocumentCategory()), l.getDocument().getDocumentTitle(),
                        String.valueOf(l.getDocument().getVerificationStatus()), l.getDocument().getSupersededAt() == null, l.getLinkedAt(), l.getLinkedBy().getId())).toList()).orElse(List.of());
        List<ReadinessIssue> readiness = state == PimsVerificationState.VERIFIED_LOCKED ? List.of() : readiness(employee, domain, row.orElse(null), config, null, allIssues);
        boolean inProgress = state == PimsVerificationState.IN_PROGRESS;
        boolean canPrepare = access.can(authentication, PimsVerificationAccess.PREPARE, employee.getId());
        boolean canVerify = inProgress && access.can(authentication, PimsVerificationAccess.LOCK, employee.getId())
                && readiness(employee, domain, row.orElse(null), config, actorId, allIssues).isEmpty();
        List<GovernedFieldView> governed = PimsFieldGovernanceCatalogue.all().stream().filter(r -> r.domain() == domain)
                .map(r -> new GovernedFieldView(r.fieldCode(), r.domain(), r.label(), r.route(), r.implemented(), r.serviceSignificant(), r.owner())).toList();
        return new DomainView(domain, domain.label(), state, row.map(PimsDomainVerification::getVersion).orElse(null), row.map(PimsDomainVerification::isNilDeclared).orElse(false),
                row.map(PimsDomainVerification::getDraftRemarks).orElse(null), row.map(PimsDomainVerification::getStartedAt).orElse(null),
                row.map(r -> r.getStartedBy().getId()).orElse(null), row.map(PimsDomainVerification::getLastActivityAt).orElse(null),
                row.map(r -> r.getLastActivityBy() == null ? null : r.getLastActivityBy().getId()).orElse(null), row.map(PimsDomainVerification::getVerifiedAt).orElse(null),
                row.map(r -> r.getVerifiedBy() == null ? null : r.getVerifiedBy().getId()).orElse(null), row.map(PimsDomainVerification::getVerificationRemarks).orElse(null),
                values(employee, domain), recordCount(employee, domain), openIssues, config.isEvidenceRequired(), evidence, readiness,
                state == PimsVerificationState.PENDING && config.isActive() && canPrepare, inProgress && canPrepare, canVerify, governed);
    }

    /** Backend-authoritative eligibility. verifierId == null evaluates the data-only blockers (used for display); non-null adds verifier-specific rules. */
    List<ReadinessIssue> readiness(Employee employee, PimsVerificationDomain domain, PimsDomainVerification row, PimsVerificationDomainConfig config, Long verifierId, List<PimsVerificationIssue> allIssues) {
        List<ReadinessIssue> out = new ArrayList<>();
        if (!config.isActive()) {
            out.add(new ReadinessIssue("DOMAIN_INACTIVE", "This domain is not active for verification."));
        }
        long open = allIssues.stream().filter(i -> i.getDomain() == domain && i.getStatus() == PimsIssueStatus.OPEN).count();
        if (open > 0) {
            out.add(new ReadinessIssue("OPEN_EXCEPTIONS", open + " open exception(s)/discrepancy report(s) must be resolved first."));
        }
        int records = recordCount(employee, domain);
        switch (domain) {
            case PERSONAL_BIODATA -> {
                if (blank(employee.getFirstName())) out.add(new ReadinessIssue("MISSING_NAME", "Employee first name is missing (middle and last names are optional).")); // V146: only the first name is mandatory
                if (employee.getDateOfBirth() == null) out.add(new ReadinessIssue("MISSING_DATE_OF_BIRTH", "Date of birth is missing."));
                if (employee.getGender() == null) out.add(new ReadinessIssue("MISSING_GENDER", "Gender is missing."));
            }
            case SERVICE_POSTING -> {
                if (employee.getDepartment() == null) out.add(new ReadinessIssue("MISSING_DEPARTMENT", "Department is missing."));
                if (employee.getDesignation() == null) out.add(new ReadinessIssue("MISSING_DESIGNATION", "Designation is missing."));
                if (employee.getRegionalOffice() == null) out.add(new ReadinessIssue("MISSING_OFFICE", "Office is unresolved."));
                if (employee.getDateOfJoining() == null) out.add(new ReadinessIssue("MISSING_JOINING_DATE", "Date of joining is missing."));
            }
            default -> {
                boolean nil = row != null && row.isNilDeclared();
                if (records == 0 && !nil) out.add(new ReadinessIssue("NO_RECORDS_OR_NIL", "No records exist; either take the records on or declare the domain NIL."));
                if (records > 0 && nil) out.add(new ReadinessIssue("NIL_CONTRADICTS_RECORDS", "The domain is declared NIL but records exist."));
            }
        }
        if (hasPendingGovernedRequest(employee.getId(), domain)) {
            out.add(new ReadinessIssue("PENDING_CHANGE_REQUEST", "A governed change request is pending for this domain; decide it before verification."));
        }
        if (config.isEvidenceRequired() && (row == null || evidenceLinks.findByVerification_IdAndUnlinkedAtIsNull(row.getId()).isEmpty())) {
            out.add(new ReadinessIssue("EVIDENCE_REQUIRED", "At least one linked e-Personal File evidence document is required."));
        }
        if (verifierId != null) {
            if (verifierId.equals(employee.getId())) {
                out.add(new ReadinessIssue("SELF_VERIFICATION", "An employee cannot verify their own data."));
            }
            if (config.isDistinctVerifierRequired() && row != null
                    && (verifierId.equals(row.getStartedBy().getId()) || (row.getLastActivityBy() != null && verifierId.equals(row.getLastActivityBy().getId())))) {
                out.add(new ReadinessIssue("DISTINCT_VERIFIER_REQUIRED", "The verifier must differ from the person who prepared this take-on."));
            }
        }
        return out;
    }

    private boolean hasPendingGovernedRequest(Long employeeId, PimsVerificationDomain domain) {
        return switch (domain) {
            case ADDRESS -> permanentAddressRequests.existsByEmployee_IdAndStatus(employeeId, PersonnelChangeRequestStatus.PENDING);
            case BANK -> bankAccounts.existsByEmployeeIdAndStatus(employeeId, BankAccountStatus.PENDING_VERIFICATION);
            case FAMILY_NOMINEE -> familyRequests.existsByEmployee_IdAndStatus(employeeId, PersonnelChangeRequestStatus.PENDING);
            case PERSONAL_BIODATA -> Arrays.stream(PersonalParticularType.values())
                    .anyMatch(t -> particularRequests.existsByEmployee_IdAndParticularTypeAndStatus(employeeId, t, PersonalParticularsChangeRequestStatus.PENDING));
            default -> false;
        };
    }

    int recordCount(Employee employee, PimsVerificationDomain domain) {
        Long id = employee.getId();
        return switch (domain) {
            case PERSONAL_BIODATA, SERVICE_POSTING -> 1;
            case ADDRESS -> addresses.findByEmployeeId(id).size();
            case SOCIAL_STATUTORY -> socialProfiles.findByEmployeeId(id).isPresent() ? 1 : 0;
            case BANK -> (int) bankAccounts.findByEmployeeIdOrderByEffectiveFromDesc(id).stream().filter(b -> b.getStatus() == BankAccountStatus.ACTIVE).count();
            case QUALIFICATION -> qualifications.findByEmployeeIdOrderByPassingYearDesc(id).size();
            case PAST_SERVICE -> pastServices.findByEmployeeIdOrderByFromDateDesc(id).size();
            case FAMILY_NOMINEE -> (familyDetails.findByEmployeeId(id).isPresent() ? 1 : 0) + dependents.findByEmployeeId(id).size() + nominees.findByEmployeeId(id).size();
        };
    }

    /** Display values for the verification screen. Identity/financial numbers are masked; Aadhaar is never exposed. */
    Map<String, String> values(Employee e, PimsVerificationDomain domain) {
        Map<String, String> v = new LinkedHashMap<>();
        Long id = e.getId();
        switch (domain) {
            case PERSONAL_BIODATA -> {
                v.put("Name", e.getFullName()); v.put("Date of birth", str(e.getDateOfBirth())); v.put("Gender", str(e.getGender()));
                v.put("Marital status", str(e.getMaritalStatus())); v.put("Religion", e.getReligion() == null ? "—" : e.getReligion().getLabel());
                v.put("National minority (derived)", e.getReligion() == null ? "NOT_DETERMINABLE" : str(e.getReligion().getMinorityClassification()));
                v.put("Mother language", e.getMotherLanguage() == null ? "—" : e.getMotherLanguage().getLabel());
                v.put("Height", e.getHeightFeet() == null ? "—" : e.getHeightFeet() + " ft " + (e.getHeightInches() == null ? 0 : e.getHeightInches()) + " in");
                v.put("Service Book number", str(e.getServiceBookNumber())); v.put("PAN", mask(e.getPanNumber()));
            }
            case ADDRESS -> addresses.findByEmployeeId(id).forEach(a -> v.put(a.getAddressType() + " address",
                    String.join(", ", nz(a.getCity()), nz(a.getDistrict()), nz(a.getState())) + " - " + nz(a.getPinCode())));
            case SOCIAL_STATUTORY -> socialProfiles.findByEmployeeId(id).ifPresent(s -> {
                v.put("Social category", str(s.getSocialCategory())); v.put("PwBD", String.valueOf(s.isPwbd()));
                v.put("Ex-serviceman", String.valueOf(s.isExServiceman())); v.put("EWS", String.valueOf(s.isEws()));
            });
            case BANK -> bankAccounts.findByEmployeeIdOrderByEffectiveFromDesc(id).forEach(b -> v.put("Account " + b.getId() + " (" + b.getStatus() + ")",
                    nz(b.getBankName()) + " · " + nz(b.getBankIfsc()) + " · " + mask(b.getBankAccountNumber())));
            case QUALIFICATION -> qualifications.findByEmployeeIdOrderByPassingYearDesc(id).forEach(q -> v.put("Qualification " + q.getId(),
                    str(q.getQualificationLevel()) + " · " + nz(q.getDegreeTitle()) + " · " + nz(q.getBoardUniversity()) + " · " + str(q.getPassingYear())));
            case PAST_SERVICE -> pastServices.findByEmployeeIdOrderByFromDateDesc(id).forEach(p -> v.put("Past service " + p.getId(),
                    nz(p.getOrganizationName()) + " · " + str(p.getFromDate()) + " to " + str(p.getToDate())));
            case FAMILY_NOMINEE -> {
                familyDetails.findByEmployeeId(id).ifPresent(f -> v.put("Family details", "on record"));
                v.put("Family members", String.valueOf(dependents.findByEmployeeId(id).size()));
                v.put("Nominees", String.valueOf(nominees.findByEmployeeId(id).size()));
            }
            case SERVICE_POSTING -> {
                v.put("Department", e.getDepartment() == null ? "—" : e.getDepartment().getName());
                v.put("Designation", e.getDesignation() == null ? "—" : e.getDesignation().getTitle());
                v.put("Office", e.getRegionalOffice() == null ? "—" : e.getRegionalOffice().getName());
                v.put("Date of joining", str(e.getDateOfJoining())); v.put("Employment status", str(e.getStatus()));
            }
        }
        return v;
    }

    static void assertNoSensitiveIdentifiers(String text) {
        if (text != null && (AADHAAR_LIKE.matcher(text).find() || PAN_LIKE.matcher(text).find())) {
            throw new BusinessRuleViolationException("Do not enter identity numbers (Aadhaar/PAN) in free text; describe the discrepancy without them.");
        }
    }

    private String validFieldCode(String fieldCode, PimsVerificationDomain domain) {
        if (blank(fieldCode)) {
            return null;
        }
        PimsFieldGovernanceCatalogue.FieldRule rule = PimsFieldGovernanceCatalogue.find(fieldCode.trim())
                .orElseThrow(() -> new BusinessRuleViolationException("Unknown field code."));
        if (rule.domain() != domain) {
            throw new BusinessRuleViolationException("The field does not belong to this domain.");
        }
        return rule.fieldCode();
    }

    private PimsVerificationDomainConfig config(PimsVerificationDomain domain) {
        return configs.findById(domain).orElseThrow(() -> new MasterDataNotFoundException("Verification domain configuration", (long) domain.ordinal()));
    }

    private Employee employee(Long id) {
        return employees.findById(id).orElseThrow(() -> new EmployeeNotFoundException(id));
    }

    static IssueView issueView(PimsVerificationIssue i) {
        return new IssueView(i.getId(), i.getEmployee().getId(), i.getDomain(), i.getSource(), i.getFieldCode(), i.getDescription(), i.getStatus(), i.getRaisedBy().getId(),
                i.getRaisedAt(), i.getResolvedBy() == null ? null : i.getResolvedBy().getId(), i.getResolvedAt(), i.getResolutionRemarks(), i.getVersion());
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }
    private static String trim(String s) { return s == null || s.isBlank() ? null : s.trim(); }
    private static String nz(String s) { return s == null ? "" : s; }
    private static String str(Object o) { return o == null ? "—" : String.valueOf(o); }
    private static String mask(String s) { return blank(s) ? "—" : (s.length() <= 4 ? "****" : "*".repeat(s.length() - 4) + s.substring(s.length() - 4)); }
}
