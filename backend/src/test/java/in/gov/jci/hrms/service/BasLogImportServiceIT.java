package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.TourRequest;
import in.gov.jci.hrms.entity.TourRequestStatus;
import in.gov.jci.hrms.exception.AttendancePeriodBlockedException;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.DailyAttendanceRepository;
import in.gov.jci.hrms.repository.MobilePunchRepository;
import in.gov.jci.hrms.repository.TourRequestRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BAS Log Import end to end on a disposable PostgreSQL: blank-punch employee-dates stage as PENDING_CLASSIFICATION
 * (never a fake punch/absence), unknown/malformed/duplicate rows are skipped with a row-level reason without
 * aborting the rest of the file, a weekly-off/holiday blank day needs no classification, every resolution path
 * (manual punch, official duty, CL/EL/COMMUTED/RH leave, confirmed absence) requires its OWN authoritative record
 * and never fabricates one, a resolved/already-resolved row cannot be resolved twice, and a pending classification
 * blocks payroll attendance period finalisation until resolved.
 */
@SpringBootTest
class BasLogImportServiceIT extends LeavePolicyFixture {
    @Autowired BasLogImportService basImport; @Autowired MobilePunchRepository punches; @Autowired DailyAttendanceRepository dailyAttendance;
    @Autowired TourRequestRepository tours; @Autowired AttendanceAggregationService aggregation; @Autowired AttendancePeriodService periods;

    // far-PAST weekday dates unique to this test class (evaluateDay refuses a future date, so unlike the leave-policy
    // fixtures' 2041 BASE this must be a date that has already happened) - distinct from AttendancePeriodFinalisationIT's 2019-03.
    private static final LocalDate DAY_1 = LocalDate.of(2013, 4, 2);  // Tuesday
    private static final LocalDate DAY_2 = LocalDate.of(2013, 4, 3);
    private static final LocalDate DAY_3 = LocalDate.of(2013, 4, 4);
    private static final LocalDate SATURDAY = LocalDate.of(2013, 4, 6); // weekly off for the HO/RO 5-day week

    // ---- helpers --------------------------------------------------------------------------------------------------------------------------

