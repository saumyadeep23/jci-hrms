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

import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class PayrollRegionalSummaryReportServiceTest {

    @Test
    void suppliedRegionalSummaryTemplateCompilesWithoutALegacyDatabaseConnection() {
        assertDoesNotThrow(() -> new PayrollRegionalSummaryReportService(null, null, null, null, null, null));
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

        byte[] pdf = new PayrollRegionalSummaryReportService(batches, records, heads, statutoryHeads, offices, dpcs).pdf(2026, 9, null, null);

        org.junit.jupiter.api.Assertions.assertTrue(pdf.length > 4);
        org.junit.jupiter.api.Assertions.assertEquals("%PDF", new String(pdf, 0, 4));
    }
}
