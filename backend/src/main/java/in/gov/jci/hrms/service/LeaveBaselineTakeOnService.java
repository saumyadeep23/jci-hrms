package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BaselineTakeOnRequest;
import in.gov.jci.hrms.dto.BaselineTakeOnResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveBaselineInitialization;
import in.gov.jci.hrms.entity.LeaveBaselineStatus;
import in.gov.jci.hrms.entity.LeaveEntitlementBalance;
import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.entity.LeaveLedgerSource;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.exception.MasterDataConflictException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveBalanceRepository;
import in.gov.jci.hrms.repository.LeaveBaselineInitializationRepository;
import in.gov.jci.hrms.repository.LeaveEntitlementBalanceRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One-time HR opening-balance verification (PIMS ALMS Phase 2, Section 1).
 * EL has a single unified balance — the old encashable/enjoyable split is
 * abolished (ALMS_UNIFIED_EL_RECONCILIATION). For EL, the full opening balance
 * is seeded as the encashable amount so encashment queries see the whole pool.
 * For non-EL statutory types (HPL) and Leave Card types (CL, RH) a
 * leave_balances row is also seeded so the balance card can display them.
 */
@Service
@Transactional(readOnly = true)
public class LeaveBaselineTakeOnService {

    private static final BigDecimal EL_MAIN_ACCUMULATION_CAP = BigDecimal.valueOf(300);
    private static final BigDecimal EL_SEPARATE_ACCOUNT_MAXIMUM = BigDecimal.valueOf(15);

    private final LeaveBaselineInitializationRepository baselineRepository;
    private final LeaveEntitlementBalanceRepository entitlementBalanceRepository;
    private final LeaveBalanceRepository leaveBalanceRepository;
    private final LeaveLedgerEntryRepository leaveLedgerEntryRepository;
    private final EmployeeRepository employeeRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final EmployeeEmploymentCategoryRepository employmentCategoryRepository;
    private final UnifiedElReconciliationService unifiedElReconciliationService;

    @Autowired
    public LeaveBaselineTakeOnService(LeaveBaselineInitializationRepository baselineRepository,
                                       LeaveEntitlementBalanceRepository entitlementBalanceRepository,
                                       LeaveBalanceRepository leaveBalanceRepository,
                                       LeaveLedgerEntryRepository leaveLedgerEntryRepository,
                                       EmployeeRepository employeeRepository,
                                       LeaveTypeRepository leaveTypeRepository,
                                       EmployeeEmploymentCategoryRepository employmentCategoryRepository,
                                       UnifiedElReconciliationService unifiedElReconciliationService) {
        this.baselineRepository = baselineRepository;
        this.entitlementBalanceRepository = entitlementBalanceRepository;
        this.leaveBalanceRepository = leaveBalanceRepository;
        this.leaveLedgerEntryRepository = leaveLedgerEntryRepository;
        this.employeeRepository = employeeRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.employmentCategoryRepository = employmentCategoryRepository;
        this.unifiedElReconciliationService = unifiedElReconciliationService;
    }

    /** Compatibility constructor for focused legacy unit tests; application wiring uses the governed service constructor. */
    LeaveBaselineTakeOnService(LeaveBaselineInitializationRepository baselineRepository,
                               LeaveEntitlementBalanceRepository entitlementBalanceRepository,
                               LeaveBalanceRepository leaveBalanceRepository,
                               LeaveLedgerEntryRepository leaveLedgerEntryRepository,
                               EmployeeRepository employeeRepository,
                               LeaveTypeRepository leaveTypeRepository,
                               EmployeeEmploymentCategoryRepository employmentCategoryRepository) {
        this(baselineRepository, entitlementBalanceRepository, leaveBalanceRepository, leaveLedgerEntryRepository,
                employeeRepository, leaveTypeRepository, employmentCategoryRepository, null);
    }

    @Transactional
    /** Legacy service entry point retained for existing callers and tests: direct approval. */
    public BaselineTakeOnResponse takeOn(BaselineTakeOnRequest request) {
        return takeOn(request, "SYSTEM", false);
    }

