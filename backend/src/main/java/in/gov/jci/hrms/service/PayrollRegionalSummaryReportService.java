package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TabularReportResponse;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyHeadItem;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.PayrollMonthlyStatutoryItem;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.security.RbacPermission;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Regional Office payroll summary.  The supplied legacy JRXML used an Oracle query against the
 * retired payroll database.  This service deliberately supplies the template with a map data
 * source built from HRMS' immutable monthly payroll records, preserving the values which were
 * actually calculated for the selected month.
 */
@Service
@Transactional(readOnly = true)
public class PayrollRegionalSummaryReportService {
    private static final List<String> COLUMNS = List.of("Regional Office", "Employees", "Basic", "DA", "HRA", "Gross", "Deductions", "Net Payment");
    private static final List<String> REPORT_FIELDS = List.of("BASIC", "PP_SPL_PAY", "DA", "ARR_DA", "HRA", "SPL_DUTY_ALLOW", "TRANS_ALLOW", "PROC_ALLOW", "WASH_ALLOW", "ENCASH_AMT", "CEA", "SPL_CHG_ALLOW", "ADJ_EARN", "SPL_EARN_1", "CPF", "E_NPS", "CPF_LOAN", "P_TAX", "I_TAX", "GROUP_INS", "REC_CLUB", "LWF", "CO_OPERATIVE", "CAR_USE", "THRIFT_FUND", "TERM_LOAN", "EMCY_LOAN", "NREF_LOAN", "JCPF", "PENSION", "J_NPS", "GROSS", "TOT_DEDUC", "NET_PAY");
    private final PayrollBatchRepository batches;
    private final PayrollMonthlyRecordRepository records;
    private final PayrollMonthlyHeadItemRepository headItems;
    private final PayrollMonthlyStatutoryItemRepository statutoryItems;
    private final RegionalOfficeRepository offices;
    private final DepartmentalPurchaseCentreRepository dpcs;
    private final RbacSecurity rbac;
    private final JasperReport report;

    public PayrollRegionalSummaryReportService(PayrollBatchRepository batches, PayrollMonthlyRecordRepository records,
                                               PayrollMonthlyHeadItemRepository headItems, PayrollMonthlyStatutoryItemRepository statutoryItems, RegionalOfficeRepository offices,
                                               DepartmentalPurchaseCentreRepository dpcs, RbacSecurity rbac) {
        this.batches = batches;
        this.records = records;
        this.headItems = headItems;
        this.statutoryItems = statutoryItems;
        this.offices = offices;
        this.dpcs = dpcs;
        this.rbac = rbac;
        try {
            report = JasperCompileManager.compileReport(new ClassPathResource("reports/payroll-summary/RO_WISE_SUMMARY.jrxml").getInputStream());
        } catch (Exception ex) {
            throw new IllegalStateException("Could not compile the Regional Office payroll summary template", ex);
        }
    }

    public Page<Map<String, Object>> view(int year, int month, Long regionalOfficeId, Pageable pageable, Authentication authentication) {
        List<Map<String, Object>> rows = rows(year, month, regionalOfficeId, authentication);
        int start = Math.min((int) pageable.getOffset(), rows.size());
        int end = Math.min(start + pageable.getPageSize(), rows.size());
        return new PageImpl<>(rows.subList(start, end), pageable, rows.size());
    }

    public byte[] pdf(int year, int month, Long regionalOfficeId, String downloadedBy, Authentication authentication) {
        List<Map<String, Object>> rows = rows(year, month, regionalOfficeId, authentication);
        // Jasper allows a null parameter, whereas Map.of does not.  A legacy user record can
        // legitimately lack a display name/designation, so keep report generation resilient.
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("REPORT_MONTH", Month.of(month).name().substring(0, 1) + Month.of(month).name().substring(1).toLowerCase());
        parameters.put("REPORT_YEAR", String.valueOf(year));
        parameters.put("REGIONAL_OFFICE", regionalOfficeId == null ? "All Regional Offices" : offices.findById(regionalOfficeId).map(RegionalOffice::getName).orElse("Selected Regional Office"));
        parameters.put("DOWNLOADED_BY", downloadedBy == null || downloadedBy.isBlank() ? "Downloaded from JCI HRMS" : downloadedBy);
        try {
            List<Map<String, ?>> jasperRows = new ArrayList<>(rows);
            // The legacy report ends a consolidated run with its own Grand Total statement.
            // Keep the interactive page list limited to individual regional offices, while the
            // downloadable report preserves that final, auditable total page.
            if (regionalOfficeId == null && rows.size() > 1) {
                jasperRows.add(grandTotal(rows));
            }
            JasperPrint print = JasperFillManager.fillReport(report, parameters, new JRMapCollectionDataSource(jasperRows));
            return JasperExportManager.exportReportToPdf(print);
        } catch (Exception ex) {
            throw new IllegalStateException("Could not render the Regional Office payroll summary: " + ex.getMessage(), ex);
        }
    }

