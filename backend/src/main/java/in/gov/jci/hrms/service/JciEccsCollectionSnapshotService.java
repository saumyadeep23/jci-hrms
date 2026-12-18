package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.JciEccsCollectionBatchResponse;
import in.gov.jci.hrms.dto.JciEccsCollectionDetailResponse;
import in.gov.jci.hrms.dto.JciEccsMonthlyDemandPreviewResponse;
import in.gov.jci.hrms.dto.JciEccsMonthlyDemandListResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.HrmsPayrollCycle;
import in.gov.jci.hrms.entity.JciEccsCollectionBatch;
import in.gov.jci.hrms.entity.JciEccsCollectionDetail;
import in.gov.jci.hrms.entity.JciEccsLoan;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsLoanSchedule;
import in.gov.jci.hrms.entity.JciEccsLoanStatus;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.entity.JciEccsMembershipStatus;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.JciEccsCollectionBatchRepository;
import in.gov.jci.hrms.repository.JciEccsCollectionDetailRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsLoanScheduleRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Comparator;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Generates and LOCKS the per-payroll-run collection snapshot (spec sections 1.2-1.4): one
 * {@link JciEccsCollectionBatch} plus one {@link JciEccsCollectionDetail} per contributing member, for
 * every ACTIVE JCIECCS member with a nonzero thrift amount and/or a due installment this cycle on an
 * ACTIVE Term/Emergency loan. Idempotent on payrollRunId - a repeat call returns the already-locked
 * snapshot verbatim, never recalculating (spec section 6) - the whole point of "locked and immutable" is
 * that Payroll always sees the same figures no matter how many times it asks.
 */
@Service
@Transactional(readOnly = true)
public class JciEccsCollectionSnapshotService {

    private final JciEccsCollectionBatchRepository batchRepository;
    private final JciEccsCollectionDetailRepository detailRepository;
    private final JciEccsMemberRepository memberRepository;
    private final EmployeeRepository employeeRepository;
    private final PayrollBatchRepository payrollBatchRepository;
    private final JciEccsLoanRepository loanRepository;
    private final JciEccsLoanScheduleRepository scheduleRepository;
    private final CycleResolverService cycleResolverService;
    private final JciEccsLifecycleEventService lifecycleEventService;
    @org.springframework.beans.factory.annotation.Autowired
    private JciEccsNovember2026DemandException november2026Exception;

    public JciEccsCollectionSnapshotService(JciEccsCollectionBatchRepository batchRepository,
                                             JciEccsCollectionDetailRepository detailRepository, JciEccsMemberRepository memberRepository,
                                             EmployeeRepository employeeRepository,
                                             PayrollBatchRepository payrollBatchRepository,
                                             JciEccsLoanRepository loanRepository, JciEccsLoanScheduleRepository scheduleRepository,
                                             CycleResolverService cycleResolverService, JciEccsLifecycleEventService lifecycleEventService) {
        this.batchRepository = batchRepository;
        this.detailRepository = detailRepository;
        this.memberRepository = memberRepository;
        this.employeeRepository = employeeRepository;
        this.payrollBatchRepository = payrollBatchRepository;
        this.loanRepository = loanRepository;
        this.scheduleRepository = scheduleRepository;
        this.cycleResolverService = cycleResolverService;
        this.lifecycleEventService = lifecycleEventService;
    }