    @Transactional
    public BaselineTakeOnResponse takeOn(BaselineTakeOnRequest request, String actorUsername, boolean requiresApproval) {
        Employee employee = employeeRepository.findById(request.employeeId())
                .orElseThrow(() -> new EmployeeNotFoundException(request.employeeId()));
        LeaveType leaveType = leaveTypeRepository.findById(request.leaveTypeId())
                .orElseThrow(() -> new MasterDataNotFoundException("Leave Type", request.leaveTypeId()));

        requireRegularEmployee(employee);
        validateAccumulationCap(leaveType, request.openingBalance());

        if (baselineRepository.findByEmployeeIdAndLeaveTypeIdAndAsOnDate(
                employee.getId(), leaveType.getId(), request.asOnDate()).isPresent()) {
            throw new MasterDataConflictException(
                    "A baseline already exists for employee " + employee.getId() + ", leave type " + leaveType.getCode()
                            + ", as-on date " + request.asOnDate());
        }
        if (entitlementBalanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(
                employee.getId(), leaveType.getId(), request.asOnDate().getYear()).isPresent()) {
            throw new MasterDataConflictException(
                    "An entitlement balance already exists for employee " + employee.getId() + ", leave type "
                            + leaveType.getCode() + ", year " + request.asOnDate().getYear());
        }

        LeaveBaselineInitialization baseline = new LeaveBaselineInitialization(
                employee, leaveType, request.asOnDate(), request.openingBalance());
        baseline.setPhysicalServiceBookFolio(request.physicalServiceBookFolio());
        baseline.setVerificationOrderRef(request.verificationOrderRef());
        baseline.setEnteredByUsername(actorUsername);
        baseline.setEnteredAt(Instant.now());
        baseline.setStatus(requiresApproval ? LeaveBaselineStatus.PENDING_APPROVAL : LeaveBaselineStatus.APPROVED);
        if (!requiresApproval) {
            baseline.setApprovedByUsername(actorUsername);
            baseline.setApprovedAt(Instant.now());
        }
        LeaveBaselineInitialization saved = baselineRepository.saveAndFlush(baseline);

        if (!requiresApproval) {
            applyApprovedBaseline(saved, request);
        }

        return BaselineTakeOnResponse.from(saved);
    }

    @Transactional
    public BaselineTakeOnResponse approve(UUID baselineId, String approverUsername) {
        LeaveBaselineInitialization baseline = baselineRepository.findById(baselineId)
                .orElseThrow(() -> new MasterDataNotFoundException("Leave baseline", baselineId));
        if (baseline.getStatus() != LeaveBaselineStatus.PENDING_APPROVAL) {
            throw new BusinessRuleViolationException("Only pending leave baseline entries may be approved.");
        }
        if (approverUsername != null && approverUsername.equals(baseline.getEnteredByUsername())) {
            throw new BusinessRuleViolationException("The entry maker cannot approve their own leave baseline entry.");
        }
        applyApprovedBaseline(baseline, baseline.getAsOnDate(), baseline.getOpeningBalance());
        baseline.setStatus(LeaveBaselineStatus.APPROVED);
        baseline.setApprovedByUsername(approverUsername);
        baseline.setApprovedAt(Instant.now());
        return BaselineTakeOnResponse.from(baseline);
    }

    public List<BaselineTakeOnResponse> history() {
        return baselineRepository.findAllByOrderByCreatedAtDesc().stream().map(BaselineTakeOnResponse::from).toList();
    }

    private void applyApprovedBaseline(LeaveBaselineInitialization baseline, BaselineTakeOnRequest request) {
        applyApprovedBaseline(baseline, request.asOnDate(), request.openingBalance());
    }

    private void applyApprovedBaseline(LeaveBaselineInitialization baseline, java.time.LocalDate asOnDate, BigDecimal openingBalance) {
        Employee employee = baseline.getEmployee(); LeaveType leaveType = baseline.getLeaveType();
        if ("EL".equals(leaveType.getCode())) {
            writeTakeOnLedgerEntry(employee, leaveType, asOnDate, openingBalance);
            if (unifiedElReconciliationService != null) unifiedElReconciliationService.apply(baseline.getBaselineId());
            else seedEntitlementBalance(employee, leaveType, asOnDate.getYear(), openingBalance);
            return;
        }
        seedEntitlementBalance(employee, leaveType, asOnDate.getYear(), openingBalance);
        seedLeaveBalance(employee, leaveType, asOnDate.getYear(), openingBalance);
        writeTakeOnLedgerEntry(employee, leaveType, asOnDate, openingBalance);
    }

