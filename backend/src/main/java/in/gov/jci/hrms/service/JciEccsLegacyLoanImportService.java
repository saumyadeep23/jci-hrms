package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.JciEccsLegacyLoanImportResponse;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.HrmsPayrollCycle;
import in.gov.jci.hrms.entity.JciEccsLoan;
import in.gov.jci.hrms.entity.JciEccsLoanProduct;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsLoanRepayment;
import in.gov.jci.hrms.entity.JciEccsLoanStatus;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.entity.JciEccsRepaymentSource;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.JciEccsLoanProductRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepaymentRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsLoanScheduleRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Imports the agreed legacy workbook without changing its monetary history.  The import is all-or-nothing
 * and may safely be retried: an existing loan_issue_id is skipped and never gets duplicate ledger rows. */
@Service
public class JciEccsLegacyLoanImportService {

    private static final BigDecimal TERM_RATE = new BigDecimal("8.0000");
    private static final BigDecimal EMERGENCY_RATE = new BigDecimal("12.0000");

    private final EmployeeRepository employeeRepository;
    private final JciEccsMemberRepository memberRepository;
    private final JciEccsLoanProductRepository productRepository;
    private final JciEccsLoanRepository loanRepository;
    private final JciEccsLoanScheduleRepository scheduleRepository;
    private final JciEccsLoanRepaymentRepository repaymentRepository;
    private final JciEccsAmortizationService amortizationService;
    private final CycleResolverService cycleResolverService;

    public JciEccsLegacyLoanImportService(EmployeeRepository employeeRepository, JciEccsMemberRepository memberRepository,
                                            JciEccsLoanProductRepository productRepository, JciEccsLoanRepository loanRepository,
                                            JciEccsLoanScheduleRepository scheduleRepository,
                                            JciEccsLoanRepaymentRepository repaymentRepository,
                                            JciEccsAmortizationService amortizationService,
                                            CycleResolverService cycleResolverService) {
        this.employeeRepository = employeeRepository;
        this.memberRepository = memberRepository;
        this.productRepository = productRepository;
        this.loanRepository = loanRepository;
        this.scheduleRepository = scheduleRepository;
        this.repaymentRepository = repaymentRepository;
        this.amortizationService = amortizationService;
        this.cycleResolverService = cycleResolverService;
    }

