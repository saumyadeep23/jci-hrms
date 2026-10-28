package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BankAccountChangeRequestSubmission;
import in.gov.jci.hrms.dto.BankAccountChangeRequestSummaryResponse;
import in.gov.jci.hrms.dto.EmployeeBankAccountRequest;
import in.gov.jci.hrms.dto.EmployeeBankAccountResponse;
import in.gov.jci.hrms.entity.BankAccountStatus;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeBankAccount;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.ConcurrencyConflictException;
import in.gov.jci.hrms.exception.DuplicatePendingChangeRequestException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeBankAccountRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * PIMS Phase 2B-2 - closes a confirmed pre-existing control defect: an
 * employee could change their own salary-disbursement bank account via ESS
 * ({@code addAccount}, isSelf-gated) with the row taking effect immediately
 * (ACTIVE/primary-disbursal) and zero HR review, because
 * employee_bank_accounts' own PENDING_VERIFICATION/REJECTED lifecycle
 * (schema-present since V30) was never wired to any code path.
 *
 * <h2>The fix</h2>
 * {@link #addAccount} (HR-direct, unchanged behaviour) still inserts
 * ACTIVE/primary=true immediately - HR retains that authority (e.g. at
 * onboarding, via EmployeeOnboardingService). {@link #submitChangeRequest}
 * (the new ESS path) inserts PENDING_VERIFICATION/primary=false instead -
 * {@code fn_sync_employee_bank_change}'s own {@code IF NEW.status = 'ACTIVE'
 * AND NEW.is_primary_disbursal = true} guard means that insert never
 * archives the old account or denormalizes into {@code employees.bank_*},
 * so Payroll ({@code PayrollReportingService}/{@code TerminalSettlementService},
 * both querying {@code findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(..., ACTIVE)})
 * keeps reading the old, still-ACTIVE account until {@link #approve} performs
 * the actual status/primary UPDATE that fires the trigger.
 *
 * <h2>Maker/checker (Spec Section 13)</h2>
 * {@link #scrutinize} (HR_MAKER_PERS, via {@code PERSONNEL_CHANGE_PREPARE})
 * is optional metadata, not a required state transition - {@link #approve}/
 * {@link #reject} (HR_ADMIN_PERS, via {@code PERSONNEL_CHANGE_APPROVE}) can
 * act on a PENDING_VERIFICATION row whether or not it was scrutinized first.
 * When it WAS scrutinized, the approving/rejecting actor must differ from
 * the scrutinizing one (same persisted-actor-comparison pattern as
 * {@code CpfLoanApplicationService.requireDifferentFromApplicant} -
 * docs/security/MAKER_CHECKER_IMPLEMENTATION.md) - a single person cannot
 * both scrutinize and approve/reject the same request.
 */
@Service
@Transactional(readOnly = true)
public class EmployeeBankAccountService {

    private final EmployeeBankAccountRepository bankAccountRepository;
    private final EmployeeRepository employeeRepository;
    private final IfscLookupService ifscLookupService;

    public EmployeeBankAccountService(EmployeeBankAccountRepository bankAccountRepository, EmployeeRepository employeeRepository, IfscLookupService ifscLookupService) {
        this.bankAccountRepository = bankAccountRepository;
        this.employeeRepository = employeeRepository;
        this.ifscLookupService = ifscLookupService;
    }

    public List<EmployeeBankAccountResponse> listByEmployee(Long employeeId) {
        resolveEmployee(employeeId);
        return bankAccountRepository.findByEmployeeIdOrderByEffectiveFromDesc(employeeId).stream()
                .map(EmployeeBankAccountResponse::from)
                .toList();
    }

    /** HR-direct creation - unchanged behaviour, always ACTIVE/primary immediately. No longer reachable by an employee for themselves - see the controller's @PreAuthorize (isSelf removed). */
    @Transactional
    public EmployeeBankAccountResponse addAccount(Long employeeId, EmployeeBankAccountRequest request) {
        archiveCurrentActiveAccount(employeeId);
        EmployeeBankAccount account = new EmployeeBankAccount(
                resolveEmployee(employeeId), request.bankName(), request.bankBranch(),
                request.bankAccountNumber(), request.bankIfsc());
        account.setCancelledChequeS3Key(request.cancelledChequeS3Key());
        return EmployeeBankAccountResponse.from(bankAccountRepository.saveAndFlush(account));
    }

    // ---------------------------------------------------------------------------------------------- ESS self-service

    /** BANK03/BANK04/BANK05: creates a PENDING_VERIFICATION, non-primary row - never authoritative for Payroll until approved. BANK13: at most one PENDING_VERIFICATION request per employee (backstopped by V129's ux_bank_account_pending_per_employee). */
    @Transactional
    public EmployeeBankAccountResponse submitChangeRequest(Long employeeId, BankAccountChangeRequestSubmission submission) {
        Employee employee = resolveEmployee(employeeId);
        if (bankAccountRepository.existsByEmployeeIdAndStatus(employeeId, BankAccountStatus.PENDING_VERIFICATION)) {
            throw new DuplicatePendingChangeRequestException(
                    "A pending bank account change request already exists for this employee - it must be resolved before another can be submitted.");
        }
        var bank = ifscLookupService.lookup(submission.bankIfsc());
        if (!bank.found() || bank.bankName() == null || bank.bankName().isBlank()
                || bank.branch() == null || bank.branch().isBlank()) {
            throw new BusinessRuleViolationException("IFSC could not be verified. Check the code or retry when the lookup service is available.");
        }
        EmployeeBankAccount account = new EmployeeBankAccount(
                employee, bank.bankName(), bank.branch(), submission.bankAccountNumber(), submission.bankIfsc());
        account.setCancelledChequeS3Key(submission.cancelledChequeS3Key());
        account.setReason(submission.reason());
        account.setRequestedBy(employee);
        account.setStatus(BankAccountStatus.PENDING_VERIFICATION);
        account.setPrimaryDisbursal(false);
        return EmployeeBankAccountResponse.from(bankAccountRepository.saveAndFlush(account));
    }

    // ---------------------------------------------------------------------------------------------- HR review

    public Page<BankAccountChangeRequestSummaryResponse> search(BankAccountStatus status, Long employeeId, Pageable pageable) {
        return bankAccountRepository.search(status, employeeId, pageable).map(BankAccountChangeRequestSummaryResponse::from);
    }

    public EmployeeBankAccountResponse getForReview(Long id) {
        return EmployeeBankAccountResponse.from(findOrThrow(id));
    }

    /** Resolves the protected request's subject for controller-level DB-backed scope checks. */
    public Long requestEmployeeId(Long id) {
        return findOrThrow(id).getEmployee().getId();
    }

    /** Records scrutiny metadata only - never changes status, never applies the request (DIS28-equivalent: a maker action alone never mutates the authoritative account). */
    @Transactional
    public EmployeeBankAccountResponse scrutinize(Long id, String remarks, Long actingEmployeeId, Long expectedVersion) {
        EmployeeBankAccount account = findOrThrowWithVersionCheck(id, expectedVersion);
        requireStatus(account, BankAccountStatus.PENDING_VERIFICATION, "scrutinized");
        account.setScrutinizedBy(resolveActingEmployee(actingEmployeeId));
        account.setScrutinizedAt(Instant.now());
        account.setScrutinyRemarks(remarks);
        return EmployeeBankAccountResponse.from(account);
    }

    /**
     * BANK10: applies the account change exactly once. Archives whatever is
     * CURRENTLY ACTIVE/primary for this employee explicitly, in its own
     * flushed statement, before flipping this row to ACTIVE/primary=true -
     * see {@link #archiveCurrentActiveAccount}'s own javadoc for why this
     * can't be left to {@code fn_sync_employee_bank_change} (V30) alone.
     * effectiveFrom resets to the approval date, not the original
     * submission date.
     */
    @Transactional
    public EmployeeBankAccountResponse approve(Long id, String remarks, Long actingEmployeeId, Long expectedVersion) {
        EmployeeBankAccount account = findOrThrowWithVersionCheck(id, expectedVersion);
        requireStatus(account, BankAccountStatus.PENDING_VERIFICATION, "approved");
        requireDifferentFromScrutinizer(account, actingEmployeeId, "approve");
        archiveCurrentActiveAccount(account.getEmployee().getId());

        Employee actor = resolveActingEmployee(actingEmployeeId);
        account.setStatus(BankAccountStatus.ACTIVE);
        account.setPrimaryDisbursal(true);
        account.setEffectiveFrom(LocalDate.now());
        account.setVerifiedBy(actor != null ? actor.getFullName() : null);
        account.setVerifiedAt(Instant.now());
        if (remarks != null && !remarks.isBlank()) {
            account.setScrutinyRemarks(account.getScrutinyRemarks() == null ? remarks : account.getScrutinyRemarks() + " | Approval: " + remarks);
        }
        return EmployeeBankAccountResponse.from(bankAccountRepository.saveAndFlush(account));
    }

    /** BANK11: rejection never touches the authoritative disbursement account - only this row's own status/remarks. */
    @Transactional
    public EmployeeBankAccountResponse reject(Long id, String remarks, Long actingEmployeeId, Long expectedVersion) {
        EmployeeBankAccount account = findOrThrowWithVersionCheck(id, expectedVersion);
        requireStatus(account, BankAccountStatus.PENDING_VERIFICATION, "rejected");
        requireDifferentFromScrutinizer(account, actingEmployeeId, "reject");

        account.setStatus(BankAccountStatus.REJECTED);
        account.setRejectionRemarks(remarks);
        return EmployeeBankAccountResponse.from(account);
    }

    // ---------------------------------------------------------------------------------------------- Internals

    /**
     * Discovered while testing this phase's own fix: PostgreSQL checks a
     * plain (non-deferrable) unique index inline as each row is
     * inserted/updated, BEFORE the row's own {@code AFTER ... FOR EACH ROW}
     * trigger runs (regular, non-CONSTRAINT triggers fire at end-of-statement).
     * So flipping ONE row to ACTIVE/primary=true while another row for the
     * same employee is still ACTIVE/primary=true violates
     * {@code uq_idx_single_active_primary_bank} immediately - the trigger's
     * own archival UPDATE never gets a chance to run first. This is a
     * latent defect in {@code fn_sync_employee_bank_change} (V30) that
     * predates this phase and was never exercised by a test that adds/
     * activates a SECOND account for an employee who already has one -
     * worked around here in application code (explicit archive-then-
     * activate, two separate flushed statements) rather than by editing
     * the V30 trigger itself. A no-op if the employee has no current
     * ACTIVE/primary account (e.g. their very first one).
     */
    private void archiveCurrentActiveAccount(Long employeeId) {
        bankAccountRepository.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(employeeId, BankAccountStatus.ACTIVE)
                .ifPresent(previous -> {
                    previous.setStatus(BankAccountStatus.HISTORICAL);
                    previous.setPrimaryDisbursal(false);
                    previous.setEffectiveTo(LocalDate.now().minusDays(1));
                    bankAccountRepository.saveAndFlush(previous);
                });
    }

    private void requireDifferentFromScrutinizer(EmployeeBankAccount account, Long actingEmployeeId, String action) {
        if (account.getScrutinizedBy() != null && actingEmployeeId != null && account.getScrutinizedBy().getId().equals(actingEmployeeId)) {
            throw new AccessDeniedException("The employee who scrutinized this request cannot also " + action + " it - maker and checker must be different people.");
        }
    }

    private void requireStatus(EmployeeBankAccount account, BankAccountStatus required, String action) {
        if (account.getStatus() != required) {
            throw new BusinessRuleViolationException(
                    "This bank account request is " + account.getStatus() + " - only a " + required + " request can be " + action + ".");
        }
    }

    private EmployeeBankAccount findOrThrow(Long id) {
        return bankAccountRepository.findById(id).orElseThrow(() -> new MasterDataNotFoundException("Bank Account Request", id));
    }

    private EmployeeBankAccount findOrThrowWithVersionCheck(Long id, Long expectedVersion) {
        EmployeeBankAccount account = findOrThrow(id);
        if (expectedVersion != null && !expectedVersion.equals(account.getVersion())) {
            throw new ConcurrencyConflictException("This bank account request has been updated by another user. Please refresh.");
        }
        return account;
    }

    private Employee resolveActingEmployee(Long employeeId) {
        return employeeId == null ? null : employeeRepository.findById(employeeId).orElse(null);
    }

    private Employee resolveEmployee(Long employeeId) {
        return employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));
    }
}
