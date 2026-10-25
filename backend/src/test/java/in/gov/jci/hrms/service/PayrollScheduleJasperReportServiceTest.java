package in.gov.jci.hrms.service;

import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class PayrollScheduleJasperReportServiceTest {
    @Test
    void suppliedScheduleTemplatesCompileWithoutTheirRetiredOracleQueries() {
        for (String template : new String[]{"income-tax", "p-tax", "provident-fund", "rec-club", "nps", "co-operative"}) {
            assertDoesNotThrow(() -> JasperCompileManager.compileReport(
                    new ClassPathResource("reports/payroll-schedules/" + template + ".jrxml").getInputStream()), template);
        }
    }

    @Test
    void everyScheduleTemplateFillsAndExportsFromHrmsMapData() {
        Map<String, Object> row = new HashMap<>();
        for (String key : new String[]{"CPF", "VPF", "JCPF", "PENSION", "CPFLOAN_PRIN", "CPFLOAN_INT", "PF_EMU", "E_NPS", "J_NPS", "NPS_PERCENT", "TOT_NPS", "PTAX"}) row.put(key, BigDecimal.TEN);
        row.put("REC_CLUB", 10); row.put("GROUP_INS", 10); row.put("CO_OPERATIVE", 10); row.put("GROSS", 1000);
        row.put("SAL_MONTH", "September"); row.put("EMP_ID", "1001"); row.put("NAME", "Test Employee"); row.put("DESCRIPTION", "Manager"); row.put("DESGN", "Manager"); row.put("PF_ACCOUNT_NO", "CPF-1001"); row.put("PAN_NO", "ABCDE1234F"); row.put("PRAN", "123456789012"); row.put("LOC_CODE", "KOL"); row.put("LOC", "Kolkata"); row.put("REGION", "Head Office Kolkata"); row.put("CO_CODE", "");
        Map<String, Object> parameters = Map.of("sal_mon", "September", "sal_year", "2026", "region", "%", "DOWNLOADED_BY", "Downloaded from JCI HRMS | By Test Officer, Manager | On 18-10-2026 10:30:00 IST");
        for (String template : new String[]{"income-tax", "p-tax", "provident-fund", "rec-club", "nps", "co-operative"}) {
            assertDoesNotThrow(() -> JasperExportManager.exportReportToPdf(JasperFillManager.fillReport(
                    JasperCompileManager.compileReport(new ClassPathResource("reports/payroll-schedules/" + template + ".jrxml").getInputStream()),
                    new HashMap<>(parameters), new JRMapCollectionDataSource(List.of(row)))), template);
        }
    }
}
