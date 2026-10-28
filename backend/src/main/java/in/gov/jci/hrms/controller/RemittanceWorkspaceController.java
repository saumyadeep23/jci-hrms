package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.repository.RemittanceActionRepository;
import in.gov.jci.hrms.repository.RemittanceBatchRepository;
import in.gov.jci.hrms.repository.RemittanceDuplicatePaymentExceptionRepository;
import in.gov.jci.hrms.repository.RemittanceItemAttemptRepository;
import in.gov.jci.hrms.repository.RemittanceItemInstructionRevisionRepository;
import in.gov.jci.hrms.repository.RemittanceItemRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.RemittanceEligibilityService;
import in.gov.jci.hrms.service.RemittancePostingService;
import in.gov.jci.hrms.service.RemittanceService;
import in.gov.jci.hrms.util.BankAccountMasking;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/**
 * Payments &amp; Remittance Workspace - the sole surface for preparing, authorizing, bank-submitting,
 * reconciling, and registering payment of salary (per employee), claim/leave supplementary bills,
 * and terminal-settlement beneficiary dues. See the approved plan at curious-cooking-ocean.md for the
 * full design. Replaces the single-step mutation endpoints retired from {@code PayrollBatchController}
 * (/disburse), {@code ClaimSupplementaryBillController} (/authorize|/pay|/fail|/reverse),
 * {@code SupplementaryDisbursementController} (same), and {@code TerminalSettlementController}
 * (/disburse|/reverse).
 */
@RestController
@RequestMapping("/api/v1/remittance")
public class RemittanceWorkspaceController {

    private static final String VIEW = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_VIEW + "')";
    private static final String PREPARE = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_PREPARE + "')";
    private static final String AUTHORIZE = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_AUTHORIZE + "')";
    private static final String BANK_SUBMIT = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_BANK_SUBMIT + "')";
    private static final String RECONCILE = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_RECONCILE + "')";
    private static final String REVERSE = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_REVERSE + "')";
    private static final String BANK_FILE_EXPORT = "@rbac.hasPermission(authentication, '" + RbacPermission.REMITTANCE_BANK_FILE_EXPORT + "')";

    private final RemittanceService service;
    private final RemittancePostingService postingService;
    private final RemittanceEligibilityService eligibilityService;
    private final RbacSecurity rbac;
    private final RegionalOfficeRepository regionalOffices;
    private final RemittanceBatchRepository batches;
    private final RemittanceItemRepository items;
    private final RemittanceItemInstructionRevisionRepository revisions;
    private final RemittanceItemAttemptRepository attempts;
    private final RemittanceActionRepository actions;
    private final RemittanceDuplicatePaymentExceptionRepository exceptions;

    public RemittanceWorkspaceController(RemittanceService service, RemittancePostingService postingService,
                                          RemittanceEligibilityService eligibilityService, RbacSecurity rbac,
                                          RegionalOfficeRepository regionalOffices, RemittanceBatchRepository batches,
                                          RemittanceItemRepository items, RemittanceItemInstructionRevisionRepository revisions,
                                          RemittanceItemAttemptRepository attempts, RemittanceActionRepository actions,
                                          RemittanceDuplicatePaymentExceptionRepository exceptions) {
        this.service = service;
        this.postingService = postingService;
        this.eligibilityService = eligibilityService;
        this.rbac = rbac;
        this.regionalOffices = regionalOffices;
        this.batches = batches;
        this.items = items;
        this.revisions = revisions;
        this.attempts = attempts;
        this.actions = actions;
        this.exceptions = exceptions;
    }

    // ---- requests/responses -----------------------------------------------------------------------

    public record CreateBatchRequest(Long officeId, @NotNull RemittancePaymentMethod paymentMethod) {}
    public record AddItemRequest(@NotBlank String sourceType, @NotNull Long sourceId) {}
    public record ReasonRequest(@NotBlank String reason) {}
    public record BankSubmissionRequest(String adviceReference) {}
    public record OutcomeRequest(@NotNull RemittanceOutcome outcome, String bankReferenceConfirmed, String evidenceReference, String reason) {}
    public record ResolveExceptionRequest(@NotNull RemittanceExceptionStatus resolution, @NotBlank String evidence) {}

