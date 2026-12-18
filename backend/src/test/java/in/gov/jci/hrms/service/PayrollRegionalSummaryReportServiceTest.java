package in.gov.jci.hrms.service;

import org.junit.jupiter.api.Test;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;

import in.gov.jci.hrms.entity.PayrollBatch;
import in.gov.jci.hrms.entity.PayrollMonthlyRecord;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.PayrollBatchRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyHeadItemRepository;
import in.gov.jci.hrms.repository.PayrollMonthlyRecordRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import in.gov.jci.hrms.security.RbacSecurity;
import in.gov.jci.hrms.security.ScopedAccess;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;

class PayrollRegionalSummaryReportServiceTest {

    @Test
    void octoberSpecialChargeAllowanceUsesHead18ExactlyOnceAndDoesNotUseTeaAllowance() {
        var batches = mock(PayrollBatchRepository.class);
        var records = mock(PayrollMonthlyRecordRepository.class);
        var heads = mock(PayrollMonthlyHeadItemRepository.class);
        var stats = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        var offices = mock(RegionalOfficeRepository.class);
        var rbac = mock(RbacSecurity.class);
        var batch = mock(PayrollBatch.class);
        var record = mock(PayrollMonthlyRecord.class);
        var office = mock(RegionalOffice.class);
        when(batch.getId()).thenReturn(1L);
        when(batches.findBySalMonthAndSalYear(10, 2026)).thenReturn(Optional.of(batch));
        when(records.findByBatch_Id(1L)).thenReturn(List.of(record));
        when(record.getTranId()).thenReturn(10L); when(record.getLocCode()).thenReturn("HO");
        when(offices.findByCode("HO")).thenReturn(Optional.of(office));
        when(office.getId()).thenReturn(1L); when(office.getCode()).thenReturn("HO"); when(office.getName()).thenReturn("Head Office");
        when(rbac.resolveScopedAccess(any(),eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.allJci());
        when(heads.findByRecord_TranId(10L)).thenReturn(List.of(
                new in.gov.jci.hrms.entity.PayrollMonthlyHeadItem(null,18,new BigDecimal("1234.56")),
                new in.gov.jci.hrms.entity.PayrollMonthlyHeadItem(null,19,new BigDecimal("999.99")),
                new in.gov.jci.hrms.entity.PayrollMonthlyHeadItem(null,21,new BigDecimal("250"))));
        var service = new PayrollRegionalSummaryReportService(batches,records,heads,stats,offices,mock(DepartmentalPurchaseCentreRepository.class),rbac);
        var row=service.tabular(2026,10,null,null).rows().get(0);
        assertThat(row.get("SPL_CHG_ALLOW")).isEqualTo(new BigDecimal("1234.56"));
        assertThat(row.get("SPL_DUTY_ALLOW")).isEqualTo(new BigDecimal("250"));
    }

    @Test
    void suppliedRegionalSummaryTemplateCompilesWithoutALegacyDatabaseConnection() {
        assertDoesNotThrow(() -> new PayrollRegionalSummaryReportService(null, null, null, null, null, null, null));
    }

    @Test
    void templateFillsAndExportsAPdfWithHrmsMapData() {
        assertDoesNotThrow(() -> {
            var report = JasperCompileManager.compileReport(new ClassPathResource("reports/payroll-summary/RO_WISE_SUMMARY.jrxml").getInputStream());
            var row = Map.<String, Object>of("Regional Office", "Head Office Kolkata", "Employees", BigDecimal.ONE,
                    "Basic", BigDecimal.TEN, "DA", BigDecimal.TEN, "HRA", BigDecimal.TEN, "Gross", BigDecimal.valueOf(30),
                    "Deductions", BigDecimal.ZERO, "Net Payment", BigDecimal.valueOf(30));
            Map<String, Object> parameters = new HashMap<>(Map.of("REPORT_MONTH", "September", "REPORT_YEAR", "2026", "REGIONAL_OFFICE", "All Regional Offices", "DOWNLOADED_BY", "Downloaded from JCI HRMS | By Test Officer, Manager | On 18-10-2026 10:30:00 IST"));
            var print = JasperFillManager.fillReport(report, parameters, new JRMapCollectionDataSource(List.of(row)));
            JasperExportManager.exportReportToPdf(print);
        });
    }

    @Test
    void serviceExportsPdfEvenWhenTheAuditUserValueIsMissing() {
        PayrollBatchRepository batches = mock(PayrollBatchRepository.class);
        PayrollMonthlyRecordRepository records = mock(PayrollMonthlyRecordRepository.class);
        PayrollMonthlyHeadItemRepository heads = mock(PayrollMonthlyHeadItemRepository.class);
        var statutoryHeads = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        RegionalOfficeRepository offices = mock(RegionalOfficeRepository.class);
        DepartmentalPurchaseCentreRepository dpcs = mock(DepartmentalPurchaseCentreRepository.class);
        RbacSecurity rbac = mock(RbacSecurity.class);
        when(rbac.resolveScopedAccess(any(), eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.allJci());
        PayrollBatch batch = mock(PayrollBatch.class);
        PayrollMonthlyRecord record = mock(PayrollMonthlyRecord.class);
        RegionalOffice office = mock(RegionalOffice.class);
        when(batch.getId()).thenReturn(1L);
        when(batches.findBySalMonthAndSalYear(9, 2026)).thenReturn(Optional.of(batch));
        when(records.findByBatch_Id(1L)).thenReturn(List.of(record));
        when(record.getLocCode()).thenReturn("RO-KOL");
        when(offices.findByCode("RO-KOL")).thenReturn(Optional.of(office));
        when(office.getName()).thenReturn("Head Office Kolkata");
        when(record.getTranId()).thenReturn(10L);
        when(heads.findByRecord_TranId(10L)).thenReturn(List.of());
        when(statutoryHeads.findByRecord_TranId(10L)).thenReturn(List.of());
        when(record.getGrossAmount()).thenReturn(BigDecimal.valueOf(30));
        when(record.getTotalDeductions()).thenReturn(BigDecimal.ZERO);
        when(record.getNetAmount()).thenReturn(BigDecimal.valueOf(30));

        byte[] pdf = new PayrollRegionalSummaryReportService(batches, records, heads, statutoryHeads, offices, dpcs, rbac).pdf(2026, 9, null, null, null);

        org.junit.jupiter.api.Assertions.assertTrue(pdf.length > 4);
        org.junit.jupiter.api.Assertions.assertEquals("%PDF", new String(pdf, 0, 4));
    }

    // ---- Office-access scope enforcement (VAPT VRA-H1) ---------------------------------------------

    private PayrollRegionalSummaryReportService twoOfficeFixture(PayrollBatchRepository batches, PayrollMonthlyRecordRepository records,
            PayrollMonthlyHeadItemRepository heads, in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository statutoryHeads,
            RegionalOfficeRepository offices, RbacSecurity rbac, RegionalOffice officeA, RegionalOffice officeB) {
        PayrollBatch batch = mock(PayrollBatch.class);
        when(batch.getId()).thenReturn(1L);
        when(batches.findBySalMonthAndSalYear(9, 2026)).thenReturn(Optional.of(batch));

        PayrollMonthlyRecord recordA = mock(PayrollMonthlyRecord.class);
        when(recordA.getLocCode()).thenReturn("RO-A");
        when(recordA.getTranId()).thenReturn(10L);
        when(recordA.getGrossAmount()).thenReturn(BigDecimal.TEN);
        when(recordA.getTotalDeductions()).thenReturn(BigDecimal.ONE);
        when(recordA.getNetAmount()).thenReturn(BigDecimal.valueOf(9));

        PayrollMonthlyRecord recordB = mock(PayrollMonthlyRecord.class);
        when(recordB.getLocCode()).thenReturn("RO-B");
        when(recordB.getTranId()).thenReturn(20L);
        when(recordB.getGrossAmount()).thenReturn(BigDecimal.valueOf(50));
        when(recordB.getTotalDeductions()).thenReturn(BigDecimal.valueOf(5));
        when(recordB.getNetAmount()).thenReturn(BigDecimal.valueOf(45));

        lenient().when(records.findByBatch_Id(1L)).thenReturn(List.of(recordA, recordB));
        lenient().when(offices.findByCode("RO-A")).thenReturn(Optional.of(officeA));
        lenient().when(offices.findByCode("RO-B")).thenReturn(Optional.of(officeB));
        lenient().when(heads.findByRecord_TranId(anyLong())).thenReturn(List.of());
        lenient().when(statutoryHeads.findByRecord_TranId(anyLong())).thenReturn(List.of());
        return new PayrollRegionalSummaryReportService(batches, records, heads, statutoryHeads, offices, mock(DepartmentalPurchaseCentreRepository.class), rbac);
    }

    @Test
    void tabular_noScopedAccess_throwsAccessDenied() {
        PayrollBatchRepository batches = mock(PayrollBatchRepository.class);
        PayrollMonthlyRecordRepository records = mock(PayrollMonthlyRecordRepository.class);
        PayrollMonthlyHeadItemRepository heads = mock(PayrollMonthlyHeadItemRepository.class);
        var statutoryHeads = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        RegionalOfficeRepository offices = mock(RegionalOfficeRepository.class);
        RbacSecurity rbac = mock(RbacSecurity.class);
        when(rbac.resolveScopedAccess(any(), eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.none());

        PayrollRegionalSummaryReportService service = new PayrollRegionalSummaryReportService(
                batches, records, heads, statutoryHeads, offices, mock(DepartmentalPurchaseCentreRepository.class), rbac);

        assertThrows(AccessDeniedException.class, () -> service.tabular(2026, 9, null, null));
    }

    @Test
    void tabular_explicitRegionalOfficeOutsideScope_throwsAccessDenied() {
        PayrollBatchRepository batches = mock(PayrollBatchRepository.class);
        PayrollMonthlyRecordRepository records = mock(PayrollMonthlyRecordRepository.class);
        PayrollMonthlyHeadItemRepository heads = mock(PayrollMonthlyHeadItemRepository.class);
        var statutoryHeads = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        RegionalOfficeRepository offices = mock(RegionalOfficeRepository.class);
        RbacSecurity rbac = mock(RbacSecurity.class);
        when(rbac.resolveScopedAccess(any(), eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.offices(Set.of(1L)));

        PayrollRegionalSummaryReportService service = new PayrollRegionalSummaryReportService(
                batches, records, heads, statutoryHeads, offices, mock(DepartmentalPurchaseCentreRepository.class), rbac);

        assertThrows(AccessDeniedException.class, () -> service.tabular(2026, 9, 999L, null));
    }

    @Test
    void tabular_officeScoped_onlyIncludesTheAuthorisedOfficesRow_notTheOtherOffice() {
        PayrollBatchRepository batches = mock(PayrollBatchRepository.class);
        PayrollMonthlyRecordRepository records = mock(PayrollMonthlyRecordRepository.class);
        PayrollMonthlyHeadItemRepository heads = mock(PayrollMonthlyHeadItemRepository.class);
        var statutoryHeads = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        RegionalOfficeRepository offices = mock(RegionalOfficeRepository.class);
        RbacSecurity rbac = mock(RbacSecurity.class);
        RegionalOffice officeA = mock(RegionalOffice.class);
        when(officeA.getId()).thenReturn(1L); lenient().when(officeA.getCode()).thenReturn("RO-A"); lenient().when(officeA.getName()).thenReturn("Office A");
        RegionalOffice officeB = mock(RegionalOffice.class);
        lenient().when(officeB.getId()).thenReturn(2L); lenient().when(officeB.getCode()).thenReturn("RO-B"); lenient().when(officeB.getName()).thenReturn("Office B");
        when(rbac.resolveScopedAccess(any(), eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.offices(Set.of(1L)));

        PayrollRegionalSummaryReportService service = twoOfficeFixture(batches, records, heads, statutoryHeads, offices, rbac, officeA, officeB);

        var result = service.tabular(2026, 9, null, null);

        assertThat(result.rows()).hasSize(1);
        assertThat(result.rows().get(0).get("Regional Office")).isEqualTo("Office A");
    }

    @Test
    void tabular_allJci_includesBothOffices() {
        PayrollBatchRepository batches = mock(PayrollBatchRepository.class);
        PayrollMonthlyRecordRepository records = mock(PayrollMonthlyRecordRepository.class);
        PayrollMonthlyHeadItemRepository heads = mock(PayrollMonthlyHeadItemRepository.class);
        var statutoryHeads = mock(in.gov.jci.hrms.repository.PayrollMonthlyStatutoryItemRepository.class);
        RegionalOfficeRepository offices = mock(RegionalOfficeRepository.class);
        RbacSecurity rbac = mock(RbacSecurity.class);
        RegionalOffice officeA = mock(RegionalOffice.class);
        when(officeA.getId()).thenReturn(1L); lenient().when(officeA.getCode()).thenReturn("RO-A"); lenient().when(officeA.getName()).thenReturn("Office A");
        RegionalOffice officeB = mock(RegionalOffice.class);
        when(officeB.getId()).thenReturn(2L); lenient().when(officeB.getCode()).thenReturn("RO-B"); lenient().when(officeB.getName()).thenReturn("Office B");
        when(rbac.resolveScopedAccess(any(), eq("PAYROLL_VIEW"))).thenReturn(ScopedAccess.allJci());

        PayrollRegionalSummaryReportService service = twoOfficeFixture(batches, records, heads, statutoryHeads, offices, rbac, officeA, officeB);

        var result = service.tabular(2026, 9, null, null);

        assertThat(result.rows()).hasSize(2);
    }
}
