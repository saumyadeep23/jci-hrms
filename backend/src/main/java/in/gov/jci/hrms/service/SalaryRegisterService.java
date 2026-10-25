package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.SalaryRegisterFilter;
import in.gov.jci.hrms.dto.SalaryRegisterRowResponse;
import in.gov.jci.hrms.dto.SalaryRegisterQueryRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository;
import in.gov.jci.hrms.repository.SalaryHeadRepository;
import in.gov.jci.hrms.repository.StatutoryHeadRepository;
import in.gov.jci.hrms.repository.PostIncumbencyRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.LocalDate;

/**
 * Payroll Workspace Salary Register tab - cross-batch employee/month query over the same
 * payroll_monthly_records/payroll_monthly_head_items PayrollReportService itself reads, filtered by
 * Region (regional office), office, employee, month, calendar year, financial year, batch status, and
 * salary head. Same pragmatic Java-side filtering style as PayrollReportService (no native-SQL
 * report) - batch volume (one row per month) makes loading all batches first, then their records,
 * cheap enough that a Specification/Criteria query would be premature.
 */
@Service
@Transactional(readOnly = true)
public class SalaryRegisterService {

    /** Actual payroll heads rendered by the current regular-employee Jasper salary-slip template. */
    private static final Set<String> SALARY_SLIP_HEADS = Set.of(
            "BASIC", "CDA", "IDA", "HRA", "RMT_AREA_ALLOW", "TRANS_ALLOW", "PROC_ALLOW", "ADJ_EARN", "ENCASH_AMT", "CEA",
            "CPF", "ARR_CPF", "CPFLOAN_PRIN", "CPFLOAN_INT", "E_NPS", "P_TAX", "I_TAX", "REC_CLUB", "LWF", "CAR_USE",
            "GROUP_INS", "THRIFT_FUND", "TERMLOAN_PRIN", "TERMLOAN_INT", "EMCYLOAN_PRIN", "EMCYLOAN_INT", "NREFLOAN_PRIN", "NREFLOAN_INT");
    private static final Set<String> SALARY_SLIP_STATUTORY_HEADS = Set.of("JCPF", "PENSION", "J_NPS");

    /** /export is unpaginated by design (one CSV/XLSX file) but still capped, so a filter-less export can't try to render an unbounded sheet. */
    public static final int EXPORT_ROW_CAP = 5000;

    private final PayrollBatchRepository payrollBatchRepository;
    private final PayrollMonthlyRecordRepository recordRepository;
    private final PayrollMonthlyHeadItemRepository headItemRepository;
    private final PayrollMonthlyStatutoryItemRepository statutoryItemRepository;
    private final SalaryHeadRepository salaryHeadRepository;
    private final StatutoryHeadRepository statutoryHeadRepository;
    private final PostIncumbencyRepository postIncumbencyRepository;
    private final DepartmentalPurchaseCentreRepository departmentalPurchaseCentreRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;

    public SalaryRegisterService(PayrollBatchRepository payrollBatchRepository, PayrollMonthlyRecordRepository recordRepository,
                                  PayrollMonthlyHeadItemRepository headItemRepository,
                                  PayrollMonthlyStatutoryItemRepository statutoryItemRepository,
                                  SalaryHeadRepository salaryHeadRepository, StatutoryHeadRepository statutoryHeadRepository,
                                  PostIncumbencyRepository postIncumbencyRepository,
                                  DepartmentalPurchaseCentreRepository departmentalPurchaseCentreRepository,
                                  RegionalOfficeRepository regionalOfficeRepository) {
        this.payrollBatchRepository = payrollBatchRepository;
        this.recordRepository = recordRepository;
        this.headItemRepository = headItemRepository;
        this.statutoryItemRepository = statutoryItemRepository;
        this.salaryHeadRepository = salaryHeadRepository;
        this.statutoryHeadRepository = statutoryHeadRepository;
        this.postIncumbencyRepository = postIncumbencyRepository;
        this.departmentalPurchaseCentreRepository = departmentalPurchaseCentreRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
    }