    public record BatchResponse(Long id, String batchNo, Long officeId, String officeName, String paymentMethod, String status,
                                 Long makerEmployeeId, Long authorizerEmployeeId, String bankAdviceReference, BigDecimal totalAmount) {
        static BatchResponse of(RemittanceBatch b) {
            return new BatchResponse(b.getId(), b.getBatchNo(), b.getOffice() == null ? null : b.getOffice().getId(),
                    b.getOffice() == null ? null : b.getOffice().getName(), b.getPaymentMethod().name(), b.getStatus().name(),
                    b.getMaker().getId(), b.getAuthorizer() == null ? null : b.getAuthorizer().getId(),
                    b.getBankAdviceReference(), b.getTotalAmount());
        }
    }

    public record ItemResponse(Long id, Long batchId, String sourceType, Long sourceId, Long employeeId, String employeeCode,
                                String employeeName, BigDecimal amount, String status, boolean underInvestigation,
                                String postingStatus, String postingError, String beneficiaryName, String beneficiaryAccountNoMasked, String beneficiaryIfsc) {
        static ItemResponse of(RemittanceItem i, RemittanceItemInstructionRevision revision, boolean unmasked) {
            String accountNo = revision == null ? null
                    : unmasked ? revision.getBeneficiaryAccountNo() : BankAccountMasking.maskAccountNumber(revision.getBeneficiaryAccountNo());
            return new ItemResponse(i.getId(), i.getBatch().getId(), i.getSourceType(), i.getSourceId(),
                    i.getEmployee() == null ? null : i.getEmployee().getId(),
                    i.getEmployee() == null ? null : i.getEmployee().getEmployeeCode(),
                    i.getEmployee() == null ? null : i.getEmployee().getFullName(),
                    revision == null ? null : revision.getAmount(),
                    i.getStatus().name(), i.isUnderInvestigation(), i.getPostingStatus().name(),
                    i.getPostingError(), revision == null ? null : revision.getBeneficiaryName(), accountNo,
                    revision == null ? null : revision.getBeneficiaryIfsc());
        }
    }

    public record ExceptionResponse(Long id, Long itemId, Long batchId, String sourceType, Long sourceId, String status,
                                     String detectedAt, String resolutionEvidence) {
        static ExceptionResponse of(RemittanceDuplicatePaymentException e, RemittanceItem item) {
            return new ExceptionResponse(e.getId(), e.getItemId(), item == null ? null : item.getBatch().getId(),
                    e.getSourceType(), e.getSourceId(), e.getStatus().name(),
                    e.getDetectedAt() == null ? null : e.getDetectedAt().toString(), e.getResolutionEvidence());
        }
    }

    // ---- ready for payment / register ----------------------------------------------------------

    @GetMapping("/ready-for-payment")
    @PreAuthorize(VIEW)
    public List<RemittanceEligibilityService.ReadyItem> readyForPayment(Authentication authentication) {
        return eligibilityService.listReadyForPayment(rbac.resolveScopedAccess(authentication, RbacPermission.REMITTANCE_VIEW));
    }

