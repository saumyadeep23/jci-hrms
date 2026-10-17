package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.AttendanceLeaveDeductionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runtime verification of the late-attendance penalty API over real HTTP semantics: the REAL SecurityConfig, the REAL DB-backed RBAC (role assignments that
 * this test creates for its own throw-away fixture employees - never for any real user - and revokes afterwards), the real services and the real ledger.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LatePenaltyEndToEndIT {
    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000));
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final String BASE = "/api/v1/attendance/late-penalties";

    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc; @Autowired PlatformTransactionManager txm;
    @Autowired EmployeeRepository employees; @Autowired DepartmentRepository departments; @Autowired DesignationRepository designations; @Autowired LeaveTypeRepository leaveTypes;
    @Autowired LeaveBalanceRepository balances; @Autowired DailyAttendanceRepository attendance; @Autowired LeaveLedgerEntryRepository ledger;
    @Autowired AttendanceLeaveDeductionService penaltyEngine; @Autowired ApplicationUserRepository users; @Autowired UserRoleAssignmentRepository assignments;

    TransactionTemplate tx; int seq; Employee worker, hrAdmin, hrMaker, sysAdmin; LocalDate lateDay; final List<Long> grants = new ArrayList<>();

    @BeforeEach void setUp() {
        tx = new TransactionTemplate(txm); seq = SEQ.incrementAndGet();
        Department d = departments.save(new Department("E2" + seq, "E2E Dept " + seq));
        Designation g = designations.save(new Designation("E2E Officer " + seq));
        worker = emp("E2W", d, g); hrAdmin = emp("E2A", d, g); hrMaker = emp("E2M", d, g); sysAdmin = emp("E2S", d, g);
        grant(hrAdmin, "HR_ADMIN_PERS"); grant(hrMaker, "HR_MAKER_PERS"); grant(sysAdmin, "SYSTEM_ADMIN");
        lateDay = LocalDate.now(IST).minusDays(1);
        LeaveType cl = leaveTypes.findByCode("CL").orElseThrow();
        tx.executeWithoutResult(s -> balances.saveAndFlush(new LeaveBalance(worker, cl, lateDay.getYear(), new BigDecimal("8"))));
    }
    @AfterEach void revokeFixtureGrants() {
        tx.executeWithoutResult(s -> grants.forEach(id -> assignments.findById(id).ifPresent(a -> { if (a.getRevokedAt() == null) { a.revoke(null, "E2E fixture cleanup"); assignments.save(a); } })));
    }
    private Employee emp(String prefix, Department d, Designation g) {
        Employee e = new Employee("EMP-" + prefix + "-" + seq, "E2E", prefix, prefix.toLowerCase() + seq + "@example.com", LocalDate.of(2010, 1, 1), d, g);
        e.setCpfAcNo(prefix + seq);
        e.setPanNumber("ZT" + prefix.charAt(2) + (char) ('A' + seq % 26) + (char) ('A' + (seq / 26) % 26) + String.format("%04d", (seq / 676) % 10_000) + "Z");
        return employees.save(e);
    }
    private void grant(Employee e, String role) {
        ApplicationUser u = users.save(new ApplicationUser(e, "e2e-" + role.toLowerCase() + "-" + seq));
        grants.add(assignments.save(new UserRoleAssignment(u, role, ScopeType.ALL_JCI, null, null)).getId());
    }
    private RequestPostProcessor as(Employee e) { return jwt().jwt(j -> j.subject("e2e-" + e.getId()).claim("employee_id", e.getId())); }
    private Long penalty() {
        return tx.execute(s -> {
            DailyAttendance a = attendance.saveAndFlush(new DailyAttendance(worker, lateDay, AttendanceStatus.PRESENT));
            penaltyEngine.debitForUnauthorizedAttendance(worker, a);
            return ledger.findByRelatedDailyAttendanceIdAndSource(a.getId(), LeaveLedgerSource.AUTO_LATE_DEDUCTION).orElseThrow().getId();
        });
    }
    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception { return json.readTree(r.andReturn().getResponse().getContentAsString()); }

    @Test void condonationEndToEnd_requestDecideReverse_withRealRbac() throws Exception {
        Long debit = penalty();

        // employee sees the penalty and may request condonation for it
        JsonNode mine = body(mvc.perform(get(BASE + "/mine").with(as(worker))).andExpect(status().isOk()));
        assertThat(mine).hasSize(1); assertThat(mine.get(0).get("status").asText()).isEqualTo("NO_REQUEST"); assertThat(mine.get(0).get("canRequest").asBoolean()).isTrue();
        assertThat(mine.get(0).get("canReverse").asBoolean()).isFalse();

        JsonNode created = body(mvc.perform(post(BASE + "/condonation-requests").with(as(worker)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":" + worker.getId() + ",\"attendanceDate\":\"" + lateDay + "\",\"reason\":\"Bus breakdown on the way\"}")).andExpect(status().isCreated()));
        long requestId = created.get("requestId").asLong(); assertThat(created.get("status").asText()).isEqualTo("PENDING");

        // nobody without the permission can act: SYSTEM_ADMIN, the maker, the employee themselves
        String approve = "{\"approve\":true,\"remarks\":\"Verified with attendance log\"}";
        mvc.perform(get(BASE + "/queue").with(as(sysAdmin))).andExpect(status().isForbidden());
        mvc.perform(patch(BASE + "/condonation-requests/" + requestId + "/decision").with(as(sysAdmin)).contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isForbidden());
        mvc.perform(patch(BASE + "/condonation-requests/" + requestId + "/decision").with(as(hrMaker)).contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isForbidden());
        mvc.perform(patch(BASE + "/condonation-requests/" + requestId + "/decision").with(as(worker)).contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + debit + "/administrative-correction").with(as(sysAdmin)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"sysadmin tries\"}")).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + debit + "/administrative-correction").with(as(hrMaker)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"maker tries\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where reversal_of_entry_id = ?", Integer.class, debit)).isZero();

        // the HR checker sees a decidable pending row, approves once, and a repeat is refused
        JsonNode queue = body(mvc.perform(get(BASE + "/queue").param("employeeId", String.valueOf(worker.getId())).with(as(hrAdmin))).andExpect(status().isOk()));
        assertThat(queue).hasSize(1); assertThat(queue.get(0).get("status").asText()).isEqualTo("PENDING"); assertThat(queue.get(0).get("canDecide").asBoolean()).isTrue(); assertThat(queue.get(0).get("canReverse").asBoolean()).isFalse();
        JsonNode done = body(mvc.perform(patch(BASE + "/condonation-requests/" + requestId + "/decision").with(as(hrAdmin)).contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isOk()));
        assertThat(done.get("status").asText()).isEqualTo("APPROVED"); assertThat(done.get("reversalLedgerEntryId").asLong()).isPositive();
        mvc.perform(patch(BASE + "/condonation-requests/" + requestId + "/decision").with(as(hrAdmin)).contentType(MediaType.APPLICATION_JSON).content(approve)).andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "/" + debit + "/administrative-correction").with(as(hrAdmin)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"second correction attempt\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from leave_ledger_entries where reversal_of_entry_id = ?", Integer.class, debit)).isEqualTo(1);

        // employee status + audit trail
        JsonNode after = body(mvc.perform(get(BASE + "/mine").with(as(worker))).andExpect(status().isOk()));
        assertThat(after.get(0).get("status").asText()).isEqualTo("APPROVED"); assertThat(after.get(0).get("balanceBefore").decimalValue()).isEqualByComparingTo("7.5"); assertThat(after.get(0).get("balanceAfter").decimalValue()).isEqualByComparingTo("8");
        JsonNode events = body(mvc.perform(get(BASE + "/condonation-requests/" + requestId + "/events").with(as(hrAdmin))).andExpect(status().isOk()));
        assertThat(events).hasSize(2);
        mvc.perform(get(BASE + "/condonation-requests/" + requestId + "/events").with(as(sysAdmin))).andExpect(status().isForbidden());
    }

    @Test void administrativeCorrectionEndToEnd_reasonMandatory_thenPostsOnceAndIsAudited() throws Exception {
        Long debit = penalty();
        mvc.perform(post(BASE + "/" + debit + "/administrative-correction").with(as(hrAdmin)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")).andExpect(status().isBadRequest());
        JsonNode done = body(mvc.perform(post(BASE + "/" + debit + "/administrative-correction").with(as(hrAdmin)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Biometric device clock was fast on this day\"}")).andExpect(status().isCreated()));
        assertThat(done.get("requestType").asText()).isEqualTo("ADMIN_CORRECTION"); assertThat(done.get("decidedBy").asLong()).isEqualTo(hrAdmin.getId());
        JsonNode queue = body(mvc.perform(get(BASE + "/queue").param("employeeId", String.valueOf(worker.getId())).param("type", "ADMIN_CORRECTION").with(as(hrAdmin))).andExpect(status().isOk()));
        assertThat(queue).hasSize(1); assertThat(queue.get(0).get("reversalLedgerEntryId").asLong()).isEqualTo(done.get("reversalLedgerEntryId").asLong());
        assertThat(queue.get(0).get("canReverse").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from late_penalty_reversal_events where request_id = ? and event_type = 'ADMIN_CORRECTION_POSTED'", Integer.class, done.get("requestId").asLong())).isEqualTo(1);
    }

    @Test void anonymousCallerIsRejected() throws Exception {
        mvc.perform(get(BASE + "/mine")).andExpect(status().isUnauthorized());
    }
}