    @Transactional
    public JciEccsLegacyLoanImportResponse importWorkbook(MultipartFile file, Long performedByEmployeeId) {
        if (file == null || file.isEmpty()) {
            throw new BusinessRuleViolationException("Select the legacy JCIECCS loan workbook before importing");
        }
        ImportData data = readWorkbook(file);
        int importedLoans = 0, skipped = 0, importedRepayments = 0;
        List<String> warnings = new ArrayList<>();
        Map<String, JciEccsLoanProduct> products = Map.of(
                "L001", requiredProduct(JciEccsLoanProductCode.TERM),
                "L002", requiredProduct(JciEccsLoanProductCode.EMERGENCY));

        for (LegacyLoan source : data.loans.values()) {
            if (loanRepository.findByLoanIssueId(source.loanIssueId).isPresent()) {
                skipped++;
                continue;
            }
            Installment installment = data.installments.get(source.loanIssueId);
            if (installment == null) {
                throw new BusinessRuleViolationException("Legacy loan " + source.loanIssueId + " has no principal installment record");
            }
            JciEccsLoanProduct product = products.get(source.loanCode);
            if (product == null) {
                throw new BusinessRuleViolationException("Legacy loan " + source.loanIssueId + " has unsupported loan code " + source.loanCode);
            }
            Employee employee = employeeRepository.findByEmployeeCode(source.employeeCode)
                    .orElseThrow(() -> new BusinessRuleViolationException("No HRMS employee found for legacy employee code " + source.employeeCode));
            JciEccsMember member = membershipFor(employee, source.employeeCode)
                    .orElseThrow(() -> new BusinessRuleViolationException("Employee " + source.employeeCode + " is not a JCIECCS member"));
            List<Recovery> recoveries = data.recoveries.getOrDefault(source.loanIssueId, List.of());
            BigDecimal recoveredPrincipal = recoveries.stream().map(Recovery::principal).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (recoveredPrincipal.compareTo(source.amount) > 0) {
                throw new BusinessRuleViolationException("Legacy loan " + source.loanIssueId + " has principal recovery above its issued amount");
            }
            BigDecimal outstanding = source.amount.subtract(recoveredPrincipal).setScale(2, RoundingMode.HALF_UP);
            HrmsPayrollCycle disbursementCycle = cycleResolverService.resolveForDate(source.issueDate);
            JciEccsLoan loan = new JciEccsLoan(member, product, source.loanIssueId, source.issueDate, source.issueDate,
                    source.issueDate, disbursementCycle, source.amount, source.amount, installment.count,
                    source.loanCode.equals("L001") ? TERM_RATE : EMERGENCY_RATE, installment.amount.intValueExact(), outstanding);
            loan.setLegacyImported(true);
            loan.setCreatedBy(performedByEmployeeId);
            if (outstanding.signum() == 0) {
                loan.setStatus(JciEccsLoanStatus.CLOSED);
                loan.setClosedDate(recoveries.isEmpty() ? source.issueDate : recoveries.get(recoveries.size() - 1).paymentDate);
                loan.setClosureReason("LEGACY_IMPORT_FULLY_RECOVERED");
            }
            loan = loanRepository.saveAndFlush(loan);
            HrmsPayrollCycle firstRepaymentCycle = cycleResolverService.repaymentStartCycle(
                    product.isRepaymentStartsInDisbursementCycle(), disbursementCycle);
            // The confirmed legacy rule applies the stated rate to each month's opening balance.  It has
            // no special doubled first-month Emergency charge.
            List<in.gov.jci.hrms.entity.JciEccsLoanSchedule> schedule = scheduleRepository.saveAll(
                    amortizationService.generateSchedule(loan, firstRepaymentCycle, false));
            Map<String, in.gov.jci.hrms.entity.JciEccsLoanSchedule> scheduleByCycle = new HashMap<>();
            for (var installmentRow : schedule) {
                scheduleByCycle.put(installmentRow.getCycle().getCycleCode(), installmentRow);
                if (installmentRow.getCycle().getPeriodEnd().isBefore(LocalDate.now())) {
                    installmentRow.setStatus(in.gov.jci.hrms.entity.JciEccsScheduleStatus.OVERDUE);
                }
            }
            for (Recovery recovery : recoveries) {
                // MONTH/YEAR in the legacy register is the payroll deduction period.  The posting date is
                // its last calendar day, which must not shift the cycle into the following 26th–25th window.
                HrmsPayrollCycle paymentCycle = cycleResolverService.resolveForYearMonth(recovery.cycleMonth.getYear(), recovery.cycleMonth.getMonthValue());
                var scheduleRow = scheduleByCycle.get(recovery.cycleMonth.toString());
                if (scheduleRow == null) throw new BusinessRuleViolationException("No schedule installment matches legacy recovery period " + recovery.cycleMonth + " for " + source.loanIssueId);
                scheduleRow.setPrincipalPaid(scheduleRow.getPrincipalPaid().add(recovery.principal));
                scheduleRow.setInterestPaid(scheduleRow.getInterestPaid().add(recovery.interest));
                boolean paid = scheduleRow.getPrincipalPaid().compareTo(BigDecimal.valueOf(scheduleRow.getPrincipalDue())) >= 0
                        && scheduleRow.getInterestPaid().compareTo(scheduleRow.getInterestDue()) >= 0;
                scheduleRow.setStatus(paid ? in.gov.jci.hrms.entity.JciEccsScheduleStatus.PAID : in.gov.jci.hrms.entity.JciEccsScheduleStatus.PARTIAL);
                repaymentRepository.save(new JciEccsLoanRepayment(loan, scheduleRow, null, employee.getId(), recovery.paymentDate,
                        paymentCycle, recovery.cash ? JciEccsRepaymentSource.CASH : JciEccsRepaymentSource.PAYROLL,
                        "LEGACY:" + source.loanIssueId + ":" + recovery.paymentDate, recovery.principal, recovery.interest,
                        "Imported from legacy JCIECCS recovery register"));
                importedRepayments++;
            }
            scheduleRepository.saveAll(schedule);
            if (installment.amount.remainder(BigDecimal.TEN).signum() != 0) {
                warnings.add(source.loanIssueId + " retains legacy EMI ₹" + installment.amount.toPlainString() + "; new loans require ₹10 multiples.");
            }
            importedLoans++;
        }
        return new JciEccsLegacyLoanImportResponse(importedLoans, skipped, importedRepayments, List.copyOf(warnings));
    }

    private JciEccsLoanProduct requiredProduct(JciEccsLoanProductCode code) {
        return productRepository.findByProductCode(code)
                .orElseThrow(() -> new BusinessRuleViolationException("JCIECCS product " + code + " is not configured"));
    }

    private Optional<JciEccsMember> membershipFor(Employee employee, String legacyEmployeeCode) {
        Optional<JciEccsMember> current = memberRepository.findByEmployeeId(employee.getId());
        return current.isPresent() ? current : memberRepository.findByEmployeeId(Long.parseLong(legacyEmployeeCode));
    }

