package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveBalanceReconciliation;
import in.gov.jci.hrms.entity.LeaveReconciliationAuditEvent;
import in.gov.jci.hrms.entity.LeaveReconciliationStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveBalanceReconciliationRepository;
import in.gov.jci.hrms.repository.LeaveReconciliationAuditRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeaveReconciliationBulkImportService;
import in.gov.jci.hrms.service.LeaveReconciliationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Historical Leave balance take-on: maker prepares / imports, an independent checker certifies, HR admin activates. Every endpoint needs a DB-backed permission AND the caller's
 * scope must cover the target employee. Employees are shown by Employee Code only; entities are never serialised.
 */
@RestController
@RequestMapping("/api/leave-reconciliation")
public class LeaveReconciliationAdminController {
    static final String VIEW = "LEAVE_RECONCILIATION_VIEW", PREPARE = "LEAVE_RECONCILIATION_PREPARE", VERIFY = "LEAVE_RECONCILIATION_VERIFY", ACTIVATE = "LEAVE_RECONCILIATION_ACTIVATE";

    private final LeaveReconciliationService service;
    private final LeaveReconciliationBulkImportService bulk;
    private final LeaveBalanceReconciliationRepository repo;
    private final LeaveReconciliationAuditRepository auditRepo;
    private final RbacSecurity rbac;
    private final EmployeeRepository employees;

    public LeaveReconciliationAdminController(LeaveReconciliationService service, LeaveReconciliationBulkImportService bulk, LeaveBalanceReconciliationRepository repo,
                                              LeaveReconciliationAuditRepository auditRepo, RbacSecurity rbac, EmployeeRepository employees) {
        this.service = service; this.bulk = bulk; this.repo = repo; this.auditRepo = auditRepo; this.rbac = rbac; this.employees = employees;
    }

    public record CertifyRequest(@NotNull(message = "Certified opening balance is required") BigDecimal certifiedValue,
                                 @NotNull(message = "Take-on-as-of date is required") LocalDate takeOnAsOfDate,
                                 @NotBlank(message = "Evidence reference is required") String evidenceReference) { }

    public record ReturnRequest(@NotBlank(message = "A reason is required") String reason) { }

    /** openingBalance == null means UNKNOWN (never zero); variance is only computed when both the certified/proposed value and the legacy value are known. */
    public record ReconciliationResponse(Long id, String employeeCode, String employeeName, String leaveType, Integer balanceYear, String status, BigDecimal openingBalance, boolean unknown,
                                         BigDecimal legacyOrdinaryAvailable, BigDecimal ledgerDerivedBalance, BigDecimal variance, String sourceType, String sourceReference, String sourcePeriod,
                                         String sourceDocumentRef, LocalDate takeOnAsOfDate, String evidenceReference, String preparedBy, Instant preparedAt, Instant importedAt,
                                         String certifiedBy, Instant certifiedAt, String activatedBy, Instant activatedAt, Long openingLedgerEntryId) { }

    public record AuditResponse(String action, String previousStatus, String newStatus, String actor, Instant actionAt, BigDecimal certifiedValue, LocalDate takeOnAsOfDate, String reason) { }

    // ---- lists / reports (scope-filtered) ------------------------------------------------------------------------------------------------------

    @GetMapping("/report/unreconciled")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<ReconciliationResponse> unreconciled(Authentication a) {
        return visible(repo.findByStatusIn(Set.of(LeaveReconciliationStatus.LEGACY, LeaveReconciliationStatus.RECONCILIATION_REQUIRED)), a);
    }

    @GetMapping("/awaiting-verification")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<ReconciliationResponse> awaitingVerification(Authentication a) {
        return visible(repo.findByStatusIn(Set.of(LeaveReconciliationStatus.RECONCILIATION_REQUIRED)), a);
    }

    @GetMapping({"/awaiting-activation", "/report/verified-not-activated"})
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<ReconciliationResponse> awaitingActivation(Authentication a) {
        return visible(repo.findByStatusIn(Set.of(LeaveReconciliationStatus.VERIFIED)), a);
    }

    @GetMapping("/report/activated")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<ReconciliationResponse> activated(Authentication a) {
        return visible(repo.findByStatusIn(Set.of(LeaveReconciliationStatus.UNIFIED_ACTIVE)), a);
    }