    private byte[] workbook(String[][] rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("BAS");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Paycode");
            header.createCell(1).setCellValue("Date");
            header.createCell(2).setCellValue("In Time");
            header.createCell(3).setCellValue("Out Time");
            int r = 1;
            for (String[] row : rows) {
                Row sheetRow = sheet.createRow(r++);
                for (int c = 0; c < row.length; c++) {
                    if (row[c] != null) sheetRow.createCell(c).setCellValue(row[c]);
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    /** Mirrors the approved BAS Monthly Performance report: Paycode in a report row, then Date/In/Out detail. */
    private byte[] monthlyPerformanceWorkbook(String paycode, LocalDate blankDay, LocalDate punchedDay) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("MonthlyPerformance");
            Row employee = sheet.createRow(0);
            employee.createCell(0).setCellValue("Paycode:-");
            employee.createCell(2).setCellValue(paycode);
            Row header = sheet.createRow(1);
            header.createCell(0).setCellValue("Date");
            header.createCell(4).setCellValue("In");
            header.createCell(7).setCellValue("Out");
            Row blank = sheet.createRow(2);
            blank.createCell(0).setCellValue(iso(blankDay));
            Row punched = sheet.createRow(3);
            punched.createCell(0).setCellValue(iso(punchedDay));
            punched.createCell(4).setCellValue("09:30");
            punched.createCell(7).setCellValue("18:00");
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private String iso(LocalDate d) { return d.toString(); }

    private Map<String, Object> awaitBatch(Long batchId) {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            Map<String, Object> b = jdbc.queryForMap("SELECT * FROM bas_import_batches WHERE id = ?", batchId);
            if (!"RUNNING".equals(b.get("status"))) return b;
            try { Thread.sleep(100); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        throw new AssertionError("BAS import batch " + batchId + " did not finish in time");
    }

    private List<Map<String, Object>> rowsOf(Long batchId, String status) {
        return basImport.rows(batchId, status, null, null, null, null);
    }

    private Long pendingRowId(Employee e, LocalDate date) {
        return jdbc.queryForObject("SELECT id FROM bas_import_rows WHERE employee_id = ? AND attendance_date = ? AND status = 'PENDING_CLASSIFICATION'", Long.class, e.getId(), date);
    }

    private void approvedTour(Employee e, LocalDate start, LocalDate end) {
        tx.executeWithoutResult(s -> {
            TourRequest t = new TourRequest("BASIT-TOUR-" + e.getId() + "-" + start, e, "field duty", "HO", "Field Office", start, end, false);
            t.setStatus(TourRequestStatus.APPROVED);
            tours.saveAndFlush(t);
        });
    }

    private void approvedLeave(Employee e, String typeCode, LocalDate start, LocalDate end) {
        tx.executeWithoutResult(s -> {
            LeaveApplication a = new LeaveApplication(e, type(typeCode), start, end, BigDecimal.ONE, "bas resolution test");
            a.setStatus(LeaveApplicationStatus.APPROVED);
            a.setWorkflowStage(LeaveWorkflowStage.SANCTIONED);
            a.applyPolicy(null, null, "NON_DEBIT", "PAID");
            applications.saveAndFlush(a);
        });
    }

    // ---- 1. blank punches stage as pending; unknown/malformed/duplicate rows are skipped with a reason, not abort ---------------------------

    @Test void blankPunchStagesAsPending_unknownMalformedDuplicateRowsSkippedWithReason_batchStillCompletes() {
        Employee e1 = regular("BI1", Gender.MALE);
        byte[] wb = workbook(new String[][] {
                { e1.getEmployeeCode(), iso(DAY_1), null, null },               // blank punch -> PENDING_CLASSIFICATION (1 raw)
                { "NO-SUCH-PAYCODE", iso(DAY_1), "09:30", null },               // unknown employee, IN only -> SKIPPED (1 raw)
                { e1.getEmployeeCode(), "not-a-date", "09:30", null },          // malformed -> SKIPPED, not an abort (1 raw, caught at parse time)
                { e1.getEmployeeCode(), iso(DAY_2), "09:30", "18:10" },         // IN+OUT -> 2 raws, both imported
                { e1.getEmployeeCode(), iso(DAY_2), "09:30", "18:10" },         // exact duplicate row -> 2 raws, both SKIPPED (duplicate punch evidence)
        });
        BasImportAcceptedResult accepted = basImport.acceptUpload(file("bas1.xlsx", wb), approver.getId());
        assertThat(accepted.rowsRead()).isEqualTo(7); // 1 + 1 + 1(malformed) + 2 + 2
        Map<String, Object> batch = awaitBatch(accepted.batchId());
        assertThat(batch.get("status")).isEqualTo("COMPLETED");
        assertThat(((Number) batch.get("processed_rows")).intValue()).isEqualTo(((Number) batch.get("total_rows")).intValue()); // every source row accounted for
        assertThat(((Number) batch.get("pending_dates")).intValue()).isEqualTo(1);
        assertThat(((Number) batch.get("punches_imported")).intValue()).isEqualTo(2); // DAY_2's one real IN+OUT pair
        assertThat(((Number) batch.get("skipped_rows")).intValue()).isEqualTo(4);     // 1 unknown + 1 malformed + 2 duplicate

        List<Map<String, Object>> pendingRows = rowsOf(accepted.batchId(), "PENDING_CLASSIFICATION");
        assertThat(pendingRows).hasSize(1);
        assertThat(pendingRows.get(0).get("employee_code")).isEqualTo(e1.getEmployeeCode());

        List<Map<String, Object>> skipped = rowsOf(accepted.batchId(), "SKIPPED");
        assertThat(skipped).hasSize(4);
        assertThat(skipped).anyMatch(r -> String.valueOf(r.get("detail")).contains("not an active HRMS employee"));
        assertThat(skipped).anyMatch(r -> String.valueOf(r.get("detail")).startsWith("Malformed row"));
        assertThat(skipped).filteredOn(r -> String.valueOf(r.get("detail")).contains("Duplicate punch evidence")).hasSize(2);

        // no fake punch, no fake absence for the blank-punch date
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_1)).isEmpty();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_1)).isEmpty();
        // DAY_2 was evaluated from the imported punches
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_2)).isPresent();
    }

    @Test void monthlyPerformanceReportLayoutUsesItsReportPaycodeAndPreservesBlankPunchDates() {
        Employee employee = regular("BI-MONTHLY", Gender.MALE);
        BasImportAcceptedResult accepted = basImport.acceptUpload(
                file("MonthlyPerformance.xlsx", monthlyPerformanceWorkbook(employee.getEmployeeCode(), DAY_1, DAY_2)), approver.getId());

        Map<String, Object> batch = awaitBatch(accepted.batchId());
        assertThat(batch.get("status")).isEqualTo("COMPLETED");
        assertThat(accepted.rowsRead()).isEqualTo(3); // blank day is one row; IN and OUT are separate raw punches
        assertThat(((Number) batch.get("pending_dates")).intValue()).isEqualTo(1);
        assertThat(((Number) batch.get("punches_imported")).intValue()).isEqualTo(2);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_1)).isEmpty();
        assertThat(rowsOf(accepted.batchId(), "PENDING_CLASSIFICATION")).hasSize(1);
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_2)).isPresent();
    }

    @Test void duplicatePendingClassification_andReUploadOfAlreadyClassifiedDay_areBothRejectedWithAReason() {
        Employee e2 = regular("BI2", Gender.FEMALE);
        Long firstBatch = basImport.acceptUpload(file("bas-a.xlsx", workbook(new String[][] { { e2.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(firstBatch);
        Long secondBatch = basImport.acceptUpload(file("bas-b.xlsx", workbook(new String[][] { { e2.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        Map<String, Object> second = awaitBatch(secondBatch);
        assertThat(((Number) second.get("pending_dates")).intValue()).isZero();
        assertThat(((Number) second.get("skipped_rows")).intValue()).isEqualTo(1);
        assertThat(rowsOf(secondBatch, "SKIPPED").get(0).get("detail")).asString().contains("already has a pending BAS classification");

        // resolve the original pending row, then re-upload the same employee-date again with real punches: it must not disturb the resolved day
        basImport.resolvePending(pendingRowId(e2, DAY_1), new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "confirmed by roll call"), approver.getId());
        Long thirdBatch = basImport.acceptUpload(file("bas-c.xlsx", workbook(new String[][] { { e2.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" } })), approver.getId()).batchId();
        Map<String, Object> third = awaitBatch(thirdBatch);
        assertThat(((Number) third.get("punches_imported")).intValue()).isZero();
        assertThat(((Number) third.get("skipped_rows")).intValue()).isEqualTo(2); // IN raw + OUT raw, both skipped together
        assertThat(rowsOf(thirdBatch, "SKIPPED")).allMatch(r -> String.valueOf(r.get("detail")).contains("already has attendance evidence"));
    }

    // ---- 2. weekly off needs no BAS classification unless there is contradictory evidence -----------------------------------------------

    @Test void weeklyOffBlankDay_needsNoClassification() {
        Employee e3 = regular("BI3", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-wo.xlsx", workbook(new String[][] { { e3.getEmployeeCode(), iso(SATURDAY), null, null } })), approver.getId()).batchId();
        Map<String, Object> batch = awaitBatch(batchId);
        assertThat(((Number) batch.get("pending_dates")).intValue()).isZero();
        assertThat(((Number) batch.get("skipped_rows")).intValue()).isEqualTo(1);
        assertThat(rowsOf(batchId, "SKIPPED").get(0).get("detail")).asString().contains("Weekly off");
    }

    // ---- 3. every resolution path requires its OWN authoritative record; none is fabricated -----------------------------------------------

    @Test void manualPunchResolution_createsBasManualEvidence_andResolvesTheRow() {
        Employee e4 = regular("BI4", Gender.FEMALE);
        Long batchId = basImport.acceptUpload(file("bas-m.xlsx", workbook(new String[][] { { e4.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = pendingRowId(e4, DAY_1);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("MANUAL_PUNCH", LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 30)), null, null), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Remarks are required");

        basImport.resolvePending(rowId, new BasPendingResolutionRequest("MANUAL_PUNCH", LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 30)),
                LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 10)), "HR-witnessed manual entry - device was offline"), approver.getId());

        List<Map<String, Object>> resolved = rowsOf(batchId, "RESOLVED");
        assertThat(resolved).hasSize(1);
        assertThat(resolved.get(0).get("resolution_type")).isEqualTo("MANUAL_PUNCH");
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e4.getId(), DAY_1)).extracting("source").allMatch("BAS_MANUAL"::equals);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e4.getId(), DAY_1)).extracting("punchType").containsExactlyInAnyOrder(PunchType.IN, PunchType.OUT);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "double resolve attempt"), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("BAS_ROW_ALREADY_RESOLVED");
    }

    @Test void officialDutyResolution_requiresAnExistingApprovedTour_thenLinksToIt() {
        Employee e5 = regular("BI5", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-od.xlsx", workbook(new String[][] { { e5.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = pendingRowId(e5, DAY_1);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("OFFICIAL_DUTY", null, null, null), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("NO_APPROVED_OFFICIAL_DUTY");

        approvedTour(e5, DAY_1, DAY_1);
        basImport.resolvePending(rowId, new BasPendingResolutionRequest("OFFICIAL_DUTY", null, null, null), approver.getId());
        Map<String, Object> resolved = rowsOf(batchId, "RESOLVED").get(0);
        assertThat(resolved.get("resolution_type")).isEqualTo("OFFICIAL_DUTY");
        assertThat(resolved.get("resolution_reference_id")).isNotNull();
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e5.getId(), DAY_1)).isEmpty(); // no fabricated punch
    }

    @Test void leaveResolution_requiresAnExistingApprovedApplicationOfTheRightType_forEachLeaveCode() {
        for (String code : new String[] { "CL", "EL", "COMMUTED", "RH" }) {
            Employee e = regular("BIL" + code, Gender.FEMALE);
            Long batchId = basImport.acceptUpload(file("bas-" + code + ".xlsx", workbook(new String[][] { { e.getEmployeeCode(), iso(DAY_3), null, null } })), approver.getId()).batchId();
            awaitBatch(batchId);
            Long rowId = pendingRowId(e, DAY_3);

            assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest(code, null, null, null), approver.getId()))
                    .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("NO_APPROVED_LEAVE");

            approvedLeave(e, code, DAY_3, DAY_3);
            basImport.resolvePending(rowId, new BasPendingResolutionRequest(code, null, null, null), approver.getId());
            Map<String, Object> resolved = rowsOf(batchId, "RESOLVED").get(0);
            assertThat(resolved.get("resolution_type")).isEqualTo(code);
            assertThat(resolved.get("resolution_reference_id")).isNotNull();
        }
    }

    @Test void confirmedAbsenceResolution_requiresRemarks_andProducesAnAbsentDayWithNoFakePunch() {
        Employee e6 = regular("BI6", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-ca.xlsx", workbook(new String[][] { { e6.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = pendingRowId(e6, DAY_1);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "  "), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Remarks are required");

        basImport.resolvePending(rowId, new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "Confirmed absent by roll call - no device evidence"), approver.getId());
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1)).isEmpty();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1)).isPresent();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1).get().getDetailStatus().name()).isEqualTo("ABSENT");
    }

    // ---- 4. a pending classification blocks payroll attendance period finalisation until resolved ----------------------------------------

    @Test void pendingClassificationBlocksPayrollFinalisation_resolvingItUnblocks() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2011, 4); // a far-past period unique to this test
        Employee e7 = employee("BI7", Gender.FEMALE, in.gov.jci.hrms.entity.EmploymentCategory.REGULAR, LocalDate.of(1999, 1, 1), LocalDate.of(1970, 1, 1));
        LocalDate weekday = p.start().plusDays(3);
        while (weekday.getDayOfWeek() == java.time.DayOfWeek.SATURDAY || weekday.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) weekday = weekday.plusDays(1);

        Long batchId = basImport.acceptUpload(file("bas-period.xlsx", workbook(new String[][] { { e7.getEmployeeCode(), iso(weekday), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);

        AttendancePeriodService.Assessment blocked = periods.prepare(p.cycleYear(), p.cycleMonth(), approver.getId());
        assertThat(blocked.ready()).isFalse();
        assertThat(blocked.exceptions()).anyMatch(ex -> "BAS_PENDING_CLASSIFICATION".equals(ex.code()) && ex.employeeCode().equals(e7.getEmployeeCode()));
        assertThatThrownBy(() -> periods.finalise(p.cycleYear(), p.cycleMonth(), approver.getId(), "test"))
                .isInstanceOf(AttendancePeriodBlockedException.class);

        basImport.resolvePending(pendingRowId(e7, weekday), new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "confirmed absent for finalisation test"), approver.getId());
        AttendancePeriodService.Assessment ready = periods.prepare(p.cycleYear(), p.cycleMonth(), approver.getId());
        assertThat(ready.exceptions()).noneMatch(ex -> "BAS_PENDING_CLASSIFICATION".equals(ex.code()));
    }

    // ---- 5. standalone manual punch (not tied to any pending row) still protects existing evidence --------------------------------------

    @Test void standaloneManualPunch_rejectsWhenNonBasEvidenceAlreadyExists_butAllowsASecondBasManualPunchTheSameDay() {
        Employee e8 = regular("BI8", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-std.xlsx", workbook(new String[][] { { e8.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" } })), approver.getId()).batchId();
        awaitBatch(batchId);
        assertThatThrownBy(() -> basImport.addManualPunch(
                new BasManualPunchRequest(e8.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 5)), PunchType.IN, "conflicting re-entry"), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);

        Employee e9 = regular("BI9", Gender.FEMALE);
        basImport.addManualPunch(new BasManualPunchRequest(e9.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 0)), PunchType.IN, "first entry"), approver.getId());
        basImport.addManualPunch(new BasManualPunchRequest(e9.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 0)), PunchType.OUT, "second entry"), approver.getId());
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e9.getId(), DAY_1)).hasSize(2);
    }
}