    private ImportData readWorkbook(MultipartFile file) {
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet master = requiredSheet(workbook, "LOAN_ISSUE_MASTER");
            Sheet installments = requiredSheet(workbook, "LOAN_ISSUE_INSTALL_DETAILS");
            Sheet transactions = requiredSheet(workbook, "LOAN_TRAN_DETAILS");
            Map<String, LegacyLoan> loans = new LinkedHashMap<>();
            for (int row = 1; row <= master.getLastRowNum(); row++) {
                Row r = master.getRow(row); if (blank(r)) continue;
                String id = text(r, 0); String code = text(r, 2).toUpperCase(Locale.ROOT);
                if (id.isBlank() || !List.of("L001", "L002").contains(code)) throw malformed("LOAN_ISSUE_MASTER", row + 1);
                if (loans.putIfAbsent(id, new LegacyLoan(id, text(r, 1), code, date(r, 3), money(r, 4))) != null)
                    throw new BusinessRuleViolationException("Duplicate legacy loan issue ID " + id);
            }
            Map<String, Installment> details = new HashMap<>();
            for (int row = 1; row <= installments.getLastRowNum(); row++) {
                Row r = installments.getRow(row); if (blank(r)) continue;
                if (!"P".equalsIgnoreCase(text(r, 1))) continue;
                String id = text(r, 0);
                if (!loans.containsKey(id) || details.putIfAbsent(id, new Installment(integer(r, 2), money(r, 3))) != null)
                    throw malformed("LOAN_ISSUE_INSTALL_DETAILS", row + 1);
            }
            Map<String, Map<YearMonth, RecoveryAccumulator>> accumulated = new HashMap<>();
            for (int row = 1; row <= transactions.getLastRowNum(); row++) {
                Row r = transactions.getRow(row); if (blank(r)) continue;
                String id = text(r, 0); if (!loans.containsKey(id)) throw malformed("LOAN_TRAN_DETAILS", row + 1);
                YearMonth month = YearMonth.of(integer(r, 2), integer(r, 1));
                RecoveryAccumulator value = accumulated.computeIfAbsent(id, ignored -> new HashMap<>())
                        .computeIfAbsent(month, ignored -> new RecoveryAccumulator());
                BigDecimal paid = money(r, 4);
                if ("P".equalsIgnoreCase(text(r, 3))) value.principal = value.principal.add(paid);
                else if ("I".equalsIgnoreCase(text(r, 3))) value.interest = value.interest.add(paid);
                else throw malformed("LOAN_TRAN_DETAILS", row + 1);
                value.cash |= integer(r, 6) != 0;
            }
            Map<String, List<Recovery>> recoveries = new HashMap<>();
            accumulated.forEach((id, values) -> recoveries.put(id, values.entrySet().stream()
                    .map(e -> new Recovery(e.getKey().atEndOfMonth(), e.getKey(), e.getValue().principal, e.getValue().interest, e.getValue().cash))
                    .sorted(Comparator.comparing(Recovery::paymentDate)).toList()));
            return new ImportData(loans, details, recoveries);
        } catch (IOException e) {
            throw new BusinessRuleViolationException("The selected file could not be read as an Excel workbook");
        }
    }

    private static Sheet requiredSheet(Workbook workbook, String name) { Sheet sheet = workbook.getSheet(name); if (sheet == null) throw new BusinessRuleViolationException("Workbook is missing sheet " + name); return sheet; }
    private static boolean blank(Row row) { return row == null || text(row, 0).isBlank(); }
    private static String text(Row row, int index) { return new DataFormatter().formatCellValue(row.getCell(index)).trim(); }
    private static int integer(Row row, int index) { try { return new BigDecimal(text(row, index)).intValueExact(); } catch (RuntimeException e) { throw malformed("workbook", row.getRowNum() + 1); } }
    private static BigDecimal money(Row row, int index) { try { BigDecimal value = new BigDecimal(text(row, index).replace(",", "")); if (value.signum() < 0) throw malformed("workbook", row.getRowNum() + 1); return value.setScale(2, RoundingMode.HALF_UP); } catch (RuntimeException e) { throw malformed("workbook", row.getRowNum() + 1); } }
    private static LocalDate date(Row row, int index) { try { return row.getCell(index).getDateCellValue().toInstant().atZone(ZoneId.systemDefault()).toLocalDate(); } catch (RuntimeException e) { throw malformed("workbook", row.getRowNum() + 1); } }
    private static BusinessRuleViolationException malformed(String sheet, int row) { return new BusinessRuleViolationException("Invalid " + sheet + " data at row " + row); }

    private record ImportData(Map<String, LegacyLoan> loans, Map<String, Installment> installments, Map<String, List<Recovery>> recoveries) { }
    private record LegacyLoan(String loanIssueId, String employeeCode, String loanCode, LocalDate issueDate, BigDecimal amount) { }
    private record Installment(int count, BigDecimal amount) { }
    private record Recovery(LocalDate paymentDate, YearMonth cycleMonth, BigDecimal principal, BigDecimal interest, boolean cash) { }
    private static final class RecoveryAccumulator { private BigDecimal principal = BigDecimal.ZERO; private BigDecimal interest = BigDecimal.ZERO; private boolean cash; }
}