    public TabularReportResponse tabular(int year, int month, Long regionalOfficeId, Authentication authentication) {
        List<Map<String, Object>> rows = rows(year, month, regionalOfficeId, authentication);
        return new TabularReportResponse(COLUMNS, rows, rows.size());
    }

    /**
     * Office-access scope enforcement (VAPT VRA-H1): resolves the caller's authorised office set
     * once per call and filters BEFORE rows enter {@code grouped} - i.e. before pagination (view())
     * and before the Grand-Total aggregation (pdf()), not after. A caller with no office-scoped
     * PAYROLL_VIEW grant at all is denied outright; an explicit regionalOfficeId outside the
     * resolved set is denied rather than silently narrowed or silently widened (consistent with
     * "explicit requests for inaccessible offices must be denied", unlike the Employee Directory
     * list below, which returns an empty page instead - documented divergence, not an oversight).
     */
    private List<Map<String, Object>> rows(int year, int month, Long regionalOfficeId, Authentication authentication) {
        ScopedAccess access = rbac.resolveScopedAccess(authentication, RbacPermission.PAYROLL_VIEW);
        if (access instanceof ScopedAccess.None) {
            throw new AccessDeniedException("No office-scoped PAYROLL_VIEW grant covers any Regional Office");
        }
        if (regionalOfficeId != null && access instanceof ScopedAccess.Offices scoped
                && !scoped.officeIds().contains(regionalOfficeId)) {
            throw new AccessDeniedException("Regional Office " + regionalOfficeId + " is outside the caller's authorised scope");
        }
        PayrollBatch batch = batches.findBySalMonthAndSalYear(month, year)
                .orElseThrow(() -> new MasterDataNotFoundException("Payroll Batch for " + month + "/" + year, 0L));
        RegionalOffice selected = regionalOfficeId == null ? null : offices.findById(regionalOfficeId)
                .orElseThrow(() -> new MasterDataNotFoundException("Regional Office", regionalOfficeId));
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (PayrollMonthlyRecord record : records.findByBatch_Id(batch.getId())) {
            RegionalOffice office = officeFor(record);
            if (selected != null && (office == null || !selected.getCode().equalsIgnoreCase(office.getCode()))) continue;
            if (!authorised(access, office)) continue;
            String name = office == null ? "Unassigned / legacy location" : office.getName();
            Map<String, Object> row = grouped.computeIfAbsent(name, ignored -> emptyRow(name, office == null ? null : office.getCode()));
            add(row, "Employees", BigDecimal.ONE);
            add(row, "Basic", head(record, 1));
            add(row, "DA", head(record, 7).add(head(record, 8)));
            add(row, "HRA", head(record, 9));
            add(row, "Gross", zero(record.getGrossAmount()));
            add(row, "Deductions", zero(record.getTotalDeductions()));
            add(row, "Net Payment", zero(record.getNetAmount()));
            add(row, "BASIC", head(record, 1));
            add(row, "PP_SPL_PAY", head(record, 2).add(head(record, 3)));
            add(row, "DA", head(record, 7).add(head(record, 8)));
            add(row, "ARR_DA", head(record, 14));
            add(row, "HRA", head(record, 9));
            // This legacy report slot mirrors the salary slip's remote-area allowance field.
            // Special/charge allowance belongs exclusively to SPL_CHG_ALLOW below.
            add(row, "SPL_DUTY_ALLOW", head(record, 21));
            add(row, "TRANS_ALLOW", head(record, 10).add(head(record, 24)));
            add(row, "PROC_ALLOW", head(record, 16));
            add(row, "WASH_ALLOW", head(record, 11));
            add(row, "ENCASH_AMT", head(record, 20));
            add(row, "CEA", head(record, 22));
            add(row, "SPL_CHG_ALLOW", head(record, 18));
            add(row, "ADJ_EARN", head(record, 17));
            add(row, "CPF", head(record, 27).add(head(record, 29)));
            add(row, "E_NPS", head(record, 62));
            add(row, "CPF_LOAN", head(record, 30).add(head(record, 31)));
            add(row, "P_TAX", head(record, 49));
            add(row, "I_TAX", head(record, 40));
            add(row, "GROUP_INS", head(record, 45));
            add(row, "REC_CLUB", head(record, 42));
            add(row, "LWF", head(record, 43));
            add(row, "CO_OPERATIVE", head(record, 46));
            add(row, "CAR_USE", head(record, 44));
            add(row, "THRIFT_FUND", head(record, 47));
            add(row, "TERM_LOAN", head(record, 52).add(head(record, 53)));
            add(row, "EMCY_LOAN", head(record, 54).add(head(record, 55)));
            add(row, "NREF_LOAN", head(record, 51).add(head(record, 56)));
            // Employer CPF on the statement is regular JCPF (3) together with Arrear_JCPF (12).
            add(row, "JCPF", statutory(record, 3).add(statutory(record, 12)));
            add(row, "PENSION", statutory(record, 4));
            add(row, "J_NPS", statutory(record, 15));
            add(row, "GROSS", zero(record.getGrossAmount()));
            add(row, "TOT_DEDUC", zero(record.getTotalDeductions()));
            add(row, "NET_PAY", zero(record.getNetAmount()));
        }
        return grouped.values().stream().sorted(Comparator.comparing(row -> row.get("Regional Office").toString())).toList();
    }