    public Page<SalaryRegisterRowResponse> search(SalaryRegisterFilter filter, Pageable pageable) {
        List<SalaryRegisterRowResponse> all = queryAll(filter, Integer.MAX_VALUE);
        int start = Math.min((int) pageable.getOffset(), all.size());
        int end = Math.min(start + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(start, end), pageable, all.size());
    }

    public List<SalaryRegisterRowResponse> queryForExport(SalaryRegisterFilter filter) {
        return queryAll(filter, EXPORT_ROW_CAP);
    }

    public Page<SalaryRegisterRowResponse> search(SalaryRegisterQueryRequest request, Pageable pageable) {
        List<SalaryRegisterRowResponse> all = queryAll(request, Integer.MAX_VALUE);
        int start = Math.min((int) pageable.getOffset(), all.size());
        int end = Math.min(start + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(start, end), pageable, all.size());
    }

    public List<SalaryRegisterRowResponse> queryForExport(SalaryRegisterQueryRequest request) {
        return queryAll(request, EXPORT_ROW_CAP);
    }

    private List<SalaryRegisterRowResponse> queryAll(SalaryRegisterQueryRequest request, int cap) {
        Map<Integer, String> salaryColumns = salaryColumns();
        Map<Integer, String> statutoryColumns = statutoryColumns();
        int[] from = parseMonthYear(request.fromMonthYear());
        int[] to = parseMonthYear(request.toMonthYear());
        Set<String> officeCodes = request.regionalOfficeIds() == null ? Set.of() : request.regionalOfficeIds().stream()
                .filter(v -> v != null && !v.isBlank()).map(v -> v.toUpperCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
        List<String> components = request.salaryHeadComponents() == null ? List.of("ALL") : request.salaryHeadComponents();
        boolean allComponents = components.stream().anyMatch("ALL"::equalsIgnoreCase);
        List<PayrollBatch> batches = payrollBatchRepository.findAll().stream()
                .filter(b -> request.financialYear() == null || request.financialYear().isBlank() || request.financialYear().equals(b.getFinancialYear()))
                .filter(b -> withinRange(b.getSalYear(), b.getSalMonth(), from, to))
                .filter(b -> matchesStatus(b.getStatus().name(), request.batchStatus()))
                .toList();
        List<SalaryRegisterRowResponse> rows = new ArrayList<>();
        for (PayrollBatch batch : batches) for (PayrollMonthlyRecord record : recordRepository.findByBatch_Id(batch.getId())) {
            if (rows.size() >= cap) return rows;
            Employee employee = record.getEmployee();
            if (request.employeeId() != null && !request.employeeId().equals(employee.getId())) continue;
            String officeCode = employee.getRegionalOffice() == null ? null : employee.getRegionalOffice().getCode();
            if (!officeCodes.isEmpty() && (officeCode == null || !officeCodes.contains(officeCode.toUpperCase(Locale.ROOT)))) continue;
            BigDecimal selected = allComponents ? null : componentAmount(record, components);
            rows.add(SalaryRegisterRowResponse.from(batch, record, employee, placeOfPostingFor(employee, record), postHeldFor(employee.getId(), record), selected, allHeadAmounts(record, salaryColumns, statutoryColumns)));
        }
        return rows;
    }

    private int[] parseMonthYear(String value) {
        if (value == null || !value.matches("\\d{4}-(0[1-9]|1[0-2])")) return null;
        return new int[] { Integer.parseInt(value.substring(0, 4)), Integer.parseInt(value.substring(5, 7)) };
    }

    private boolean withinRange(int year, int month, int[] from, int[] to) {
        int value = year * 100 + month;
        return (from == null || value >= from[0] * 100 + from[1]) && (to == null || value <= to[0] * 100 + to[1]);
    }

    private boolean matchesStatus(String actual, String requested) {
        if (requested == null || requested.isBlank()) return true;
        return switch (requested.toUpperCase(Locale.ROOT)) {
            case "INITIATED" -> actual.equals("DRAFT") || actual.equals("CALCULATED");
            case "PENDING" -> actual.equals("HR_FINALIZED") || actual.equals("FINANCE_APPROVED");
            default -> actual.equalsIgnoreCase(requested);
        };
    }

    private BigDecimal componentAmount(PayrollMonthlyRecord record, List<String> components) {
        BigDecimal total = BigDecimal.ZERO;
        for (String component : components) {
            int[] heads = switch (component.toUpperCase(Locale.ROOT)) {
                case "BASIC" -> new int[] {1}; case "DA" -> new int[] {7, 8}; case "HRA" -> new int[] {9};
                case "TRANSPORT_ALLOWANCE" -> new int[] {10}; case "SPECIAL_ALLOWANCE" -> new int[] {18};
                case "ARREARS" -> new int[] {14, 24, 29, 61}; case "CPF" -> new int[] {27, 28, 29};
                case "NPS" -> new int[] {62}; case "INCOME_TAX" -> new int[] {40}; case "PROFESSIONAL_TAX" -> new int[] {49};
                case "WELFARE_CLUB" -> new int[] {42}; default -> new int[0];
            };
            for (int head : heads) total = total.add(headAmount(record, head));
            int[] statutory = switch (component.toUpperCase(Locale.ROOT)) {
                case "EMPLOYER_CPF" -> new int[] {1, 3, 11, 12}; case "EMPLOYER_EPS" -> new int[] {4, 13};
                case "EMPLOYER_NPS" -> new int[] {15}; default -> new int[0];
            };
            for (int head : statutory) total = total.add(statutoryItemRepository.findByRecord_TranId(record.getTranId()).stream()
                    .filter(item -> item.getStatHeadCount() == head).map(item -> item.getAmount()).findFirst().orElse(BigDecimal.ZERO));
        }
        return total;
    }

    private List<SalaryRegisterRowResponse> queryAll(SalaryRegisterFilter filter, int cap) {
        Map<Integer, String> salaryColumns = salaryColumns();
        Map<Integer, String> statutoryColumns = statutoryColumns();
        List<PayrollBatch> batches = payrollBatchRepository.findAll().stream()
                .filter(b -> filter.calendarYear() == null || b.getSalYear() == filter.calendarYear())
                .filter(b -> filter.month() == null || b.getSalMonth() == filter.month())
                .filter(b -> filter.financialYear() == null || filter.financialYear().equals(b.getFinancialYear()))
                .filter(b -> filter.batchStatus() == null || b.getStatus().name().equalsIgnoreCase(filter.batchStatus()))
                .toList();

        List<SalaryRegisterRowResponse> rows = new ArrayList<>();
        for (PayrollBatch batch : batches) {
            for (PayrollMonthlyRecord record : recordRepository.findByBatch_Id(batch.getId())) {
                if (rows.size() >= cap) {
                    return rows;
                }
                Employee employee = record.getEmployee();
                if (filter.employeeId() != null && !filter.employeeId().equals(employee.getId())) {
                    continue;
                }
                Long officeId = employee.getRegionalOffice() != null ? employee.getRegionalOffice().getId() : null;
                if (filter.regionalOfficeId() != null && !filter.regionalOfficeId().equals(officeId)) {
                    continue;
                }
                BigDecimal selectedHeadAmount = filter.salaryHead() != null ? headAmount(record, filter.salaryHead()) : null;
                rows.add(SalaryRegisterRowResponse.from(batch, record, employee, placeOfPostingFor(employee, record), postHeldFor(employee.getId(), record), selectedHeadAmount, allHeadAmounts(record, salaryColumns, statutoryColumns)));
            }
        }
        return rows;
    }

    private BigDecimal headAmount(PayrollMonthlyRecord record, int headCount) {
        return headItemRepository.findByRecord_TranId(record.getTranId()).stream()
                .filter(item -> item.getHeadCount() == headCount)
                .map(PayrollMonthlyHeadItem::getAmount)
                .findFirst().orElse(BigDecimal.ZERO);
    }

    private Map<Integer, String> salaryColumns() {
        return salaryHeadRepository.findAllByOrderByHeadCountAsc().stream()
                .filter(head -> SALARY_SLIP_HEADS.contains(head.getShortName()))
                .filter(head -> "REGULAR".equalsIgnoreCase(head.getApplicableFor()) || "BOTH".equalsIgnoreCase(head.getApplicableFor()))
                .collect(java.util.stream.Collectors.toMap(
                head -> head.getHeadCount(), head -> head.getShortName(), (first, ignored) -> first, LinkedHashMap::new));
    }

    private Map<Integer, String> statutoryColumns() {
        return statutoryHeadRepository.findAllByOrderByStatHeadCountAsc().stream()
                .filter(head -> SALARY_SLIP_STATUTORY_HEADS.contains(head.getStatHeadShortName()))
                .collect(java.util.stream.Collectors.toMap(
                head -> head.getStatHeadCount(), head -> "EMPLOYER_" + head.getStatHeadShortName(), (first, ignored) -> first, LinkedHashMap::new));
    }

    private Map<String, BigDecimal> allHeadAmounts(PayrollMonthlyRecord record, Map<Integer, String> salaryColumns,
                                                     Map<Integer, String> statutoryColumns) {
        Map<String, BigDecimal> amounts = new LinkedHashMap<>();
        salaryColumns.values().forEach(column -> amounts.put(column, BigDecimal.ZERO));
        statutoryColumns.values().forEach(column -> amounts.put(column, BigDecimal.ZERO));
        headItemRepository.findByRecord_TranId(record.getTranId()).forEach(item -> {
            String column = salaryColumns.get(item.getHeadCount());
            if (column != null) amounts.put(column, item.getAmount());
        });
        statutoryItemRepository.findByRecord_TranId(record.getTranId()).forEach(item -> {
            // The Salary Register's one Employer CPF column is the same business value shown
            // on the salary slip: regular JCPF (stat 3) plus Arrear_JCPF (stat 12).
            if (item.getStatHeadCount() == 3 || item.getStatHeadCount() == 12) {
                amounts.merge("EMPLOYER_JCPF", item.getAmount(), BigDecimal::add);
                return;
            }
            String column = statutoryColumns.get(item.getStatHeadCount());
            if (column != null) amounts.put(column, item.getAmount());
        });
        return amounts;
    }

    private String postHeldFor(Long employeeId, PayrollMonthlyRecord record) {
        LocalDate asOf = LocalDate.of(record.getYear(), record.getMonth(), 1).plusMonths(1).minusDays(1);
        return postIncumbencyRepository.findByEmployeeId(employeeId).stream()
                .filter(incumbency -> !incumbency.getStartDate().isAfter(asOf)
                        && (incumbency.getEndDate() == null || !incumbency.getEndDate().isBefore(asOf)))
                .max(java.util.Comparator.comparing(in.gov.jci.hrms.entity.PostIncumbency::getStartDate))
                .map(incumbency -> incumbency.getPost().getTitle()).orElse("—");
    }

    private String placeOfPostingFor(Employee employee, PayrollMonthlyRecord record) {
        String code = record.getLocCode();
        if (code != null && !code.isBlank()) {
            var dpc = departmentalPurchaseCentreRepository.findByCode(code).orElse(null);
            if (dpc != null) return dpc.getName() + " (" + dpc.getDpcType().name().replace('_', ' ') + ")";
            var office = regionalOfficeRepository.findByCode(code).orElse(null);
            if (office != null) return office.getName() + " (" + office.getOfficeType().name().replace('_', ' ') + ")";
        }
        if (employee.getDepartmentalPurchaseCentre() != null) {
            var dpc = employee.getDepartmentalPurchaseCentre();
            return dpc.getName() + " (" + dpc.getDpcType().name().replace('_', ' ') + ")";
        }
        if (employee.getRegionalOffice() != null) {
            var office = employee.getRegionalOffice();
            return office.getName() + " (" + office.getOfficeType().name().replace('_', ' ') + ")";
        }
        return "Not recorded";
    }
}