    @GetMapping("/report/unknown-el-hpl")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<ReconciliationResponse> unknownElHpl(Authentication a) {
        return visible(repo.findUnknownStatutoryBalances(), a);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public ReconciliationResponse view(@PathVariable Long id, Authentication a) {
        return toResponse(authorised(id, VIEW, a));
    }

    @GetMapping("/{id}/audit")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VIEW')")
    @Transactional(readOnly = true)
    public List<AuditResponse> audit(@PathVariable Long id, Authentication a) {
        authorised(id, VIEW, a);
        return auditRepo.findByReconciliationIdOrderByIdAsc(id).stream().map(e -> new AuditResponse(e.getAction(), e.getPreviousStatus(), e.getNewStatus(), code(e.getActorEmployeeId()),
                e.getActionAt(), e.getCertifiedValue(), e.getTakeOnAsOfDate(), e.getReason())).toList();
    }

    // ---- governed transitions -----------------------------------------------------------------------------------------------------------------

    @PostMapping("/{id}/prepare")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_PREPARE')")
    @Transactional
    public ReconciliationResponse prepare(@PathVariable Long id, Authentication a) {
        authorised(id, PREPARE, a);
        return toResponse(service.prepare(id, SecurityUtils.currentEmployeeId(a)));
    }

    @PostMapping("/{id}/verify")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VERIFY')")
    @Transactional
    public ReconciliationResponse verify(@PathVariable Long id, @Valid @RequestBody CertifyRequest request, Authentication a) {
        authorised(id, VERIFY, a);
        return toResponse(service.certify(id, request.certifiedValue(), SecurityUtils.currentEmployeeId(a), request.takeOnAsOfDate(), request.evidenceReference()));
    }

    @PostMapping("/{id}/return")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_VERIFY')")
    @Transactional
    public ReconciliationResponse returnForCorrection(@PathVariable Long id, @Valid @RequestBody ReturnRequest request, Authentication a) {
        authorised(id, VERIFY, a);
        return toResponse(service.returnForCorrection(id, SecurityUtils.currentEmployeeId(a), request.reason()));
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_ACTIVATE')")
    @Transactional
    public ReconciliationResponse activate(@PathVariable Long id, Authentication a) {
        authorised(id, ACTIVATE, a);
        return toResponse(service.activate(id, SecurityUtils.currentEmployeeId(a)));
    }

    // ---- bulk (maker) - deliberately NOT @Transactional: each row commits on its own -----------------------------------------------------------------

    @PostMapping("/bulk/preview")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_PREPARE')")
    public LeaveReconciliationBulkImportService.ImportResult previewBulkImport(@RequestBody List<LeaveReconciliationBulkImportService.ImportRow> rows, Authentication a) {
        return bulk.preview(rows, inScope(PREPARE, a));
    }

    @PostMapping("/bulk/import")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_RECONCILIATION_PREPARE')")
    public LeaveReconciliationBulkImportService.ImportResult importBulk(@RequestBody List<LeaveReconciliationBulkImportService.ImportRow> rows, Authentication a) {
        return bulk.importBalances(rows, SecurityUtils.currentEmployeeId(a), inScope(PREPARE, a));
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------------------------------

    private java.util.function.Predicate<Employee> inScope(String permission, Authentication a) {
        return e -> rbac.hasPermissionInScope(a, permission, e.getId());
    }

    private LeaveBalanceReconciliation authorised(Long id, String permission, Authentication a) {
        LeaveBalanceReconciliation r = repo.findById(id).orElseThrow(() -> new BusinessRuleViolationException("Reconciliation record not found"));
        if (!rbac.hasPermissionInScope(a, permission, r.getEmployee().getId())) throw new AccessDeniedException("Outside your authorised scope");
        return r;
    }

    private List<ReconciliationResponse> visible(List<LeaveBalanceReconciliation> rows, Authentication a) {
        return rows.stream().filter(r -> rbac.hasPermissionInScope(a, VIEW, r.getEmployee().getId())).map(this::toResponse).toList();
    }

    private String code(Long employeeId) { return employeeId == null ? null : employees.findById(employeeId).map(Employee::getEmployeeCode).orElse(null); }

    private static String codeOf(Employee e) { return e == null ? null : e.getEmployeeCode(); }

    private ReconciliationResponse toResponse(LeaveBalanceReconciliation r) {
        BigDecimal opening = r.getProposedOpeningBalance(), legacy = r.getLegacyOrdinaryAvailable();
        Employee e = r.getEmployee();
        return new ReconciliationResponse(r.getId(), e.getEmployeeCode(), e.firstAndLastName(), r.getLeaveType().getCode(), r.getBalanceYear(), r.getStatus().name(), opening, opening == null,
                legacy, r.getLedgerDerivedBalance(), opening != null && legacy != null ? opening.subtract(legacy) : null, r.getSourceType(), r.getSourceReference(), r.getSourcePeriod(),
                r.getSourceDocumentRef(), r.getTakeOnAsOfDate(), r.getEvidenceReference(), codeOf(r.getPreparedBy()), r.getPreparedAt(), r.getImportedAt(), codeOf(r.getVerifiedBy()), r.getCertifiedAt(),
                codeOf(r.getActivatedBy()), r.getActivatedAt(), r.getOpeningLedgerEntry() == null ? null : r.getOpeningLedgerEntry().getId());
    }
}