    @Transactional
    public JciEccsCollectionBatchResponse generateSnapshot(String payrollRunId, PayrollBatch payrollBatch, Long performedByEmployeeId) {
        Optional<JciEccsCollectionBatch> existing = batchRepository.findByPayrollRunId(payrollRunId);
        if (existing.isPresent()) {
            return toResponse(existing.get());
        }

        Optional<JciEccsCollectionBatch> submittedDemand = batchRepository.findBySalaryYearAndSalaryMonth(
                payrollBatch.getSalYear(), payrollBatch.getSalMonth());
        if (submittedDemand.isPresent()) {
            return toResponse(submittedDemand.get());
        }

        HrmsPayrollCycle cycle = cycleResolverService.resolveForYearMonth(payrollBatch.getSalYear(), payrollBatch.getSalMonth());

        JciEccsCollectionBatch batch = new JciEccsCollectionBatch(payrollRunId, cycle, performedByEmployeeId, BigDecimal.ZERO);
        batch = batchRepository.saveAndFlush(batch);

        BigDecimal totalExpected = BigDecimal.ZERO;
        for (JciEccsMember member : memberRepository.findByMembershipStatus(JciEccsMembershipStatus.ACTIVE)) {
            LoanDue termDue = dueFor(member, JciEccsLoanProductCode.TERM, cycle);
            LoanDue emergencyDue = dueFor(member, JciEccsLoanProductCode.EMERGENCY, cycle);
            BigDecimal thriftAmount = member.getThriftMonthlyAmount();

            boolean nothingDue = thriftAmount.signum() == 0 && termDue.isEmpty() && emergencyDue.isEmpty();
            if (nothingDue) {
                continue;
            }

            JciEccsCollectionDetail detail = new JciEccsCollectionDetail(batch, member.getEmployeeId(), member, thriftAmount,
                    termDue.loan(), termDue.principal(), termDue.interest(), emergencyDue.loan(), emergencyDue.principal(), emergencyDue.interest());
            detailRepository.save(detail);

            totalExpected = totalExpected.add(thriftAmount)
                    .add(BigDecimal.valueOf(termDue.principal())).add(termDue.interest())
                    .add(BigDecimal.valueOf(emergencyDue.principal())).add(emergencyDue.interest());
        }

        batch.setTotalExpectedAmount(totalExpected);
        batch = batchRepository.saveAndFlush(batch);

        lifecycleEventService.record("JCIECCS_COLLECTION_BATCH", batch.getId(), "COLLECTION_BATCH_LOCKED", null,
                toResponse(batch), payrollRunId, performedByEmployeeId, "Snapshot locked for cycle " + cycle.getCycleCode());

        return toResponse(batch);
    }

    public JciEccsCollectionBatchResponse getByPayrollRunId(String payrollRunId) {
        JciEccsCollectionBatch batch = batchRepository.findByPayrollRunId(payrollRunId)
                .orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Collection Batch", payrollRunId));
        return toResponse(batch);
    }

    /** Calculates the forthcoming recovery demand without creating any financial record. */
    public JciEccsMonthlyDemandPreviewResponse previewMonthlyDemand(int salaryYear, int salaryMonth) {
        HrmsPayrollCycle cycle = cycleResolverService.resolveForYearMonth(salaryYear, salaryMonth);
        Optional<JciEccsCollectionBatch> submitted = batchRepository.findBySalaryYearAndSalaryMonth(salaryYear, salaryMonth);
        if (submitted.isPresent()) {
            JciEccsCollectionBatch batch = submitted.get();
            return new JciEccsMonthlyDemandPreviewResponse(salaryYear, salaryMonth, cycle.getCycleCode(), true,
                    batch.getTotalExpectedAmount(), detailsFor(batch));
        }

        List<CalculatedDemandLine> lines = calculateDemandLines(cycle);
        List<JciEccsCollectionDetailResponse> details = lines.stream().map(CalculatedDemandLine::toResponse).toList();
        return new JciEccsMonthlyDemandPreviewResponse(salaryYear, salaryMonth, cycle.getCycleCode(), false,
                totalOf(lines), details);
    }

    /** Locks the reviewed demand. A JCIECCS official can only submit the salary cycle currently open by date. */
    @Transactional
    public JciEccsMonthlyDemandPreviewResponse submitMonthlyDemand(int salaryYear, int salaryMonth, Long performedByEmployeeId) {
        HrmsPayrollCycle currentCycle = cycleResolverService.resolveForDate(LocalDate.now());
        HrmsPayrollCycle requestedCycle = cycleResolverService.resolveForYearMonth(salaryYear, salaryMonth);
        boolean exceptional = !currentCycle.getCycleCode().equals(requestedCycle.getCycleCode())
                && november2026Exception != null && november2026Exception.applies(salaryYear, salaryMonth);
        if (!currentCycle.getCycleCode().equals(requestedCycle.getCycleCode()) && !exceptional) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException(
                    "JCIECCS demand can only be submitted for the current salary cycle " + currentCycle.getCycleCode());
        }
        if (exceptional) november2026Exception.lock(salaryYear, salaryMonth);
        if (batchRepository.findBySalaryYearAndSalaryMonth(salaryYear, salaryMonth).isPresent()) {
            return previewMonthlyDemand(salaryYear, salaryMonth);
        }
        if (exceptional) november2026Exception.validateUnusedAndUnrun();

