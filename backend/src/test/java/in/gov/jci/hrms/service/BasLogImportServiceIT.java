package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.BasImportAcceptedResult;
import in.gov.jci.hrms.dto.BasManualPunchRequest;
import in.gov.jci.hrms.dto.BasPendingResolutionRequest;
import in.gov.jci.hrms.dto.BasRowCorrectionRequest;
import in.gov.jci.hrms.dto.BasRowDispositionRequest;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.AttendanceDetailStatus;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveWorkflowStage;
import in.gov.jci.hrms.entity.PunchType;
import in.gov.jci.hrms.entity.ReviewStatus;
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
 * BAS Import Review &amp; Reconciliation end to end on a disposable PostgreSQL: upload only ever stages rows
 * (bas_staged_rows) - never mobile_punches/bas_import_rows/daily_attendance - until a batch is submitted,
 * approved, and applied. A re-import is just an ordinary upload that the review stage flags as CONFLICT
 * (replacement candidate); apply supersedes only the exact matching active evidence, atomically, and rollback
 * restores it by inserting a fresh clone rather than ever un-rejecting the original row. Unknown/malformed/
 * duplicate rows are classified with a reason without aborting the rest of the file. Blank-punch days require
 * an explicit disposition (manual correction / pending classification / excluded) before a batch can even be
 * submitted - nothing is ever silently applied. Every pending-classification resolution path still requires
 * its OWN authoritative record and never fabricates one, and a pending classification still blocks payroll
 * attendance period finalisation until resolved.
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
        throw new AssertionError("BAS import batch " + batchId + " did not finish staging in time");
    }

    private List<Map<String, Object>> rowsOf(Long batchId, String status) {
        return basImport.rows(batchId, status, null, null, null, null);
    }

    private List<Map<String, Object>> stagedRowsOf(Long batchId, String status) {
        return basImport.review(batchId, status, null, null, null, null, null, null);
    }

    private Long stagedRowId(Long batchId, Employee e, LocalDate date) {
        return jdbc.queryForObject("SELECT id FROM bas_staged_rows WHERE batch_id = ? AND employee_id = ? AND attendance_date = ? AND validation_status = 'INCOMPLETE'",
                Long.class, batchId, e.getId(), date);
    }

    private void sendToPendingClassification(Long batchId, Employee e, LocalDate date) {
        basImport.setDisposition(stagedRowId(batchId, e, date), new BasRowDispositionRequest("PENDING_CLASSIFICATION", null), approver.getId());
    }

    /** Submits (with the acknowledgement flag the frontend checkbox also sets), self-approves, and applies - the full HR_ADMIN happy path. */
    private void submitApproveApply(Long batchId) {
        basImport.submit(batchId, true, approver.getId());
        basImport.approve(batchId, approver.getId());
        basImport.apply(batchId, approver.getId());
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

    // ---- 1. upload only ever stages; blank punches need a disposition; unknown/malformed/duplicate rows are classified with a reason ----------

    @Test void uploadOnlyStages_neverTouchesLiveEvidence_thenApplyProducesExactlyTheSamePostApplyLedgerAsBefore() {
        Employee e1 = regular("BI1", Gender.MALE);
        byte[] wb = workbook(new String[][] {
                { e1.getEmployeeCode(), iso(DAY_1), null, null },               // blank punch -> INCOMPLETE (needs a disposition)
                { "NO-SUCH-PAYCODE", iso(DAY_1), "09:30", null },               // unknown employee, IN only -> UNMATCHED
                { e1.getEmployeeCode(), "not-a-date", "09:30", null },          // malformed -> UNMATCHED, not an abort (caught at parse time)
                { e1.getEmployeeCode(), iso(DAY_2), "09:30", "18:10" },         // IN+OUT -> VALID candidate
                { e1.getEmployeeCode(), iso(DAY_2), "09:30", "18:10" },         // exact duplicate row -> DUPLICATE, ignored
        });
        BasImportAcceptedResult accepted = basImport.acceptUpload(file("bas1.xlsx", wb), approver.getId());
        assertThat(accepted.rowsRead()).isEqualTo(7); // 1 + 1 + 1(malformed) + 2 + 2 raw punches read
        Map<String, Object> batch = awaitBatch(accepted.batchId());
        assertThat(batch.get("status")).isEqualTo("COMPLETED");
        assertThat(batch.get("workflow_status")).isEqualTo("VALIDATED");

        // nothing is live yet - the entire point of the review gate
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_1)).isEmpty();
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_2)).isEmpty();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_1)).isEmpty();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_2)).isEmpty();

        List<Map<String, Object>> staged = stagedRowsOf(accepted.batchId(), null);
        assertThat(staged).filteredOn(r -> "INCOMPLETE".equals(r.get("validation_status"))).hasSize(1);
        assertThat(staged).filteredOn(r -> "UNMATCHED".equals(r.get("validation_status")))
                .hasSize(2)
                .anyMatch(r -> String.valueOf(r.get("detail")).contains("not an active HRMS employee"))
                .anyMatch(r -> String.valueOf(r.get("detail")).startsWith("Malformed row"));
        assertThat(staged).filteredOn(r -> "VALID".equals(r.get("validation_status"))).hasSize(1);
        assertThat(staged).filteredOn(r -> "DUPLICATE".equals(r.get("validation_status"))).hasSize(2); // the extra IN + extra OUT

        // submit is blocked until the blank day gets an explicit disposition - never silently applied or defaulted
        assertThatThrownBy(() -> basImport.submit(accepted.batchId(), true, approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("BAS_INCOMPLETE_ROWS_UNDECIDED");
        sendToPendingClassification(accepted.batchId(), e1, DAY_1);
        assertThatThrownBy(() -> basImport.submit(accepted.batchId(), false, approver.getId()))
                .as("acknowledged=false is rejected server-side even with every row decided")
                .isInstanceOf(BusinessRuleViolationException.class);
        submitApproveApply(accepted.batchId());

        Map<String, Object> applied = jdbc.queryForMap("SELECT * FROM bas_import_batches WHERE id = ?", accepted.batchId());
        assertThat(applied.get("workflow_status")).isEqualTo("APPLIED");
        assertThat(((Number) applied.get("pending_dates")).intValue()).isEqualTo(1);
        assertThat(((Number) applied.get("punches_imported")).intValue()).isEqualTo(2); // DAY_2's one real IN+OUT pair
        assertThat(((Number) applied.get("skipped_rows")).intValue()).isEqualTo(4);     // 1 unknown + 1 malformed + 2 duplicate

        assertThat(rowsOf(accepted.batchId(), "PENDING_CLASSIFICATION")).hasSize(1);
        assertThat(rowsOf(accepted.batchId(), "SKIPPED"))
                .hasSize(4)
                .filteredOn(r -> String.valueOf(r.get("detail")).contains("Duplicate")).hasSize(2);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_1)).isEmpty(); // still no fake punch
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e1.getId(), DAY_2)).isPresent();
    }

    @Test void monthlyPerformanceReportLayoutUsesItsReportPaycodeAndPreservesBlankPunchDates() {
        Employee employee = regular("BI-MONTHLY", Gender.MALE);
        BasImportAcceptedResult accepted = basImport.acceptUpload(
                file("MonthlyPerformance.xlsx", monthlyPerformanceWorkbook(employee.getEmployeeCode(), DAY_1, DAY_2)), approver.getId());

        Map<String, Object> batch = awaitBatch(accepted.batchId());
        assertThat(batch.get("status")).isEqualTo("COMPLETED");
        assertThat(accepted.rowsRead()).isEqualTo(3); // blank day is one row; IN and OUT are separate raw punches
        assertThat(punches.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_1)).isEmpty();
        assertThat(stagedRowsOf(accepted.batchId(), "INCOMPLETE")).hasSize(1);

        sendToPendingClassification(accepted.batchId(), employee, DAY_1);
        submitApproveApply(accepted.batchId());
        Map<String, Object> applied = jdbc.queryForMap("SELECT * FROM bas_import_batches WHERE id = ?", accepted.batchId());
        assertThat(((Number) applied.get("pending_dates")).intValue()).isEqualTo(1);
        assertThat(((Number) applied.get("punches_imported")).intValue()).isEqualTo(2);
        assertThat(rowsOf(accepted.batchId(), "PENDING_CLASSIFICATION")).hasSize(1);
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_2)).isPresent();
    }

    // ---- 2. the apply-time duplicate-classification guard is atomic: a second batch's apply fails closed, not a silent skip ----------------

    @Test void applyTimeGuard_rejectsASecondBatchThatWouldDuplicateAnAlreadyAppliedPendingClassification_atomically() {
        Employee e2 = regular("BI2", Gender.FEMALE);
        Long firstBatch = basImport.acceptUpload(file("bas-a.xlsx", workbook(new String[][] { { e2.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(firstBatch);
        sendToPendingClassification(firstBatch, e2, DAY_1);
        submitApproveApply(firstBatch);
        assertThat(rowsOf(firstBatch, "PENDING_CLASSIFICATION")).hasSize(1);

        // a second, independent batch staging the SAME still-unresolved blank day is allowed to stage (review happens per batch,
        // not against another batch's not-yet-reviewed content) - but applying it collides with the real unique constraint and
        // the whole apply fails atomically, leaving the batch FAILED rather than silently dropping the row.
        Long secondBatch = basImport.acceptUpload(file("bas-b.xlsx", workbook(new String[][] { { e2.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(secondBatch);
        sendToPendingClassification(secondBatch, e2, DAY_1);
        basImport.submit(secondBatch, true, approver.getId());
        basImport.approve(secondBatch, approver.getId());
        assertThatThrownBy(() -> basImport.apply(secondBatch, approver.getId())).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT workflow_status FROM bas_import_batches WHERE id = ?", String.class, secondBatch)).isEqualTo("FAILED");
        // the first batch's pending classification is completely undisturbed
        assertThat(rowsOf(firstBatch, "PENDING_CLASSIFICATION")).hasSize(1);
    }

    // ---- 3. weekly off needs no BAS classification unless there is contradictory evidence -----------------------------------------------

    @Test void weeklyOffBlankDay_needsNoClassification() {
        Employee e3 = regular("BI3", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-wo.xlsx", workbook(new String[][] { { e3.getEmployeeCode(), iso(SATURDAY), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        assertThat(stagedRowsOf(batchId, "SKIPPED_NON_WORKING")).hasSize(1);
        assertThat(stagedRowsOf(batchId, "SKIPPED_NON_WORKING").get(0).get("detail")).asString().contains("Weekly off");

        submitApproveApply(batchId); // nothing INCOMPLETE here, so no disposition is required
        assertThat(rowsOf(batchId, "SKIPPED")).hasSize(1);
    }

    @Test void approvedLeaveRow_isAutomaticallySkipped_andNeverBlocksOrAppendsBasEvidence() {
        Employee employee = regular("BI-APPROVED-LEAVE", Gender.FEMALE);
        approvedLeave(employee, "CL", DAY_1, DAY_1);

        Long batchId = basImport.acceptUpload(file("bas-approved-leave.xlsx", workbook(new String[][] {
                { employee.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" }
        })), approver.getId()).batchId();
        awaitBatch(batchId);

        List<Map<String, Object>> staged = stagedRowsOf(batchId, "SKIPPED_PROTECTED");
        assertThat(staged).hasSize(1);
        assertThat(staged.get(0).get("diff_reason")).asString().contains("approved leave");
        assertThat(staged.get(0).get("has_approved_leave")).isEqualTo(true);

        // No disposition or correction is required.  The batch is safely applicable and
        // the protected leave day receives no BAS punch.
        submitApproveApply(batchId);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_1)).isEmpty();
        assertThat(rowsOf(batchId, "SKIPPED")).hasSize(1);
    }

    @Test void approvedLeaveSupersedesAnEarlierIncompleteDisposition_withoutBreakingReviewSave() {
        Employee employee = regular("BI-LEAVE-AFTER-CORRECTION", Gender.FEMALE);
        Long batchId = basImport.acceptUpload(file("bas-leave-after-correction.xlsx", workbook(new String[][] {
                { employee.getEmployeeCode(), iso(DAY_1), "09:30", null }
        })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = stagedRowId(batchId, employee, DAY_1);
        basImport.addCorrection(rowId, new BasRowCorrectionRequest("ADD_MISSING_OUT",
                LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 0)), "device-record correction"), approver.getId());

        // The leave was sanctioned after the preparer entered the correction but before
        // submission. Revalidation must safely protect the date rather than attempting
        // to retain an INCOMPLETE-only disposition on a protected row.
        approvedLeave(employee, "CL", DAY_1, DAY_1);
        basImport.revalidate(batchId);

        Map<String, Object> protectedRow = stagedRowsOf(batchId, "SKIPPED_PROTECTED").get(0);
        assertThat(protectedRow.get("disposition")).isNull();
        assertThat(protectedRow.get("has_manual_correction")).isEqualTo(true);
        submitApproveApply(batchId);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(employee.getId(), DAY_1)).isEmpty();
    }

    // ---- 4. every resolution path requires its OWN authoritative record; none is fabricated -----------------------------------------------

    @Test void manualPunchResolution_createsBasManualEvidence_andResolvesTheRow() {
        Employee e4 = regular("BI4", Gender.FEMALE);
        Long batchId = basImport.acceptUpload(file("bas-m.xlsx", workbook(new String[][] { { e4.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        sendToPendingClassification(batchId, e4, DAY_1);
        submitApproveApply(batchId);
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

    @Test void officialDutyResolution_recordsHrEvidenceWithoutTour_andSurvivesRecalculation() {
        Employee e5 = regular("BI5", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-od.xlsx", workbook(new String[][] { { e5.getEmployeeCode(), iso(DAY_1), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        sendToPendingClassification(batchId, e5, DAY_1);
        submitApproveApply(batchId);
        Long rowId = pendingRowId(e5, DAY_1);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("OFFICIAL_DUTY", null, null, null), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Remarks are required");

        basImport.resolvePending(rowId, new BasPendingResolutionRequest("OFFICIAL_DUTY", null, null, "Approval verified", "Office order 123"), approver.getId());
        Map<String, Object> resolved = rowsOf(batchId, "RESOLVED").get(0);
        assertThat(resolved.get("resolution_type")).isEqualTo("OFFICIAL_DUTY");
        assertThat(resolved.get("resolution_reference_id")).isNull();
        assertThat(resolved.get("resolution_remarks").toString()).contains("Office order 123", "Approval verified");
        aggregation.evaluateDay(e5.getId(), DAY_1);
        var daily = dailyAttendance.findByEmployeeIdAndAttendanceDate(e5.getId(), DAY_1).orElseThrow();
        assertThat(daily.getDetailStatus()).isEqualTo(AttendanceDetailStatus.ON_TOUR);
        assertThat(daily.getResultSource()).isEqualTo("HR_OFFICIAL_DUTY");
        assertThat(daily.getTourRequest()).isNull();
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e5.getId(), DAY_1)).isEmpty(); // no fabricated punch
    }

    @Test void leaveResolution_requiresAnExistingApprovedApplicationOfTheRightType_forEachLeaveCode() {
        for (String code : new String[] { "CL", "EL", "COMMUTED", "RH" }) {
            Employee e = regular("BIL" + code, Gender.FEMALE);
            Long batchId = basImport.acceptUpload(file("bas-" + code + ".xlsx", workbook(new String[][] { { e.getEmployeeCode(), iso(DAY_3), null, null } })), approver.getId()).batchId();
            awaitBatch(batchId);
            sendToPendingClassification(batchId, e, DAY_3);
            submitApproveApply(batchId);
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
        sendToPendingClassification(batchId, e6, DAY_1);
        submitApproveApply(batchId);
        Long rowId = pendingRowId(e6, DAY_1);

        assertThatThrownBy(() -> basImport.resolvePending(rowId, new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "  "), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("Remarks are required");

        basImport.resolvePending(rowId, new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "Confirmed absent by roll call - no device evidence"), approver.getId());
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1)).isEmpty();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1)).isPresent();
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e6.getId(), DAY_1).get().getDetailStatus().name()).isEqualTo("ABSENT");
    }

    // ---- 5. a pending classification blocks payroll attendance period finalisation until resolved ----------------------------------------

    @Test void pendingClassificationBlocksPayrollFinalisation_resolvingItUnblocks() {
        PayrollAttendancePeriod p = PayrollAttendancePeriod.of(2011, 4); // a far-past period unique to this test
        Employee e7 = employee("BI7", Gender.FEMALE, in.gov.jci.hrms.entity.EmploymentCategory.REGULAR, LocalDate.of(1999, 1, 1), LocalDate.of(1970, 1, 1));
        LocalDate weekday = p.start().plusDays(3);
        while (weekday.getDayOfWeek() == java.time.DayOfWeek.SATURDAY || weekday.getDayOfWeek() == java.time.DayOfWeek.SUNDAY) weekday = weekday.plusDays(1);

        Long batchId = basImport.acceptUpload(file("bas-period.xlsx", workbook(new String[][] { { e7.getEmployeeCode(), iso(weekday), null, null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        final LocalDate day = weekday;
        sendToPendingClassification(batchId, e7, day);
        submitApproveApply(batchId);

        AttendancePeriodService.Assessment blocked = periods.prepare(p.cycleYear(), p.cycleMonth(), approver.getId());
        assertThat(blocked.ready()).isFalse();
        assertThat(blocked.exceptions()).anyMatch(ex -> "BAS_PENDING_CLASSIFICATION".equals(ex.code()) && ex.employeeCode().equals(e7.getEmployeeCode()));
        assertThatThrownBy(() -> periods.finalise(p.cycleYear(), p.cycleMonth(), approver.getId(), "test"))
                .isInstanceOf(AttendancePeriodBlockedException.class);

        basImport.resolvePending(pendingRowId(e7, day), new BasPendingResolutionRequest("CONFIRMED_ABSENT", null, null, "confirmed absent for finalisation test"), approver.getId());
        AttendancePeriodService.Assessment ready = periods.prepare(p.cycleYear(), p.cycleMonth(), approver.getId());
        assertThat(ready.exceptions()).noneMatch(ex -> "BAS_PENDING_CLASSIFICATION".equals(ex.code()));
    }

    // ---- 6. standalone manual punch (not tied to any pending row) still protects existing APPLIED evidence --------------------------------

    @Test void standaloneManualPunch_rejectsWhenNonBasEvidenceAlreadyExists_butAllowsASecondBasManualPunchTheSameDay() {
        Employee e8 = regular("BI8", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-std.xlsx", workbook(new String[][] { { e8.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" } })), approver.getId()).batchId();
        awaitBatch(batchId);
        submitApproveApply(batchId); // VALID candidate, nothing to disposition - becomes live evidence
        assertThatThrownBy(() -> basImport.addManualPunch(
                new BasManualPunchRequest(e8.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 5)), PunchType.IN, "conflicting re-entry"), approver.getId()))
                .isInstanceOf(BusinessRuleViolationException.class);

        Employee e9 = regular("BI9", Gender.FEMALE);
        basImport.addManualPunch(new BasManualPunchRequest(e9.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 0)), PunchType.IN, "first entry"), approver.getId());
        basImport.addManualPunch(new BasManualPunchRequest(e9.getEmployeeCode(), LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 0)), PunchType.OUT, "second entry"), approver.getId());
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e9.getId(), DAY_1)).hasSize(2);
    }

    // ---- 7. the core defect fix: a re-import never touches live evidence until applied; apply supersedes exactly; rollback restores ---------

    @Test void reimport_flagsConflictWithoutTouchingLiveEvidence_applySupersedesExactlyTheMatchingDay_rollbackRestoresIt() {
        Employee e10 = regular("BI10", Gender.MALE);
        // first upload: the employee's only active evidence for DAY_1 and DAY_2
        Long firstBatch = basImport.acceptUpload(file("bas-first.xlsx", workbook(new String[][] {
                { e10.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" },
                { e10.getEmployeeCode(), iso(DAY_2), "09:30", "18:00" },
        })), approver.getId()).batchId();
        awaitBatch(firstBatch);
        submitApproveApply(firstBatch);
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1)).hasSize(2);
        Long originalInPunchId = punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1).stream()
                .filter(p -> p.getPunchType() == PunchType.IN).findFirst().orElseThrow().getId();

        // a corrected BAS re-export for DAY_1 only, with a different IN time - this is the exact scenario that used to go Absent
        Long reimportBatch = basImport.acceptUpload(file("bas-reimport.xlsx", workbook(new String[][] {
                { e10.getEmployeeCode(), iso(DAY_1), "08:45", "18:00" },
        })), approver.getId()).batchId();
        awaitBatch(reimportBatch);
        assertThat(jdbc.queryForObject("SELECT workflow_status FROM bas_import_batches WHERE id = ?", String.class, reimportBatch)).isEqualTo("VALIDATED");
        assertThat(stagedRowsOf(reimportBatch, "CONFLICT")).hasSize(1);
        basImport.revalidate(reimportBatch); // what the review screen does on open - escalates to UNDER_REVIEW once it sees the conflict
        assertThat(jdbc.queryForObject("SELECT workflow_status FROM bas_import_batches WHERE id = ?", String.class, reimportBatch)).isEqualTo("UNDER_REVIEW");

        // the defect this feature fixes: DAY_1's original evidence is still fully active and attendance is NOT Absent while the re-import sits in review
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)).hasSize(2);
        assertThat(dailyAttendance.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1).get().getDetailStatus().name()).isNotEqualTo("ABSENT");
        // DAY_2 (untouched by this batch) is completely unaffected
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_2).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)).hasSize(2);

        submitApproveApply(reimportBatch);

        // apply superseded ONLY DAY_1's exact prior evidence - DAY_2 untouched, the original punch row preserved (REJECTED, not deleted)
        List<in.gov.jci.hrms.entity.MobilePunch> day1Active = punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED).toList();
        assertThat(day1Active).hasSize(2);
        assertThat(day1Active).anyMatch(p -> p.getPunchType() == PunchType.IN && p.getPunchTime().equals(java.time.LocalDateTime.of(DAY_1, java.time.LocalTime.of(8, 45)).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant()));
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_2).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT review_status FROM mobile_punches WHERE id = ?", String.class, originalInPunchId)).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("SELECT rejection_code FROM mobile_punches WHERE id = ?", String.class, originalInPunchId)).isEqualTo("BAS_REIMPORT_SUPERSEDED");

        // rollback restores DAY_1's original evidence by inserting a fresh clone, rejects the newly-applied rows, and recomputes - DAY_2 untouched throughout
        basImport.rollback(reimportBatch, "wrong file applied", "ROLLBACK BAS APPLY", approver.getId());
        assertThat(jdbc.queryForObject("SELECT workflow_status FROM bas_import_batches WHERE id = ?", String.class, reimportBatch)).isEqualTo("ROLLED_BACK");
        List<in.gov.jci.hrms.entity.MobilePunch> restored = punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_1).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED).toList();
        assertThat(restored).hasSize(2);
        assertThat(restored).anyMatch(p -> p.getPunchType() == PunchType.IN && p.getPunchTime().equals(java.time.LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 30)).atZone(java.time.ZoneId.of("Asia/Kolkata")).toInstant()));
        assertThat(jdbc.queryForObject("SELECT review_status FROM mobile_punches WHERE id = ?", String.class, originalInPunchId)).as("the original row is never un-rejected").isEqualTo("REJECTED");
        assertThat(punches.findByEmployeeIdAndAttendanceDate(e10.getId(), DAY_2).stream().filter(p -> p.getReviewStatus() != ReviewStatus.REJECTED)).hasSize(2);

        // rollback is a one-way, terminal action - cannot be rolled back again, and a bad confirmation phrase is rejected
        assertThatThrownBy(() -> basImport.rollback(reimportBatch, "again", "ROLLBACK BAS APPLY", approver.getId())).isInstanceOf(BusinessRuleViolationException.class);
    }

    @Test void manualCorrectionOnAnIncompleteRow_isAppliedAsTheMissingPunch_neverDefaultedSilently() {
        Employee e11 = regular("BI11", Gender.FEMALE);
        Long batchId = basImport.acceptUpload(file("bas-correction.xlsx", workbook(new String[][] { { e11.getEmployeeCode(), iso(DAY_1), "09:30", null } })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = stagedRowId(batchId, e11, DAY_1);
        assertThatThrownBy(() -> basImport.submit(batchId, true, approver.getId())).isInstanceOf(BusinessRuleViolationException.class);

        assertThatThrownBy(() -> basImport.addCorrection(rowId, new BasRowCorrectionRequest("ADD_MISSING_OUT", LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 0)), " "), approver.getId()))
                .as("reason is mandatory").isInstanceOf(BusinessRuleViolationException.class);
        assertThatThrownBy(() -> basImport.addCorrection(rowId, new BasRowCorrectionRequest("ADD_MISSING_OUT", LocalDateTime.of(DAY_1.plusDays(1), java.time.LocalTime.of(18, 0)), "Wrong day"), approver.getId()))
                .as("a correction cannot move a BAS row to another employee-date").isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("BAS attendance date");
        basImport.addCorrection(rowId, new BasRowCorrectionRequest("ADD_MISSING_OUT", LocalDateTime.of(DAY_1, java.time.LocalTime.of(18, 0)), "HR witnessed, device missed the OUT scan"), approver.getId());
        submitApproveApply(batchId);

        List<in.gov.jci.hrms.entity.MobilePunch> live = punches.findByEmployeeIdAndAttendanceDate(e11.getId(), DAY_1);
        assertThat(live).hasSize(2);
        assertThat(live).extracting("punchType").containsExactlyInAnyOrder(PunchType.IN, PunchType.OUT);
        assertThat(count("select count(*) from bas_row_corrections where staged_row_id = ?", rowId)).isEqualTo(1);
    }

    @Test void overrideOnAValidRow_isRecordedWithoutApplyingAnIncompleteOnlyDisposition() {
        Employee employee = regular("BI12", Gender.MALE);
        Long batchId = basImport.acceptUpload(file("bas-override.xlsx", workbook(new String[][] {
                { employee.getEmployeeCode(), iso(DAY_1), "09:30", "18:00" }
        })), approver.getId()).batchId();
        awaitBatch(batchId);
        Long rowId = jdbc.queryForObject("SELECT id FROM bas_staged_rows WHERE batch_id = ? AND employee_id = ? AND validation_status = 'VALID'",
                Long.class, batchId, employee.getId());

        basImport.addCorrection(rowId, new BasRowCorrectionRequest("OVERRIDE_IN", LocalDateTime.of(DAY_1, java.time.LocalTime.of(9, 45)), "Verified device clock adjustment"), approver.getId());

        Map<String, Object> row = jdbc.queryForMap("SELECT validation_status, disposition, has_manual_correction FROM bas_staged_rows WHERE id = ?", rowId);
        assertThat(row.get("validation_status")).isEqualTo("VALID");
        assertThat(row.get("disposition")).isNull();
        assertThat(row.get("has_manual_correction")).isEqualTo(true);
        assertThat(count("select count(*) from bas_row_corrections where staged_row_id = ? and correction_type = 'OVERRIDE_IN'", rowId)).isEqualTo(1);
    }
}