    private void requireRegularEmployee(Employee employee) {
        boolean regular = employmentCategoryRepository.findByEmployeeId(employee.getId())
                .map(category -> category.getEmploymentCategory() == EmploymentCategory.REGULAR)
                .orElse(false);
        if (!regular) {
            throw new BusinessRuleViolationException(
                    "Baseline take-on is only permitted for REGULAR employees (employee " + employee.getId() + ")");
        }
    }

    private void validateAccumulationCap(LeaveType leaveType, BigDecimal openingBalance) {
        Integer cap = leaveType.getMaxAccumulationDays();
        if ("EL".equals(leaveType.getCode()) && cap != null) {
            BigDecimal permitted = BigDecimal.valueOf(cap).add(EL_SEPARATE_ACCOUNT_MAXIMUM);
            if (openingBalance.compareTo(permitted) > 0) {
                throw new BusinessRuleViolationException("Opening balance " + openingBalance + " exceeds EL's " + cap
                        + "-day main balance plus " + EL_SEPARATE_ACCOUNT_MAXIMUM + "-day separate account");
            }
            return;
        }
        if (cap != null && openingBalance.compareTo(BigDecimal.valueOf(cap)) > 0) {
            throw new BusinessRuleViolationException(
                    "Opening balance " + openingBalance + " exceeds " + leaveType.getCode()
                            + "'s " + cap + "-day accumulation cap");
        }
    }

    private void seedEntitlementBalance(Employee employee, LeaveType leaveType, int year, BigDecimal openingBalance) {
        LeaveEntitlementBalance balance = new LeaveEntitlementBalance(employee, leaveType, year);
        BigDecimal mainBalance = "EL".equals(leaveType.getCode()) ? openingBalance.min(EL_MAIN_ACCUMULATION_CAP) : openingBalance;
        BigDecimal separateBalance = "EL".equals(leaveType.getCode()) ? openingBalance.subtract(mainBalance) : BigDecimal.ZERO;
        balance.setOpeningBalance(mainBalance);
        balance.setCurrentBalance(mainBalance);
        balance.setAvailableBalance(mainBalance);
        // Full balance maps to encashable; enjoyable fields stay zero — the split concept is abolished
        balance.setEncashableOpening(mainBalance);
        balance.setEncashableCurrent(mainBalance);
        balance.setEncashableAvailable(mainBalance);
        balance.setSeparateAccountOpening(separateBalance);
        balance.setSeparateAccountCurrent(separateBalance);
        balance.setSeparateAccountAvailable(separateBalance);
        entitlementBalanceRepository.saveAndFlush(balance);
    }

    /**
     * Seeds a leave_balances row so the balance dashboard can display the type.
     * EL is excluded — it is displayed via the unified EL pool endpoint which
     * reads leave_entitlement_balance directly. If a row already exists (e.g.
     * from a previous annual credit cycle) the seed is skipped silently.
     */
    private void seedLeaveBalance(Employee employee, LeaveType leaveType, int year, BigDecimal openingBalance) {
        if ("EL".equals(leaveType.getCode())) {
            return;
        }
        if (leaveBalanceRepository.findByEmployeeIdAndLeaveTypeIdAndYear(
                employee.getId(), leaveType.getId(), year).isPresent()) {
            return;
        }
        LeaveBalance lb = new LeaveBalance(employee, leaveType, year, openingBalance);
        leaveBalanceRepository.saveAndFlush(lb);
    }

    private void writeTakeOnLedgerEntry(Employee employee, LeaveType leaveType, java.time.LocalDate asOnDate, BigDecimal openingBalance) {
        LeaveLedgerEntry entry = new LeaveLedgerEntry(employee, leaveType, asOnDate, openingBalance,
                "Baseline take-on: opening balance of " + openingBalance + " " + leaveType.getCode()
                        + " verified against the physical service book as on " + asOnDate,
                LeaveLedgerSource.BASELINE_TAKEON);
        leaveLedgerEntryRepository.saveAndFlush(entry);
    }
}