    private Map<String, Object> grandTotal(List<Map<String, Object>> regionalRows) {
        Map<String, Object> total = emptyRow("Grand Total", null);
        total.put("RO_LABEL", "GRAND TOTAL");
        for (Map<String, Object> row : regionalRows) {
            for (Map.Entry<String, Object> entry : row.entrySet()) {
                if (entry.getValue() instanceof BigDecimal amount) {
                    add(total, entry.getKey(), amount);
                }
            }
        }
        return total;
    }

    /** Unassigned/legacy-location rows (office == null) are excluded for an Offices-scoped caller - an
     * unresolvable office can't be proven to be in scope, so it fails closed, same as everywhere else. */
    private boolean authorised(ScopedAccess access, RegionalOffice office) {
        if (access instanceof ScopedAccess.AllJci) {
            return true;
        }
        if (access instanceof ScopedAccess.Offices scoped) {
            return office != null && scoped.officeIds().contains(office.getId());
        }
        return false;
    }

    private RegionalOffice officeFor(PayrollMonthlyRecord record) {
        String code = record.getLocCode();
        if (code != null && !code.isBlank()) {
            RegionalOffice direct = offices.findByCode(code).orElse(null);
            if (direct != null) return direct;
            DepartmentalPurchaseCentre dpc = dpcs.findByCode(code).orElse(null);
            if (dpc != null) return dpc.getRegionalOffice();
        }
        return record.getEmployee().getRegionalOffice();
    }

    private Map<String, Object> emptyRow(String office, String officeCode) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("Regional Office", office);
        row.put("RO_LABEL", (officeCode == null ? "" : officeCode + "-") + office + " Total");
        for (String column : COLUMNS.subList(1, COLUMNS.size())) row.put(column, BigDecimal.ZERO);
        for (String field : REPORT_FIELDS) row.put(field, BigDecimal.ZERO);
        return row;
    }

    private void add(Map<String, Object> row, String key, BigDecimal amount) {
        row.put(key, ((BigDecimal) row.get(key)).add(amount));
    }

    private BigDecimal head(PayrollMonthlyRecord record, int count) {
        return headItems.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getHeadCount() == count)
                .map(PayrollMonthlyHeadItem::getAmount).findFirst().orElse(BigDecimal.ZERO);
    }

    private BigDecimal statutory(PayrollMonthlyRecord record, int count) {
        return statutoryItems.findByRecord_TranId(record.getTranId()).stream().filter(item -> item.getStatHeadCount() == count)
                .map(PayrollMonthlyStatutoryItem::getAmount).findFirst().orElse(BigDecimal.ZERO);
    }

    private BigDecimal zero(BigDecimal amount) { return amount == null ? BigDecimal.ZERO : amount; }
}