        List<CalculatedDemandLine> lines = calculateDemandLines(requestedCycle);
        String demandKey = String.format("DEMAND-%04d-%02d", salaryYear, salaryMonth);
        JciEccsCollectionBatch batch = new JciEccsCollectionBatch(demandKey, requestedCycle, performedByEmployeeId, totalOf(lines));
        batch.setSalaryPeriod(salaryYear, salaryMonth);
        batch = batchRepository.saveAndFlush(batch);
        for (CalculatedDemandLine line : lines) {
            detailRepository.save(new JciEccsCollectionDetail(batch, line.employeeId(), line.member(), line.thriftAmount(),
                    line.termDue().loan(), line.termDue().principal(), line.termDue().interest(),
                    line.emergencyDue().loan(), line.emergencyDue().principal(), line.emergencyDue().interest()));
        }
        lifecycleEventService.record("JCIECCS_COLLECTION_BATCH", batch.getId(), "MONTHLY_DEMAND_LOCKED", null,
                toResponse(batch), demandKey, performedByEmployeeId, "Monthly demand locked for cycle " + requestedCycle.getCycleCode());
        if (exceptional) {
            lifecycleEventService.record("JCIECCS_COLLECTION_BATCH", batch.getId(), "NOV2026_EXCEPTION_USED", null,
                    toResponse(batch), JciEccsNovember2026DemandException.REFERENCE, performedByEmployeeId,
                    "One-time November 2026 UAT demand submission authorised by user on 08-12-2026. Untouched DRAFT or historical batch 2402/import 4 only; historical payroll figures unchanged. Exception consumed; withdrawal does not reset it.");
        }
        return new JciEccsMonthlyDemandPreviewResponse(salaryYear, salaryMonth, requestedCycle.getCycleCode(), true,
                batch.getTotalExpectedAmount(), detailsFor(batch));
    }

    /** Maps a payroll batch to its month-based demand, retaining legacy snapshots where they exist. */
    public String resolveDemandKey(PayrollBatch payrollBatch) {
        return batchRepository.findBySalaryYearAndSalaryMonth(payrollBatch.getSalYear(), payrollBatch.getSalMonth())
                .map(JciEccsCollectionBatch::getPayrollRunId)
                .orElse(payrollBatch.getId().toString());
    }

    public List<JciEccsMonthlyDemandListResponse> listMonthlyDemands(String financialYear, Integer salaryYear, Integer salaryMonth) {
        return batchRepository.findAll().stream()
                .filter(batch -> batch.getSalaryYear() != null && batch.getSalaryMonth() != null)
                .filter(batch -> financialYear == null || financialYear.isBlank() || financialYearFor(batch.getSalaryYear(), batch.getSalaryMonth()).equals(financialYear))
                .filter(batch -> salaryYear == null || batch.getSalaryYear().equals(salaryYear))
                .filter(batch -> salaryMonth == null || batch.getSalaryMonth().equals(salaryMonth))
                .sorted(Comparator.comparing(JciEccsCollectionBatch::getSalaryYear).reversed()
                        .thenComparing(JciEccsCollectionBatch::getSalaryMonth, Comparator.reverseOrder()))
                .map(this::toDemandListResponse).toList();
    }

    public JciEccsMonthlyDemandPreviewResponse getMonthlyDemand(Long demandId) {
        JciEccsCollectionBatch batch = monthlyDemand(demandId);
        return new JciEccsMonthlyDemandPreviewResponse(batch.getSalaryYear(), batch.getSalaryMonth(), batch.getCycle().getCycleCode(),
                true, batch.getTotalExpectedAmount(), detailsFor(batch));
    }

    @Transactional
    public void withdrawMonthlyDemand(Long demandId, Long performedByEmployeeId) {
        JciEccsCollectionBatch batch = monthlyDemand(demandId);
        if (payrollBatchRepository.findBySalMonthAndSalYear(batch.getSalaryMonth(), batch.getSalaryYear()).isPresent()) {
            throw new in.gov.jci.hrms.exception.BusinessRuleViolationException("This demand is already included in a payroll batch and cannot be withdrawn.");
        }
        lifecycleEventService.record("JCIECCS_COLLECTION_BATCH", batch.getId(), "MONTHLY_DEMAND_WITHDRAWN", toResponse(batch), null,
                batch.getPayrollRunId(), performedByEmployeeId, "Monthly demand withdrawn before payroll batch creation");
        detailRepository.deleteByBatch_Id(batch.getId());
        batchRepository.delete(batch);
    }

    private JciEccsCollectionBatch monthlyDemand(Long demandId) {
        return batchRepository.findById(demandId)
                .filter(batch -> batch.getSalaryYear() != null && batch.getSalaryMonth() != null)
                .orElseThrow(() -> new MasterDataNotFoundException("JCIECCS Monthly Demand", String.valueOf(demandId)));
    }

    private JciEccsMonthlyDemandListResponse toDemandListResponse(JciEccsCollectionBatch demand) {
        Optional<PayrollBatch> payrollBatch = payrollBatchRepository.findBySalMonthAndSalYear(demand.getSalaryMonth(), demand.getSalaryYear());
        String status;
        String description;
        if (payrollBatch.isEmpty()) {
            status = "QUEUED";
            description = "Queued for payroll batch creation";
        } else if (payrollBatch.get().getStatus() == in.gov.jci.hrms.entity.PayrollBatchStatus.DISBURSED) {
            status = "SALARY_DISBURSED";
            description = "Salary disbursed for " + monthLabel(demand.getSalaryYear(), demand.getSalaryMonth());
        } else {
            status = "INCLUDED_IN_PAYROLL_BATCH";
            description = "Included in payroll batch " + payrollBatch.get().getBatchNo() + " for " + monthLabel(demand.getSalaryYear(), demand.getSalaryMonth());
        }
        Employee initiator = demand.getCalculatedBy() == null ? null : employeeRepository.findById(demand.getCalculatedBy()).orElse(null);
        return new JciEccsMonthlyDemandListResponse(demand.getId(), demand.getSalaryYear(), demand.getSalaryMonth(), demand.getCycle().getCycleCode(),
                demand.getTotalExpectedAmount(), demand.getLockedAt(), financialYearFor(demand.getSalaryYear(), demand.getSalaryMonth()),
                initiator == null ? null : initiator.getEmployeeCode(), initiator == null ? null : initiator.getFullName(), status, description,
                payrollBatch.map(PayrollBatch::getId).orElse(null), payrollBatch.map(PayrollBatch::getBatchNo).orElse(null), payrollBatch.isEmpty());
    }

    private String financialYearFor(int year, int month) {
        int startYear = month >= 4 ? year : year - 1;
        return startYear + "-" + (startYear + 1);
    }

    private String monthLabel(int year, int month) {
        return java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH) + " " + year;
    }

    private List<CalculatedDemandLine> calculateDemandLines(HrmsPayrollCycle cycle) {
        List<JciEccsMember> members = memberRepository.findByMembershipStatus(JciEccsMembershipStatus.ACTIVE);
        Map<Long, Employee> employees = employeeRepository.findAllById(members.stream().map(JciEccsMember::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(Employee::getId, Function.identity()));
        return members.stream()
                .map(member -> {
                    Employee employee = employeeFor(member, employees);
                    LoanDue termDue = dueFor(member, JciEccsLoanProductCode.TERM, cycle);
                    LoanDue emergencyDue = dueFor(member, JciEccsLoanProductCode.EMERGENCY, cycle);
                    return new CalculatedDemandLine(member, employee, member.getThriftMonthlyAmount(), termDue, emergencyDue);
                })
                .filter(line -> line.total().signum() != 0)
                .sorted(Comparator.comparing(CalculatedDemandLine::employeeCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private BigDecimal totalOf(List<CalculatedDemandLine> lines) {
        return lines.stream().map(CalculatedDemandLine::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private LoanDue dueFor(JciEccsMember member, JciEccsLoanProductCode productCode, HrmsPayrollCycle cycle) {
        return loanRepository.findFirstByMember_IdAndLoanProduct_ProductCodeAndStatusOrderByCreatedAtDesc(
                        member.getId(), productCode, JciEccsLoanStatus.ACTIVE)
                .flatMap(loan -> scheduleRepository.findByLoan_IdAndCycle_Id(loan.getId(), cycle.getId())
                        .map(schedule -> new LoanDue(loan, schedule)))
                .orElse(LoanDue.EMPTY);
    }

    private JciEccsCollectionBatchResponse toResponse(JciEccsCollectionBatch batch) {
        List<JciEccsCollectionDetailResponse> details = detailsFor(batch);
        return JciEccsCollectionBatchResponse.from(batch, details);
    }

    private List<JciEccsCollectionDetailResponse> detailsFor(JciEccsCollectionBatch batch) {
        List<JciEccsCollectionDetail> details = detailRepository.findByBatch_IdOrderByEmployeeIdAsc(batch.getId());
        Map<Long, Employee> employees = employeeRepository.findAllById(details.stream().map(JciEccsCollectionDetail::getEmployeeId).toList())
                .stream().collect(Collectors.toMap(Employee::getId, Function.identity()));
        return details.stream().map(detail -> JciEccsCollectionDetailResponse.from(detail,
                        employees.getOrDefault(detail.getEmployeeId(), employeeRepository.findByEmployeeCode(String.valueOf(detail.getEmployeeId())).orElse(null))))
                .sorted(Comparator.comparing(JciEccsCollectionDetailResponse::employeeCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
    }

    private Employee employeeFor(JciEccsMember member, Map<Long, Employee> employees) {
        Employee byId = employees.get(member.getEmployeeId());
        return byId != null ? byId : employeeRepository.findByEmployeeCode(String.valueOf(member.getEmployeeId())).orElse(null);
    }

    private record CalculatedDemandLine(JciEccsMember member, Employee employee, BigDecimal thriftAmount,
                                        LoanDue termDue, LoanDue emergencyDue) {
        Long employeeId() { return member.getEmployeeId(); }
        String employeeCode() { return employee == null ? String.valueOf(employeeId()) : employee.getEmployeeCode(); }
        BigDecimal total() {
            return thriftAmount.add(BigDecimal.valueOf(termDue.principal())).add(termDue.interest())
                    .add(BigDecimal.valueOf(emergencyDue.principal())).add(emergencyDue.interest());
        }
        JciEccsCollectionDetailResponse toResponse() {
            return new JciEccsCollectionDetailResponse(null, employeeId(), member.getId(),
                    employeeCode(), employee == null ? null : employee.getFullName(), member.getMembershipCode(), thriftAmount,
                    termDue.loan() == null ? null : termDue.loan().getId(), termDue.principal(), termDue.interest(),
                    emergencyDue.loan() == null ? null : emergencyDue.loan().getId(), emergencyDue.principal(), emergencyDue.interest(),
                    total(), in.gov.jci.hrms.entity.JciEccsDebitStatus.PENDING_DEBIT, BigDecimal.ZERO);
        }
    }

    private record LoanDue(JciEccsLoan loan, int principal, BigDecimal interest) {
        static final LoanDue EMPTY = new LoanDue(null, 0, BigDecimal.ZERO);

        LoanDue(JciEccsLoan loan, JciEccsLoanSchedule schedule) {
            this(loan, schedule.getPrincipalDue(), schedule.getInterestDue());
        }

        boolean isEmpty() {
            return loan == null;
        }
    }
}
