package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PaymentReadyItemResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse;
import in.gov.jci.hrms.dto.PayrollReadinessResponse.ReadinessItem;
import in.gov.jci.hrms.dto.PayrollReadinessResponse.ReadinessStatus;
import in.gov.jci.hrms.entity.CityClass;
import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanApplicationStatus;
import in.gov.jci.hrms.entity.CpfLoanRecoveryPhase;
import in.gov.jci.hrms.entity.DeputationDirection;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeDeputationRecord;
import in.gov.jci.hrms.entity.EmployeeStatus;
import in.gov.jci.hrms.entity.EmployeeSuspensionRecord;
import in.gov.jci.hrms.entity.PayOption;
import in.gov.jci.hrms.entity.PaymentChannel;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollStatutoryParameter;
import in.gov.jci.hrms.entity.QuarterAllotmentStatus;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.entity.RegularPayFixation;
import in.gov.jci.hrms.entity.ScaleType;
import in.gov.jci.hrms.entity.StateMaster;
import in.gov.jci.hrms.entity.SuspensionStatus;
import in.gov.jci.hrms.entity.VehicleAllotmentStatus;
import in.gov.jci.hrms.entity.ArrearBillBatchStatus;
import in.gov.jci.hrms.entity.ArrearBillLine;
import in.gov.jci.hrms.repository.ArrearBillLineRepository;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import in.gov.jci.hrms.repository.CpfLoanRecoveryPolicyRepository;
import in.gov.jci.hrms.repository.DaRateHistoryRepository;
import in.gov.jci.hrms.repository.EmployeeDeputationRecordRepository;
import in.gov.jci.hrms.repository.EmployeeNpsDeclarationRepository;
import in.gov.jci.hrms.repository.EmployeeQuarterAllotmentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeSuspensionNecRepository;
import in.gov.jci.hrms.repository.EmployeeSuspensionRecordRepository;
import in.gov.jci.hrms.repository.EmployeeVehicleAllotmentRepository;
import in.gov.jci.hrms.repository.JciEccsCollectionBatchRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.entity.PayrollMovementInput;
import in.gov.jci.hrms.repository.PayrollHraRateRepository;
import in.gov.jci.hrms.repository.PayrollMovementInputRepository;
import in.gov.jci.hrms.repository.PayrollStatutoryParameterRepository;
import in.gov.jci.hrms.repository.ProcurementAllowanceRateRepository;
import in.gov.jci.hrms.repository.PtaxSlabRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.repository.StateMasterRepository;
import in.gov.jci.hrms.repository.TransportAllowanceRateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Employee Claims &amp; Bill Workspace's interactive payroll readiness page, shown before a salary
 * batch is calculated - the authoritative pre-calculation checklist for a (cycleYear, cycleMonth).
 * Every row is one of {@link ReadinessStatus#BLOCKER} (a genuine computation failure that would abort
 * {@link PayrollBatchComputationService#processBatch}, matching that class's own fail-closed paths),
 * {@link ReadinessStatus#WARNING} (data that resolves to a safe zero/skip instead of failing, so HR
 * should still see the gap before money moves), {@link ReadinessStatus#READY} (checked and good to
 * go), or {@link ReadinessStatus#NOT_APPLICABLE} (nothing of that kind exists for this cycle). Never
 * mutates anything - "Proceed to Bill Preparation" stays disabled only when at least one row is a
 * genuine BLOCKER, decided here, acted on by the frontend.
 *
 * <p>The three real BLOCKER paths mirrored here are the ones {@code PayrollBatchComputationService}
 * itself throws on mid-batch rather than degrading gracefully: no active DA rate for a scale type in
 * use (see {@code resolveDaPercentage}), no active HRA rate for a city class in use and not HRA-
 * suppressed (see {@code computeHouseRentAllowance}), and a recoverable CPF Trust loan with no current
 * {@code CpfLoanRecoveryPolicy} row (see {@code CpfLoanPayrollRecoveryResolverService.isEligibleForPeriod}).
 * Everything else named in this checklist (transport/procurement/recreation-club rates, PTax slabs,
 * CPF/EPS/NPS/GIS/LWF statutory parameters, deputation allowance rate/cap - DB-enforced NOT NULL,
 * JCIECCS snapshot, NEC verification, etc.) degrades to a safe zero/skip in the real engine, so those
 * are WARNING at most, never BLOCKER.
 */
@Service
@Transactional(readOnly = true)
public class PayrollReadinessService {

    private final AttendancePeriodService attendancePeriodService;
    private final ClaimsBillWorkspaceService claimsBillWorkspaceService;
    private final EmployeeRepository employeeRepository;
    private final RegularPayFixationRepository regularPayFixationRepository;
    private final DaRateHistoryRepository daRateHistoryRepository;
    private final PayrollHraRateRepository payrollHraRateRepository;
    private final TransportAllowanceRateRepository transportAllowanceRateRepository;
    private final ProcurementAllowanceRateRepository procurementAllowanceRateRepository;
    private final PtaxSlabRepository ptaxSlabRepository;
    private final StateMasterRepository stateMasterRepository;
    private final PayrollStatutoryParameterRepository payrollStatutoryParameterRepository;
    private final EmployeeNpsDeclarationRepository npsDeclarationRepository;
    private final EmployeeQuarterAllotmentRepository quarterAllotmentRepository;
    private final EmployeeVehicleAllotmentRepository vehicleAllotmentRepository;
    private final CpfLoanApplicationRepository cpfLoanApplicationRepository;
    private final CpfLoanRecoveryPolicyRepository cpfLoanRecoveryPolicyRepository;
    private final JciEccsCollectionBatchRepository jciEccsCollectionBatchRepository;
    private final JciEccsMemberRepository jciEccsMemberRepository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final EmployeeDeputationRecordRepository deputationRecordRepository;
    private final EmployeeSuspensionRecordRepository suspensionRecordRepository;
    private final EmployeeSuspensionNecRepository suspensionNecRepository;
    private final ArrearBillLineRepository arrearBillLineRepository;
    private final PayrollMovementInputRepository payrollMovementInputRepository;

    private static final List<String> REQUIRED_STATUTORY_PARAM_KEYS = List.of(
            "CPF_EMP_RATE", "GIS_FLAT_AMOUNT", "LWF_WB_AMOUNT",
            "EPS_BASE_RATE", "EPS_WAGE_CEILING", "EPS_HIGHER_EXTRA_RATE", "NPS_EMPLOYER_RATE");

    public PayrollReadinessService(AttendancePeriodService attendancePeriodService,
                                    ClaimsBillWorkspaceService claimsBillWorkspaceService,
                                    EmployeeRepository employeeRepository,
                                    RegularPayFixationRepository regularPayFixationRepository,
                                    DaRateHistoryRepository daRateHistoryRepository,
                                    PayrollHraRateRepository payrollHraRateRepository,
                                    TransportAllowanceRateRepository transportAllowanceRateRepository,
                                    ProcurementAllowanceRateRepository procurementAllowanceRateRepository,
                                    PtaxSlabRepository ptaxSlabRepository,
                                    StateMasterRepository stateMasterRepository,
                                    PayrollStatutoryParameterRepository payrollStatutoryParameterRepository,
                                    EmployeeNpsDeclarationRepository npsDeclarationRepository,
                                    EmployeeQuarterAllotmentRepository quarterAllotmentRepository,
                                    EmployeeVehicleAllotmentRepository vehicleAllotmentRepository,
                                    CpfLoanApplicationRepository cpfLoanApplicationRepository,
                                    CpfLoanRecoveryPolicyRepository cpfLoanRecoveryPolicyRepository,
                                    JciEccsCollectionBatchRepository jciEccsCollectionBatchRepository,
                                    JciEccsMemberRepository jciEccsMemberRepository,
                                    PayrollBatchRepository payrollBatchRepository,
                                    EmployeeDeputationRecordRepository deputationRecordRepository,
                                    EmployeeSuspensionRecordRepository suspensionRecordRepository,
                                    EmployeeSuspensionNecRepository suspensionNecRepository,
                                    ArrearBillLineRepository arrearBillLineRepository,
                                    PayrollMovementInputRepository payrollMovementInputRepository) {
        this.attendancePeriodService = attendancePeriodService;
        this.claimsBillWorkspaceService = claimsBillWorkspaceService;
        this.employeeRepository = employeeRepository;
        this.regularPayFixationRepository = regularPayFixationRepository;
        this.daRateHistoryRepository = daRateHistoryRepository;
        this.payrollHraRateRepository = payrollHraRateRepository;
        this.transportAllowanceRateRepository = transportAllowanceRateRepository;
        this.procurementAllowanceRateRepository = procurementAllowanceRateRepository;
        this.ptaxSlabRepository = ptaxSlabRepository;
        this.stateMasterRepository = stateMasterRepository;
        this.payrollStatutoryParameterRepository = payrollStatutoryParameterRepository;
        this.npsDeclarationRepository = npsDeclarationRepository;
        this.quarterAllotmentRepository = quarterAllotmentRepository;
        this.vehicleAllotmentRepository = vehicleAllotmentRepository;
        this.cpfLoanApplicationRepository = cpfLoanApplicationRepository;
        this.cpfLoanRecoveryPolicyRepository = cpfLoanRecoveryPolicyRepository;
        this.jciEccsCollectionBatchRepository = jciEccsCollectionBatchRepository;
        this.jciEccsMemberRepository = jciEccsMemberRepository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.deputationRecordRepository = deputationRecordRepository;
        this.suspensionRecordRepository = suspensionRecordRepository;
        this.suspensionNecRepository = suspensionNecRepository;
        this.arrearBillLineRepository = arrearBillLineRepository;
        this.payrollMovementInputRepository = payrollMovementInputRepository;
    }

    public PayrollReadinessResponse assess(int cycleYear, int cycleMonth) {
        List<ReadinessItem> items = new ArrayList<>();
        LocalDate periodEnd = LocalDate.of(cycleYear, cycleMonth, 1).withDayOfMonth(LocalDate.of(cycleYear, cycleMonth, 1).lengthOfMonth());

        List<Employee> activeEmployees = employeeRepository.findByStatus(EmployeeStatus.ACTIVE);
        List<Long> activeIds = activeEmployees.stream().map(Employee::getId).toList();
        Map<Long, RegularPayFixation> fixationByEmployeeId = regularPayFixationRepository
                .findByEmployeeIdInAndCurrentTrue(activeIds).stream()
                .collect(Collectors.toMap(f -> f.getEmployee().getId(), f -> f));

        assessAttendance(items, cycleYear, cycleMonth);
        assessEmployeePayFixation(items, activeEmployees, fixationByEmployeeId);
        assessDaRateMaster(items, fixationByEmployeeId, periodEnd);
        assessHraRateMaster(items, fixationByEmployeeId, periodEnd);
        assessAllowanceRateMasters(items, fixationByEmployeeId, periodEnd);
        assessPtaxSlabMaster(items, fixationByEmployeeId);
        assessStatutoryParameters(items);
        assessNpsPranPrerequisites(items, activeEmployees, cycleYear, cycleMonth);
        assessCpfLoanRecoveryReadiness(items, cycleYear, cycleMonth);
        assessJciEccsRecoveryReadiness(items, cycleYear, cycleMonth);
        assessAccommodationVehicleRecovery(items);
        assessTransferCases(items, cycleYear, cycleMonth);
        assessDeputationCases(items, periodEnd);
        assessSuspensionNec(items, cycleYear, cycleMonth);
        assessSalaryRoutedPayments(items);

        boolean calculationAllowed = items.stream().noneMatch(i -> i.status() == ReadinessStatus.BLOCKER);
        return new PayrollReadinessResponse(cycleYear, cycleMonth, items, calculationAllowed);
    }

    private static final String CATEGORY_ATTENDANCE = "Attendance";
    private static final String CATEGORY_EMPLOYEE = "Employee, Designation & Pay Fixation";
    private static final String CATEGORY_MASTERS = "Statutory Rate Masters";
    private static final String CATEGORY_STATUTORY = "CPF / EPS / NPS / GIS / LWF / TDS";
    private static final String CATEGORY_RECOVERY = "Loan & Accommodation Recoveries";
    private static final String CATEGORY_SERVICE_EVENTS = "Transfers, Deputation & Suspension";
    private static final String CATEGORY_PAYMENTS = "Salary-Routed Payments";

    private void assessAttendance(List<ReadinessItem> items, int cycleYear, int cycleMonth) {
        AttendancePeriodService.Status attendanceStatus = attendancePeriodService.status(cycleYear, cycleMonth);
        // AttendancePeriodPage is a single route (/attendance/periods) with no path params - year/month
        // are its own local state, deep-linkable via ?year=&month= (see that page's own comment). The
        // old drillDownUrl here ("/attendance/period-finalisation") matched no route at all.
        String drillDown = "/attendance/periods?year=" + cycleYear + "&month=" + cycleMonth;
        if (!attendanceStatus.finalised()) {
            items.add(new ReadinessItem("ATTENDANCE_PERIOD_NOT_FINALISED", CATEGORY_ATTENDANCE, ReadinessStatus.BLOCKER,
                    "Attendance period not finalised",
                    "The payroll attendance period (26th of the previous month to the 25th) for " + cycleMonth + "/" + cycleYear
                            + " has no finalised snapshot yet. Payroll cannot compute loss-of-pay without one.",
                    null, null, drillDown));
        } else {
            items.add(new ReadinessItem("ATTENDANCE_PERIOD_NOT_FINALISED", CATEGORY_ATTENDANCE, ReadinessStatus.READY,
                    "Attendance period finalised",
                    "A finalised attendance snapshot exists for this payroll period (version " + attendanceStatus.version() + ").",
                    null, null, drillDown));
            if (attendanceStatus.openCorrections() > 0) {
                items.add(new ReadinessItem("ATTENDANCE_OPEN_CORRECTIONS", CATEGORY_ATTENDANCE, ReadinessStatus.WARNING,
                        "Open attendance/LWP corrections",
                        "Open corrections exist against the finalised snapshot. They will not retroactively change this batch unless the period is reopened and re-finalised first.",
                        attendanceStatus.openCorrections(), null, drillDown));
            }
        }
    }

    private void assessEmployeePayFixation(List<ReadinessItem> items, List<Employee> activeEmployees,
                                            Map<Long, RegularPayFixation> fixationByEmployeeId) {
        List<Employee> withoutFixation = activeEmployees.stream()
                .filter(e -> !fixationByEmployeeId.containsKey(e.getId()))
                .toList();
        if (withoutFixation.isEmpty()) {
            items.add(new ReadinessItem("ACTIVE_EMPLOYEES_NO_PAY_FIXATION", CATEGORY_EMPLOYEE, ReadinessStatus.READY,
                    "Active employees have a current pay fixation",
                    "Every ACTIVE employee has a current Regular Pay Fixation and will be included in this batch.",
                    activeEmployees.size(), null, "/employees"));
        } else {
            items.add(new ReadinessItem("ACTIVE_EMPLOYEES_NO_PAY_FIXATION", CATEGORY_EMPLOYEE, ReadinessStatus.WARNING,
                    "Active employees missing a current pay fixation",
                    "These ACTIVE employees have no current Regular Pay Fixation and will be silently excluded from this payroll batch entirely (no payslip, no deductions) until a fixation is recorded for them.",
                    withoutFixation.size(), null, "/employees"));
        }

        List<Employee> withFixationMissingPosting = activeEmployees.stream()
                .filter(e -> fixationByEmployeeId.containsKey(e.getId()))
                .filter(e -> e.getDesignation() == null || e.getRegionalOffice() == null)
                .toList();
        if (withFixationMissingPosting.isEmpty()) {
            items.add(new ReadinessItem("EMPLOYEE_POSTING_DESIGNATION_GAPS", CATEGORY_EMPLOYEE, ReadinessStatus.READY,
                    "Designation and posting recorded for every payroll-eligible employee",
                    "Every employee with a current pay fixation also has a designation and a regional office posting on file.",
                    null, null, "/employees"));
        } else {
            items.add(new ReadinessItem("EMPLOYEE_POSTING_DESIGNATION_GAPS", CATEGORY_EMPLOYEE, ReadinessStatus.WARNING,
                    "Designation or posting missing for some employees",
                    "These employees have a current pay fixation but no designation and/or no regional office posting on file. "
                            + "Their payslip will show a blank designation and/or default to City Class Z for HRA/Transport/PTax, which may not be correct.",
                    withFixationMissingPosting.size(), null, "/employees"));
        }
    }

    private void assessDaRateMaster(List<ReadinessItem> items, Map<Long, RegularPayFixation> fixationByEmployeeId, LocalDate periodEnd) {
        Set<ScaleType> scaleTypesInUse = fixationByEmployeeId.values().stream()
                .map(f -> f.getGradeScale().getScaleType())
                .collect(Collectors.toCollection(HashSet::new));
        List<ScaleType> missing = scaleTypesInUse.stream()
                .filter(st -> daRateHistoryRepository
                        .findTopByScaleTypeAndActiveTrueAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(st, periodEnd).isEmpty())
                .toList();
        String drillDown = "/da-rates";
        if (scaleTypesInUse.isEmpty()) {
            items.add(new ReadinessItem("DA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.NOT_APPLICABLE,
                    "DA rate master", "No pay-fixation scale type is in use for this cycle.", null, null, drillDown));
        } else if (missing.isEmpty()) {
            items.add(new ReadinessItem("DA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.READY,
                    "DA rate configured for every scale type in use",
                    "An active DA rate is configured for " + scaleTypesInUse + " as of this cycle's month-end.", null, null, drillDown));
        } else {
            long affected = fixationByEmployeeId.values().stream()
                    .filter(f -> missing.contains(f.getGradeScale().getScaleType())).count();
            items.add(new ReadinessItem("DA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.BLOCKER,
                    "DA rate missing for " + missing,
                    "No active DA rate is configured for " + missing + " as of this cycle's month-end. "
                            + "Payroll calculation will abort for every employee on that scale type (DA has no graceful fallback).",
                    (int) affected, null, drillDown));
        }
    }

    private void assessHraRateMaster(List<ReadinessItem> items, Map<Long, RegularPayFixation> fixationByEmployeeId, LocalDate periodEnd) {
        Set<CityClass> cityClassesInUse = fixationByEmployeeId.values().stream()
                .map(f -> f.getEmployee().getRegionalOffice())
                .filter(Objects::nonNull)
                .map(RegionalOffice::getCityClass)
                .collect(Collectors.toCollection(HashSet::new));
        Set<String> configured = payrollHraRateRepository.findActiveOn(periodEnd).stream()
                .map(r -> r.getCityClass()).collect(Collectors.toSet());
        List<CityClass> missing = cityClassesInUse.stream().filter(cc -> !configured.contains(cc.name())).toList();
        String drillDown = "/admin/payroll/masters?tab=hra-rates";
        if (cityClassesInUse.isEmpty()) {
            items.add(new ReadinessItem("HRA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.NOT_APPLICABLE,
                    "HRA rate master", "No posting city class is in use for this cycle.", null, null, drillDown));
        } else if (missing.isEmpty()) {
            items.add(new ReadinessItem("HRA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.READY,
                    "HRA rate configured for every city class in use",
                    "An active HRA rate is configured for " + cityClassesInUse + " as of this cycle's month-end.", null, null, drillDown));
        } else {
            long affected = fixationByEmployeeId.values().stream()
                    .filter(f -> f.getEmployee().getRegionalOffice() != null && missing.contains(f.getEmployee().getRegionalOffice().getCityClass()))
                    .count();
            items.add(new ReadinessItem("HRA_RATE_MASTER", CATEGORY_MASTERS, ReadinessStatus.BLOCKER,
                    "HRA rate missing for city class " + missing,
                    "No active HRA rate is configured for city class " + missing + " as of this cycle's month-end. "
                            + "Payroll calculation will abort for every non-HRA-suppressed employee posted there.",
                    (int) affected, null, drillDown));
        }
    }

    private void assessAllowanceRateMasters(List<ReadinessItem> items, Map<Long, RegularPayFixation> fixationByEmployeeId, LocalDate periodEnd) {
        record GradeCity(Long gradeScaleId, String cityClass) {
        }
        Set<GradeCity> transportCombosInUse = fixationByEmployeeId.values().stream()
                .filter(f -> f.getEmployee().getRegionalOffice() != null)
                .map(f -> new GradeCity(f.getGradeScale().getId(), f.getEmployee().getRegionalOffice().getCityClass().name()))
                .collect(Collectors.toCollection(HashSet::new));
        long transportGapCount = transportCombosInUse.stream()
                .filter(c -> transportAllowanceRateRepository.findByGradeScale_IdAndCityClassOrderByEffectiveFromDesc(c.gradeScaleId(), c.cityClass()).isEmpty())
                .count();

        Set<Long> designationsNeedingProcurement = fixationByEmployeeId.values().stream()
                .map(RegularPayFixation::getEmployee)
                .filter(e -> e.getRegionalOffice() != null && e.getRegionalOffice().isProcurementAllowanceApplicable() && e.getDesignation() != null)
                .map(e -> e.getDesignation().getId())
                .collect(Collectors.toCollection(HashSet::new));
        long procurementGapCount = designationsNeedingProcurement.stream()
                .filter(id -> procurementAllowanceRateRepository.findActiveOn(id, periodEnd).isEmpty())
                .count();

        String drillDown = "/admin/payroll/masters?tab=transport-allowances";
        if (transportCombosInUse.isEmpty() && designationsNeedingProcurement.isEmpty()) {
            items.add(new ReadinessItem("ALLOWANCE_RATE_MASTERS", CATEGORY_MASTERS, ReadinessStatus.NOT_APPLICABLE,
                    "Transport / Procurement allowance masters",
                    "No grade-scale/city-class or procurement-eligible posting combination is in use for this cycle.", null, null, drillDown));
        } else if (transportGapCount == 0 && procurementGapCount == 0) {
            items.add(new ReadinessItem("ALLOWANCE_RATE_MASTERS", CATEGORY_MASTERS, ReadinessStatus.READY,
                    "Transport and Procurement allowance rates configured",
                    "Every grade-scale/city-class combination in use has a Transport Allowance rate, and every procurement-eligible posting's designation has a Procurement Allowance rate.",
                    null, null, drillDown));
        } else {
            items.add(new ReadinessItem("ALLOWANCE_RATE_MASTERS", CATEGORY_MASTERS, ReadinessStatus.WARNING,
                    "Transport/Procurement allowance rate gaps",
                    "Transport Allowance has no rate row for " + transportGapCount + " grade-scale/city-class combination(s) in use, "
                            + "and Procurement Allowance has no rate row for " + procurementGapCount + " eligible designation(s). "
                            + "Both default to zero rather than blocking the batch, so affected employees simply won't receive that head this month.",
                    (int) (transportGapCount + procurementGapCount), null, drillDown));
        }
    }

    private void assessPtaxSlabMaster(List<ReadinessItem> items, Map<Long, RegularPayFixation> fixationByEmployeeId) {
        Set<String> statesInUse = fixationByEmployeeId.values().stream()
                .map(f -> f.getEmployee().getRegionalOffice())
                .filter(Objects::nonNull)
                .map(RegionalOffice::getState)
                .filter(Objects::nonNull)
                .map(s -> stateMasterRepository.findByStateNameIgnoreCase(s).map(StateMaster::getStateCode).orElse(null))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        long statesWithoutSlabs = statesInUse.stream().filter(code -> ptaxSlabRepository.findByStateCodeOrderBySlabMinAsc(code).isEmpty()).count();
        String drillDown = "/admin/payroll/masters?tab=ptax-slabs";
        if (statesInUse.isEmpty()) {
            items.add(new ReadinessItem("PTAX_SLAB_MASTER", CATEGORY_MASTERS, ReadinessStatus.NOT_APPLICABLE,
                    "Professional Tax slab master", "No posting state resolves to a state_master row for this cycle.", null, null, drillDown));
        } else if (statesWithoutSlabs == 0) {
            items.add(new ReadinessItem("PTAX_SLAB_MASTER", CATEGORY_MASTERS, ReadinessStatus.READY,
                    "PTax slabs configured for every posting state in use",
                    "Every state resolved from an in-use posting has at least one Professional Tax slab configured.", null, null, drillDown));
        } else {
            items.add(new ReadinessItem("PTAX_SLAB_MASTER", CATEGORY_MASTERS, ReadinessStatus.WARNING,
                    "PTax slabs missing for " + statesWithoutSlabs + " posting state(s)",
                    "Professional Tax has no slab configured for " + statesWithoutSlabs + " state(s) employees are posted in. "
                            + "PTax defaults to zero rather than blocking the batch, so affected employees simply won't be taxed this month.",
                    (int) statesWithoutSlabs, null, drillDown));
        }
    }

    private void assessStatutoryParameters(List<ReadinessItem> items) {
        Set<String> configuredKeys = payrollStatutoryParameterRepository.findByEffectiveToIsNullOrderByParamKeyAsc().stream()
                .map(PayrollStatutoryParameter::getParamKey).collect(Collectors.toSet());
        List<String> missingKeys = REQUIRED_STATUTORY_PARAM_KEYS.stream().filter(k -> !configuredKeys.contains(k)).toList();
        String drillDown = "/admin/payroll/masters?tab=statutory-parameters";
        if (missingKeys.isEmpty()) {
            items.add(new ReadinessItem("STATUTORY_PARAMETERS", CATEGORY_STATUTORY, ReadinessStatus.READY,
                    "CPF/EPS/NPS/GIS/LWF statutory parameters configured",
                    "Every statutory parameter this engine reads (" + String.join(", ", REQUIRED_STATUTORY_PARAM_KEYS) + ") has a current (effective, open-ended) row.",
                    null, null, drillDown));
        } else {
            items.add(new ReadinessItem("STATUTORY_PARAMETERS", CATEGORY_STATUTORY, ReadinessStatus.WARNING,
                    "Statutory parameters not configured: " + missingKeys,
                    "These parameters have no current row in the Statutory Parameters console, so the engine silently falls back to its own hardcoded default rather than blocking the batch. "
                            + "Confirm the hardcoded default is still correct, or configure an explicit current row.",
                    null, null, drillDown));
        }
    }

    private void assessNpsPranPrerequisites(List<ReadinessItem> items, List<Employee> activeEmployees, int cycleYear, int cycleMonth) {
        List<Employee> npsEligible = activeEmployees.stream().filter(Employee::isNpsEligible).toList();
        String drillDown = "/admin/payroll/nps-declarations";
        if (npsEligible.isEmpty()) {
            items.add(new ReadinessItem("NPS_PRAN_PREREQUISITES", CATEGORY_STATUTORY, ReadinessStatus.NOT_APPLICABLE,
                    "NPS / PRAN prerequisites", "No active employee is flagged NPS-eligible this cycle.", null, null, drillDown));
            return;
        }
        String financialYear = IncomingFundTransferService.financialYearFor(LocalDate.of(cycleYear, cycleMonth, 1));
        List<Employee> npsEligibleNoPran = npsEligible.stream()
                .filter(e -> e.getPranNumber() == null || e.getPranNumber().isBlank())
                .toList();
        List<Employee> pranOnFileNoActiveDeclaration = npsEligible.stream()
                .filter(e -> e.getPranNumber() != null && !e.getPranNumber().isBlank())
                .filter(e -> npsDeclarationRepository.findByEmployee_IdAndFinancialYear(e.getId(), financialYear)
                        .map(d -> !"ACTIVE".equals(d.getStatus())).orElse(true))
                .toList();
        if (npsEligibleNoPran.isEmpty() && pranOnFileNoActiveDeclaration.isEmpty()) {
            items.add(new ReadinessItem("NPS_PRAN_PREREQUISITES", CATEGORY_STATUTORY, ReadinessStatus.READY,
                    "PRAN and an active NPS declaration on file for every NPS-eligible employee",
                    "Every NPS-eligible ACTIVE employee has a PRAN recorded and an ACTIVE NPS declaration for " + financialYear
                            + ", so Head 62/employer-match can post.", null, null, drillDown));
        } else {
            int affected = npsEligibleNoPran.size() + pranOnFileNoActiveDeclaration.size();
            items.add(new ReadinessItem("NPS_PRAN_PREREQUISITES", CATEGORY_STATUTORY, ReadinessStatus.WARNING,
                    "PRAN or active NPS declaration missing for NPS-eligible employees",
                    npsEligibleNoPran.size() + " NPS-eligible ACTIVE employee(s) have no PRAN on file, and " + pranOnFileNoActiveDeclaration.size()
                            + " have a PRAN but no ACTIVE NPS declaration for " + financialYear + ". Their NPS employee deduction (Head 62) and "
                            + "employer match post as zero this cycle - this is a payroll-time gate, not a failure, since PRAN allotment and the "
                            + "NPS declaration are separate processes.",
                    affected, null, drillDown));
        }
    }

    private void assessCpfLoanRecoveryReadiness(List<ReadinessItem> items, int cycleYear, int cycleMonth) {
        List<CpfLoanApplicationStatus> recoverable = List.of(CpfLoanApplicationStatus.DISBURSED);
        YearMonth batchPeriod = YearMonth.of(cycleYear, cycleMonth);
        List<CpfLoanApplication> recoverableThisCycle = cpfLoanApplicationRepository
                .findByStatusInOrderByCreatedAtDesc(recoverable).stream()
                .filter(l -> l.getRecoveryPhase() != CpfLoanRecoveryPhase.CLOSED)
                .filter(l -> l.getDisbursedAt() != null
                        && batchPeriod.isAfter(YearMonth.from(l.getDisbursedAt().atZone(ZoneId.systemDefault()))))
                .toList();
        String drillDown = "/payroll/trust/loans";
        if (recoverableThisCycle.isEmpty()) {
            items.add(new ReadinessItem("CPF_LOAN_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.NOT_APPLICABLE,
                    "CPF Trust loan recovery", "No CPF Trust loan is due for recovery this cycle.", null, null, drillDown));
            return;
        }
        boolean policyConfigured = cpfLoanRecoveryPolicyRepository.findByEffectiveToIsNull().isPresent();
        if (policyConfigured) {
            items.add(new ReadinessItem("CPF_LOAN_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.READY,
                    "CPF Trust loan recovery policy configured",
                    "A current CPF Loan Recovery Policy is configured; " + recoverableThisCycle.size()
                            + " loan(s) are due for Head 30/31 recovery this cycle.",
                    recoverableThisCycle.size(), null, drillDown));
        } else {
            items.add(new ReadinessItem("CPF_LOAN_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.BLOCKER,
                    "No current CPF Trust loan recovery policy",
                    recoverableThisCycle.size() + " loan(s) are due for recovery this cycle, but no current CPF Loan Recovery Policy "
                            + "is configured. Payroll calculation will abort for every employee with such a loan.",
                    recoverableThisCycle.size(), null, drillDown));
        }
    }

    private void assessJciEccsRecoveryReadiness(List<ReadinessItem> items, int cycleYear, int cycleMonth) {
        String drillDown = "/jcieccs/payroll-recovery/demands?year=" + cycleYear + "&month=" + cycleMonth;
        boolean hasActiveMembers = !jciEccsMemberRepository
                .findByMembershipStatus(in.gov.jci.hrms.entity.JciEccsMembershipStatus.ACTIVE).isEmpty();
        if (!hasActiveMembers) {
            items.add(new ReadinessItem("JCIECCS_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.NOT_APPLICABLE,
                    "JCIECCS monthly demand",
                    "There are no active JCIECCS members with payroll recoveries for this salary month.",
                    null, null, drillDown));
            return;
        }
        boolean demandSubmitted = jciEccsCollectionBatchRepository
                .findBySalaryYearAndSalaryMonthAndBatchStatus(cycleYear, cycleMonth,
                        in.gov.jci.hrms.entity.JciEccsCollectionBatchStatus.LOCKED)
                .isPresent();
        if (demandSubmitted) {
            items.add(new ReadinessItem("JCIECCS_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.READY,
                    "JCIECCS monthly demand submitted",
                    "A member-wise JCIECCS demand is locked for this salary month; thrift and loan recoveries (Heads 47, 52-55) will post from it.",
                    null, null, drillDown));
        } else {
            items.add(new ReadinessItem("JCIECCS_RECOVERY_READINESS", CATEGORY_RECOVERY, ReadinessStatus.BLOCKER,
                    "JCIECCS monthly demand pending",
                    "JCIECCS must review and submit the member-wise demand for this salary month before payroll calculation. "
                            + "Heads 47, 52-55 cannot be incorporated until the demand is locked.",
                    null, null, drillDown));
        }
    }

    private void assessAccommodationVehicleRecovery(List<ReadinessItem> items) {
        int occupied = quarterAllotmentRepository.findByStatus(QuarterAllotmentStatus.OCCUPIED).size();
        int activeVehicles = vehicleAllotmentRepository.findByStatus(VehicleAllotmentStatus.ACTIVE).size();
        if (occupied == 0 && activeVehicles == 0) {
            items.add(new ReadinessItem("ACCOMMODATION_VEHICLE_RECOVERY", CATEGORY_RECOVERY, ReadinessStatus.NOT_APPLICABLE,
                    "Accommodation / vehicle recovery", "No occupied company accommodation or active vehicle allotment is on file.", null, null, null));
        } else {
            items.add(new ReadinessItem("ACCOMMODATION_VEHICLE_RECOVERY", CATEGORY_RECOVERY, ReadinessStatus.READY,
                    "Accommodation and vehicle recovery inputs on file",
                    occupied + " occupied company accommodation allotment(s) (license fee/water/electricity recovery, HRA suppression) and "
                            + activeVehicles + " active vehicle allotment(s) (car-use recovery) will be applied automatically this cycle.",
                    occupied + activeVehicles, null, null));
        }
    }

    private void assessTransferCases(List<ReadinessItem> items, int cycleYear, int cycleMonth) {
        List<PayrollMovementInput> movements = payrollMovementInputRepository
                .findByPayYearAndPayMonthOrderByCreatedAtAsc(cycleYear, cycleMonth);
        if (movements.isEmpty()) {
            items.add(new ReadinessItem("TRANSFER_CASES", CATEGORY_SERVICE_EVENTS, ReadinessStatus.NOT_APPLICABLE,
                    "Mid-month transfers", "No mid-month office transfer is recorded for this cycle.", null, null, null));
        } else {
            items.add(new ReadinessItem("TRANSFER_CASES", CATEGORY_SERVICE_EVENTS, ReadinessStatus.READY,
                    "Mid-month transfers will be prorated",
                    movements.size() + " employee(s) have a recorded office movement this cycle; releasing/receiving-office earnings "
                            + "will be split automatically by day.",
                    movements.size(), null, null));
        }
    }

    /**
     * deputation_allowance_rate/_cap are DB-enforced NOT NULL (default 0.00 - see
     * EmployeeDeputationRecord's own column annotations), so there is no missing-config failure mode to
     * guard here; this is a READY/NOT_APPLICABLE count only, so HR knows how many Head 67 cases exist.
     */
    private void assessDeputationCases(List<ReadinessItem> items, LocalDate periodEnd) {
        List<EmployeeDeputationRecord> activeDeputations = deputationRecordRepository.findAllActiveDeputations(periodEnd);
        List<EmployeeDeputationRecord> allowanceCases = activeDeputations.stream()
                .filter(d -> d.getDeputationDirection() == DeputationDirection.DEPUTATION_OUT)
                .filter(d -> d.getPayOption() == PayOption.PARENT_CADRE_BASIC_PLUS_DEP_ALLOWANCE)
                .toList();
        if (allowanceCases.isEmpty()) {
            items.add(new ReadinessItem("DEPUTATION_ALLOWANCE_CONFIG", CATEGORY_SERVICE_EVENTS, ReadinessStatus.NOT_APPLICABLE,
                    "Deputation allowance cases", "No active deputation-out record on Parent-Cadre-Basic-Plus-Allowance pay option this cycle.", null, null, null));
        } else {
            items.add(new ReadinessItem("DEPUTATION_ALLOWANCE_CONFIG", CATEGORY_SERVICE_EVENTS, ReadinessStatus.READY,
                    "Deputation allowance cases will be paid",
                    allowanceCases.size() + " active deputation-out record(s) draw Head 67 (Deputation Allowance) this cycle.",
                    allowanceCases.size(), null, null));
        }
    }

    private void assessSuspensionNec(List<ReadinessItem> items, int cycleYear, int cycleMonth) {
        List<EmployeeSuspensionRecord> suspended = suspensionRecordRepository.findByStatus(SuspensionStatus.UNDER_SUSPENSION);
        if (suspended.isEmpty()) {
            items.add(new ReadinessItem("SUSPENSION_NEC_VERIFICATION", CATEGORY_SERVICE_EVENTS, ReadinessStatus.NOT_APPLICABLE,
                    "Suspension NEC verification", "No employee is currently under suspension.", null, null, null));
            return;
        }
        long unverified = suspended.stream()
                .filter(s -> suspensionNecRepository.findBySuspension_IdAndSalMonthAndSalYear(s.getId(), cycleMonth, cycleYear)
                        .map(nec -> !nec.isVerified()).orElse(true))
                .count();
        if (unverified == 0) {
            items.add(new ReadinessItem("SUSPENSION_NEC_VERIFICATION", CATEGORY_SERVICE_EVENTS, ReadinessStatus.READY,
                    "NEC verified for every suspended employee",
                    "All " + suspended.size() + " employee(s) under suspension have a verified Non-Employment Certificate for this cycle; subsistence allowance will be paid.",
                    suspended.size(), null, null));
        } else {
            items.add(new ReadinessItem("SUSPENSION_NEC_VERIFICATION", CATEGORY_SERVICE_EVENTS, ReadinessStatus.WARNING,
                    "NEC not verified for some suspended employees",
                    unverified + " of " + suspended.size() + " employee(s) under suspension have no verified Non-Employment Certificate "
                            + "for this cycle. Their entire pay (subsistence allowance) will be held (is_salary_held=true), not merely reduced.",
                    (int) unverified, null, null));
        }
    }

    private void assessSalaryRoutedPayments(List<ReadinessItem> items) {
        List<PaymentReadyItemResponse> paymentReady = claimsBillWorkspaceService.listPaymentReady();
        Map<String, List<PaymentReadyItemResponse>> bySource = paymentReady.stream()
                .collect(Collectors.groupingBy(PaymentReadyItemResponse::sourceType));

        // PaymentReadyInboxPage is the one frontend page that actually renders listPaymentReady() (all
        // four source types, with its own TA/DA & Medical pickup actions) - there is no separate admin
        // page per source type, so every row below drills into it rather than a URL with no matching route.
        String paymentReadyDrillDown = "/claims-bill-workspace/payment-ready";
        addSimpleReadyRow(items, bySource, "CEA_REIMBURSEMENT", "CEA reimbursements", paymentReadyDrillDown);
        addSimpleReadyRow(items, bySource, "LEAVE_ENCASHMENT", "Leave encashments", paymentReadyDrillDown);
        addChannelAwareRow(items, bySource, "TADA_REIMBURSEMENT", "TA/DA claims", paymentReadyDrillDown);
        addChannelAwareRow(items, bySource, "MEDICAL_REIMBURSEMENT", "Medical claims", paymentReadyDrillDown);

        List<ArrearBillLine> arrears = arrearBillLineRepository
                .findByPaymentChannelAndPayrollBatchIsNullAndBatch_Status(PaymentChannel.SALARY_BATCH, ArrearBillBatchStatus.ROUTED);
        String arrearDrillDown = "/claims-bill-workspace/arrears";
        if (arrears.isEmpty()) {
            items.add(new ReadinessItem("ARREAR_BILL_ITEMS", CATEGORY_PAYMENTS, ReadinessStatus.NOT_APPLICABLE,
                    "Arrear Bill Ledger items", "No salary-routed arrear bill line is awaiting this batch.", null, null, arrearDrillDown));
        } else {
            BigDecimal total = arrears.stream().map(ArrearBillLine::getNetPayableAmount).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            items.add(new ReadinessItem("ARREAR_BILL_ITEMS", CATEGORY_PAYMENTS, ReadinessStatus.READY,
                    "Arrear Bill Ledger items ready for this batch",
                    arrears.size() + " salary-routed arrear bill line(s) will be swept into this batch.",
                    arrears.size(), total, arrearDrillDown));
        }
    }

    private void addSimpleReadyRow(List<ReadinessItem> items, Map<String, List<PaymentReadyItemResponse>> bySource,
                                    String sourceType, String label, String drillDownUrl) {
        List<PaymentReadyItemResponse> sourceItems = bySource.getOrDefault(sourceType, List.of());
        if (sourceItems.isEmpty()) {
            items.add(new ReadinessItem(sourceType, CATEGORY_PAYMENTS, ReadinessStatus.NOT_APPLICABLE,
                    label, "No " + label.toLowerCase() + " are approved and awaiting this batch.", null, null, drillDownUrl));
            return;
        }
        BigDecimal total = sourceItems.stream().map(PaymentReadyItemResponse::amount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        items.add(new ReadinessItem(sourceType, CATEGORY_PAYMENTS, ReadinessStatus.READY,
                label + " ready for this batch",
                sourceItems.size() + " approved " + label.toLowerCase() + " will be swept into this batch.",
                sourceItems.size(), total, drillDownUrl));
    }

    /** TA/DA and Medical claims carry an explicit paymentChannel decision: null means HR Bill hasn't routed it yet (so it will NOT be picked up by this batch even though it's finance-approved), and SUPPLEMENTARY_BILL means it is deliberately going through a different payment path, not this one. */
    private void addChannelAwareRow(List<ReadinessItem> items, Map<String, List<PaymentReadyItemResponse>> bySource,
                                     String sourceType, String label, String drillDownUrl) {
        List<PaymentReadyItemResponse> sourceItems = bySource.getOrDefault(sourceType, List.of());
        List<PaymentReadyItemResponse> salaryBatchReady = sourceItems.stream()
                .filter(i -> "SALARY_BATCH".equals(i.paymentChannel())).toList();
        List<PaymentReadyItemResponse> pendingChannel = sourceItems.stream()
                .filter(i -> i.paymentChannel() == null).toList();

        if (!pendingChannel.isEmpty()) {
            BigDecimal pendingTotal = pendingChannel.stream().map(PaymentReadyItemResponse::amount).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            items.add(new ReadinessItem(sourceType, CATEGORY_PAYMENTS, ReadinessStatus.WARNING,
                    label + " awaiting payment-channel decision",
                    pendingChannel.size() + " finance-approved " + label.toLowerCase() + " have not yet been routed to Salary Batch or "
                            + "Supplementary Bill in the Claims & Bill Workspace, so they will NOT be picked up by this batch. "
                            + (salaryBatchReady.isEmpty() ? "" : salaryBatchReady.size() + " other item(s) are already routed and ready. "),
                    pendingChannel.size(), pendingTotal, drillDownUrl));
            return;
        }
        if (salaryBatchReady.isEmpty()) {
            items.add(new ReadinessItem(sourceType, CATEGORY_PAYMENTS, ReadinessStatus.NOT_APPLICABLE,
                    label, "No " + label.toLowerCase() + " are routed to this salary batch.", null, null, drillDownUrl));
            return;
        }
        BigDecimal total = salaryBatchReady.stream().map(PaymentReadyItemResponse::amount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        items.add(new ReadinessItem(sourceType, CATEGORY_PAYMENTS, ReadinessStatus.READY,
                label + " ready for this batch",
                salaryBatchReady.size() + " " + label.toLowerCase() + " routed to Salary Batch will be swept into this batch.",
                salaryBatchReady.size(), total, drillDownUrl));
    }
}