    @GetMapping("/batches")
    @PreAuthorize(VIEW)
    public List<BatchResponse> listBatches(Authentication authentication) {
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.REMITTANCE_VIEW);
        List<RemittanceBatch> all = batches.findAll();
        return all.stream().filter(b -> inScope(access, b)).map(BatchResponse::of).toList();
    }

    @GetMapping("/batches/{batchId}/items")
    @PreAuthorize(VIEW)
    public List<ItemResponse> listItems(@PathVariable Long batchId, Authentication authentication) {
        RemittanceBatch batch = requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_VIEW);
        boolean unmasked = rbac.hasPermission(authentication, RbacPermission.REMITTANCE_BANK_DETAIL_UNMASK);
        return items.findByBatch_Id(batch.getId()).stream()
                .map(i -> ItemResponse.of(i, i.getCurrentRevisionId() == null ? null : revisions.findById(i.getCurrentRevisionId()).orElse(null), unmasked))
                .toList();
    }

    // ---- preparation ------------------------------------------------------------------------------

    @PostMapping("/batches")
    @PreAuthorize(PREPARE)
    public BatchResponse createBatch(@RequestBody CreateBatchRequest request, Authentication authentication) {
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.REMITTANCE_PREPARE);
        if (!(access instanceof ScopedAccess.AllJci)
                && !(access instanceof ScopedAccess.Offices scoped && request.officeId() != null
                && scoped.officeIds().contains(request.officeId()))) {
            throw new org.springframework.security.access.AccessDeniedException("Office outside remittance preparation scope");
        }
        RegionalOffice office = request.officeId() == null ? null
                : regionalOffices.findById(request.officeId()).orElseThrow(() -> rule("REGIONAL_OFFICE_NOT_FOUND"));
        if (office != null && !office.isActive()) throw rule("REGIONAL_OFFICE_INACTIVE");
        return BatchResponse.of(service.createDraftBatch(office, request.paymentMethod(), SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/batches/{batchId}/items")
    @PreAuthorize(PREPARE)
    public ItemResponse addItem(@PathVariable Long batchId, @RequestBody AddItemRequest request, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_PREPARE);
        RemittanceItem item = service.addItem(batchId, request.sourceType(), request.sourceId(), SecurityUtils.currentEmployeeId(authentication));
        return ItemResponse.of(item, revisions.findById(item.getCurrentRevisionId()).orElse(null), true);
    }

    @DeleteMapping("/items/{itemId}")
    @PreAuthorize(PREPARE)
    public void removeItem(@PathVariable Long itemId, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_PREPARE);
        service.removeItem(itemId, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/items/{itemId}/revise")
    @PreAuthorize(PREPARE)
    public ItemResponse reviseItem(@PathVariable Long itemId, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_PREPARE);
        RemittanceItem item = service.reviseItemInstruction(itemId, SecurityUtils.currentEmployeeId(authentication));
        return ItemResponse.of(item, revisions.findById(item.getCurrentRevisionId()).orElse(null), true);
    }

    @PostMapping("/batches/{batchId}/submit")
    @PreAuthorize(PREPARE)
    public BatchResponse submit(@PathVariable Long batchId, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_PREPARE);
        return BatchResponse.of(service.submitForAuthorization(batchId, SecurityUtils.currentEmployeeId(authentication)));
    }

    // ---- authorization ----------------------------------------------------------------------------

    @PostMapping("/batches/{batchId}/authorize")
    @PreAuthorize(AUTHORIZE)
    public BatchResponse authorize(@PathVariable Long batchId, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_AUTHORIZE);
        return BatchResponse.of(service.authorize(batchId, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/batches/{batchId}/return")
    @PreAuthorize(AUTHORIZE)
    public BatchResponse returnBatch(@PathVariable Long batchId, @RequestBody ReasonRequest request, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_AUTHORIZE);
        return BatchResponse.of(service.returnBatch(batchId, SecurityUtils.currentEmployeeId(authentication), request.reason()));
    }

    /** Recovery path when {@code recordBankSubmission} refuses on a material-field drift detected after authorization - see RemittanceService.returnAuthorizedBatch's own javadoc. */
    @PostMapping("/batches/{batchId}/return-authorized")
    @PreAuthorize(AUTHORIZE)
    public BatchResponse returnAuthorizedBatch(@PathVariable Long batchId, @RequestBody ReasonRequest request, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_AUTHORIZE);
        return BatchResponse.of(service.returnAuthorizedBatch(batchId, SecurityUtils.currentEmployeeId(authentication), request.reason()));
    }

    // ---- bank submission ---------------------------------------------------------------------------

    @PostMapping("/batches/{batchId}/bank-submission")
    @PreAuthorize(BANK_SUBMIT)
    public BatchResponse bankSubmission(@PathVariable Long batchId, @RequestBody BankSubmissionRequest request, Authentication authentication) {
        requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_BANK_SUBMIT);
        return BatchResponse.of(service.recordBankSubmission(batchId, request.adviceReference(), SecurityUtils.currentEmployeeId(authentication)));
    }

    /** The actionable, full-detail bank payment file - distinct permission + mandatory audit log entry, see RbacPermission's own comment. */
    @GetMapping("/batches/{batchId}/bank-file")
    @PreAuthorize(BANK_FILE_EXPORT)
    public List<ItemResponse> bankFile(@PathVariable Long batchId, Authentication authentication) {
        RemittanceBatch batch = requireBatchInScope(batchId, authentication, RbacPermission.REMITTANCE_BANK_FILE_EXPORT);
        Long actorId = SecurityUtils.currentEmployeeId(authentication);
        actions.save(new RemittanceAction(batch.getId(), null, "BANK_FILE_EXPORTED", service.actor(actorId),
                null, null, null, null, null));
        return items.findByBatch_Id(batch.getId()).stream()
                .map(i -> ItemResponse.of(i, i.getCurrentRevisionId() == null ? null : revisions.findById(i.getCurrentRevisionId()).orElse(null), true))
                .toList();
    }

    // ---- reconciliation -----------------------------------------------------------------------------

    /**
     * Records the outcome, then - only for a SUCCESS - triggers downstream posting as a SEPARATE
     * top-level call, never nested inside recordOutcome() itself: see RemittanceService's own javadoc
     * for why a posting failure must never be able to roll back the already-confirmed bank outcome.
     */
    @PostMapping("/items/{itemId}/outcome")
    @PreAuthorize(RECONCILE)
    public ItemResponse recordOutcome(@PathVariable Long itemId, @RequestBody OutcomeRequest request, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_RECONCILE);
        Long actorId = SecurityUtils.currentEmployeeId(authentication);
        RemittanceItem item = service.recordOutcome(itemId, request.outcome(), request.bankReferenceConfirmed(), request.evidenceReference(), request.reason(), actorId);
        if (item.getStatus() == RemittanceItemStatus.PAID) {
            item = postingService.triggerPosting(itemId, actorId);
        }
        return ItemResponse.of(item, revisions.findById(item.getCurrentRevisionId()).orElse(null), true);
    }

    @PostMapping("/items/{itemId}/resubmit")
    @PreAuthorize(RECONCILE)
    public ItemResponse resubmit(@PathVariable Long itemId, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_RECONCILE);
        RemittanceItem item = service.resubmit(itemId, SecurityUtils.currentEmployeeId(authentication));
        return ItemResponse.of(item, revisions.findById(item.getCurrentRevisionId()).orElse(null), true);
    }

    @PostMapping("/items/{itemId}/posting-retry")
    @PreAuthorize(RECONCILE)
    public ItemResponse retryPosting(@PathVariable Long itemId, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_RECONCILE);
        RemittanceItem item = postingService.triggerPosting(itemId, SecurityUtils.currentEmployeeId(authentication));
        return ItemResponse.of(item, revisions.findById(item.getCurrentRevisionId()).orElse(null), true);
    }

    @GetMapping("/exceptions")
    @PreAuthorize(RECONCILE)
    public List<ExceptionResponse> listExceptions(@RequestParam(defaultValue = "OPEN") RemittanceExceptionStatus status, Authentication authentication) {
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.REMITTANCE_RECONCILE);
        return exceptions.findByStatusOrderByDetectedAtDesc(status).stream()
                .map(e -> {
                    RemittanceItem item = items.findById(e.getItemId()).orElse(null);
                    return item != null && inScope(access, item.getBatch()) ? ExceptionResponse.of(e, item) : null;
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    @PostMapping("/exceptions/{exceptionId}/resolve")
    @PreAuthorize(REVERSE)
    public void resolveException(@PathVariable Long exceptionId, @RequestBody ResolveExceptionRequest request, Authentication authentication) {
        RemittanceDuplicatePaymentException exception = exceptions.findById(exceptionId)
                .orElseThrow(() -> rule("REMITTANCE_EXCEPTION_NOT_FOUND"));
        requireItemInScope(exception.getItemId(), authentication, RbacPermission.REMITTANCE_REVERSE);
        service.resolveDuplicateException(exceptionId, request.resolution(), SecurityUtils.currentEmployeeId(authentication), request.evidence());
    }

    @PostMapping("/items/{itemId}/release")
    @PreAuthorize(REVERSE)
    public void releaseAllocation(@PathVariable Long itemId, @RequestBody ReasonRequest request, Authentication authentication) {
        requireItemInScope(itemId, authentication, RbacPermission.REMITTANCE_REVERSE);
        service.releaseAllocation(itemId, SecurityUtils.currentEmployeeId(authentication), request.reason());
    }

    // ---- scope helpers -----------------------------------------------------------------------------

    private void requireItemInScope(Long itemId, Authentication authentication, String permission) {
        RemittanceItem item = items.findById(itemId).orElseThrow(() -> rule("REMITTANCE_ITEM_NOT_FOUND"));
        if (!inScope(rbac.resolveScopedAccess(authentication, permission), item.getBatch())) {
            throw new org.springframework.security.access.AccessDeniedException("Item outside remittance scope");
        }
    }

    private RemittanceBatch requireBatchInScope(Long batchId, Authentication authentication, String permission) {
        RemittanceBatch batch = batches.findById(batchId).orElseThrow(() -> rule("REMITTANCE_BATCH_NOT_FOUND"));
        ScopedAccess access = rbac.resolveScopedAccess(authentication, permission);
        if (!inScope(access, batch)) {
            throw new org.springframework.security.access.AccessDeniedException("Batch outside remittance scope");
        }
        return batch;
    }

    private boolean inScope(ScopedAccess access, RemittanceBatch batch) {
        if (access instanceof ScopedAccess.AllJci) {
            return true;
        }
        if (access instanceof ScopedAccess.Offices scoped) {
            return batch.getOffice() != null && scoped.officeIds().contains(batch.getOffice().getId());
        }
        return false;
    }

    private BusinessRuleViolationException rule(String code) {
        return new BusinessRuleViolationException(code);
    }
}
