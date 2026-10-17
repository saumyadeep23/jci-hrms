package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BaselineTakeOnRequest;
import in.gov.jci.hrms.dto.BaselineTakeOnResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmploymentCategory;
import in.gov.jci.hrms.entity.LeaveBalance;
import in.gov.jci.hrms.entity.LeaveBaselineInitialization;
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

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

    private final LeaveBaselineInitializationRepository baselineRepository;
    private final LeaveEntitlementBalanceRepository entitlementBalanceRepository;
    private final LeaveBalanceRepository leaveBalanceRepository;
    private final LeaveLedgerEntryRepository leaveLedgerEntryRepository;
    private final EmployeeRepository employeeRepository;
    private final LeaveTypeRepository leaveTypeRepository;
    private final EmployeeEmploymentCategoryRepository employmentCategoryRepository;

    public LeaveBaselineTakeOnService(LeaveBaselineInitializationRepository baselineRepository,
                                       LeaveEntitlementBalanceRepository entitlementBalanceRepository,
                                       LeaveBalanceRepository leaveBalanceRepository,
                                       LeaveLedgerEntryRepository leaveLedgerEntryRepository,
                                       EmployeeRepository employeeRepository,
                                       LeaveTypeRepository leaveTypeRepository,
                                       EmployeeEmploymentCategoryRepository employmentCategoryRepository) {
        this.baselineRepository = baselineRepository;
        this.entitlementBalanceRepository = entitlementBalanceRepository;
        this.leaveBalanceRepository = leaveBalanceRepository;
        this.leaveLedgerEntryRepository = leaveLedgerEntryRepository;
        this.employeeRepository = employeeRepository;
        this.leaveTypeRepository = leaveTypeRepository;
        this.employmentCategoryRepository = employmentCategoryRepository;
    }

    @Transactional
    public BaselineTakeOnResponse takeOn(BaselineTakeOnRequest request) {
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
        LeaveBaselineInitialization saved = baselineRepository.saveAndFlush(baseline);

        seedEntitlementBalance(employee, leaveType, request.asOnDate().getYear(), request.openingBalance());
        seedLeaveBalance(employee, leaveType, request.asOnDate().getYear(), request.openingBalance());
        writeTakeOnLedgerEntry(employee, leaveType, request.asOnDate(), request.openingBalance());

        return BaselineTakeOnResponse.from(saved);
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
        if (cap != null && openingBalance.compareTo(BigDecimal.valueOf(cap)) > 0) {
            throw new BusinessRuleViolationException(
                    "Opening balance " + openingBalance + " exceeds " + leaveType.getCode()
                            + "'s " + cap + "-day accumulation cap");
        }
    }

    private void seedEntitlementBalance(Employee employee, LeaveType leaveType, int year, BigDecimal openingBalance) {
        LeaveEntitlementBalance balance = new LeaveEntitlementBalance(employee, leaveType, year);
        balance.setOpeningBalance(openingBalance);
        balance.setCurrentBalance(openingBalance);
        balance.setAvailableBalance(openingBalance);
        // Full balance maps to encashable; enjoyable fields stay zero — the split concept is abolished
        balance.setEncashableOpening(openingBalance);
        balance.setEncashableCurrent(openingBalance);
        balance.setEncashableAvailable(openingBalance);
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
