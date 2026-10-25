package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.JciEccsLoanCreateRequest;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.CpfLoanApplication;
import in.gov.jci.hrms.entity.CpfLoanType;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.JciEccsLoanProductCode;
import in.gov.jci.hrms.entity.JciEccsMember;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.CpfLoanApplicationRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.JciEccsLoanRepository;
import in.gov.jci.hrms.repository.JciEccsMemberRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.JciEccsLoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-context HTTP RBAC/BOLA verification for the merged "Loans & Advances" dashboard, with the REAL
 * SecurityConfig filter chain and REAL DB-backed RbacSecurity (no mocked authorization, no WebMvcTest
 * slice - see docs/testing: that harness is currently broken independent of this feature, so this uses
 * the same @SpringBootTest + @AutoConfigureMockMvc + jwt() pattern as PayrollBatchDisbursalSecurityIT /
 * AttendanceEngineSecurityIT). Covers: unauthenticated denial, employee self-service happy path,
 * cross-employee BOLA denial via a manipulated loanId, employee denial of admin/approval endpoints, the
 * JCIECCS_PREPARE-vs-JCIECCS_APPROVE separation-of-duties fix, self-approval denial even with checker
 * authority, and the CPF/JCIECCS self-access widenings.
 */
@SpringBootTest
@AutoConfigureMockMvc
class JciEccsLoanRequestHttpSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private EmployeeRepository employees;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private JciEccsMemberRepository jciEccsMembers;
    @Autowired private JciEccsLoanRepository jciEccsLoans;
    @Autowired private JciEccsLoanService jciEccsLoanService;
    @Autowired private CpfLoanApplicationRepository cpfLoanApplications;
    @Autowired private ApplicationUserRepository applicationUsers;
    @Autowired private UserRoleAssignmentRepository roleAssignments;

    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("JLHS" + n, "JCIECCS Loan HTTP Security Dept " + n));
        desig = designations.save(new Designation("JLHS Officer " + n));
    }

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZJLH" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("JLHS" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE, pan, "CPFJLHS" + n,
                n + "@jlhs.test", "9" + String.format("%09d", n), LocalDate.now().minusYears(5), dept, desig);
        return employees.save(e);
    }

    private JciEccsMember memberFor(Employee e) {
        return jciEccsMembers.save(new JciEccsMember(e.getId(), "JECCS-JLHS-" + e.getId(), LocalDate.now().minusYears(3), LocalDate.now().minusYears(3)));
    }

    /** DB-backed permission grant (RbacSecurity.hasPermission resolves ONLY through this, never JWT role
     * claims) - mirrors AttendanceEngineSecurityIT's own grant() helper. */
    private void grantRole(Employee e, String roleCode) {
        ApplicationUser user = applicationUsers.save(new ApplicationUser(e, "jlhs-" + roleCode.toLowerCase() + "-" + e.getId()));
        roleAssignments.save(new UserRoleAssignment(user, roleCode, ScopeType.ALL_JCI, null, null));
    }

    private RequestPostProcessor asEmployee(Employee e) {
        return jwt().jwt(j -> j.subject("jlhs-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(new SimpleGrantedAuthority("ROLE_EMPLOYEE"));
    }

    /** Authenticated, but neither EMPLOYEE nor any legacy admin role, and (unless grantRole was also
     * called) no DB permission either - the "authenticated outsider" baseline. */
    private RequestPostProcessor asBareAuthenticated(Employee e) {
        return jwt().jwt(j -> j.subject("jlhs-" + e.getId()).claim("employee_id", e.getId()));
    }

    private RequestPostProcessor withLegacyRole(Employee e, String roleCode) {
        return jwt().jwt(j -> j.subject("jlhs-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + roleCode));
    }

    // ---------------------------------------------------------------- unauthenticated

    @Test
    void unauthenticated_isDeniedEverywhere() throws Exception {
        mvc.perform(get("/api/jcieccs/loan-requests/mine")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jcieccs/loan-requests")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/payroll/trust/withdrawal-masters/purposes/active")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/jcieccs/loan-masters/employee-view")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- employee self-service happy path

    @Test
    void employee_canSubmitPreviewListAndWithdrawTheirOwnRequest() throws Exception {
        Employee e = freshEmployee("ESS");
        memberFor(e);

        mvc.perform(get("/api/jcieccs/loan-masters/employee-view").with(asEmployee(e))).andExpect(status().isOk());

        String body = """
                {"productCode":"TERM","requestedAmount":50000,"requestedTenureMonths":12,"reason":"test"}""";
        String response = mvc.perform(post("/api/jcieccs/loan-requests/new-loan").with(asEmployee(e))
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long requestId = ((Number) json.readTree(response).get("id").numberValue()).longValue();
        long version = ((Number) json.readTree(response).get("version").numberValue()).longValue();

        mvc.perform(get("/api/jcieccs/loan-requests/mine").with(asEmployee(e)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestNo").exists());

        mvc.perform(post("/api/jcieccs/loan-requests/" + requestId + "/withdraw").with(asEmployee(e))
                        .param("expectedVersion", String.valueOf(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    }

    // ---------------------------------------------------------------- cross-employee BOLA denial

    @Test
    void employee_cannotSubmitRestructureOnAnotherEmployeesLoan() throws Exception {
        Employee owner = freshEmployee("OWN");
        JciEccsMember member = memberFor(owner);
        var loan = jciEccsLoanService.createLoan(new JciEccsLoanCreateRequest(owner.getEmployeeCode(), JciEccsLoanProductCode.TERM,
                new BigDecimal("100000"), 12, LocalDate.now(), LocalDate.now(), LocalDate.now()), owner.getId(), "setup");

        Employee attacker = freshEmployee("ATK");
        memberFor(attacker);

        String body = "{\"loanId\":" + loan.id() + ",\"requestedTenureMonths\":18,\"reason\":\"not mine\"}";
        mvc.perform(post("/api/jcieccs/loan-requests/restructure").with(asEmployee(attacker))
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden());

        // Same BOLA check on the preview endpoint - must not leak the other employee's outstanding balance either.
        mvc.perform(get("/api/jcieccs/loan-requests/preview/restructure").with(asEmployee(attacker))
                        .param("loanId", String.valueOf(loan.id())).param("requestedTenureMonths", "18"))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- employee denial of admin/approval endpoints

    @Test
    void employee_cannotReachTheAdminQueueOrApproveReject() throws Exception {
        Employee e = freshEmployee("NOADM");

        mvc.perform(get("/api/jcieccs/loan-requests").with(asEmployee(e))).andExpect(status().isForbidden());
        mvc.perform(post("/api/jcieccs/loan-requests/1/approve").with(asEmployee(e))
                        .contentType("application/json").content("{\"effectiveDate\":\"2026-01-01\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/jcieccs/loan-requests/1/reject").with(asEmployee(e))
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void employee_cannotCreateAJciEccsLoanDirectly_orSanctionACpfLoan() throws Exception {
        Employee e = freshEmployee("NODIR");
        memberFor(e);

        mvc.perform(post("/api/jcieccs/loans").with(asEmployee(e)).contentType("application/json")
                        .content("{\"employeeCode\":\"" + e.getEmployeeCode() + "\",\"productCode\":\"TERM\",\"sanctionedAmount\":10000,"
                                + "\"applicationDate\":\"2026-01-01\",\"sanctionDate\":\"2026-01-01\",\"disbursementDate\":\"2026-01-01\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/v1/payroll/trust/loans/1/sanction").with(asEmployee(e)).contentType("application/json")
                        .content("{\"sanctionedAmount\":1000,\"sanctionOrderNo\":\"X\",\"sanctionDate\":\"2026-01-01\",\"totalInstallments\":1,\"interestInstallments\":1}"))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- JCIECCS_PREPARE vs JCIECCS_APPROVE

    @Test
    void jciEccsMaker_holdingOnlyPrepare_cannotApprove() throws Exception {
        Employee applicant = freshEmployee("MKAP");
        memberFor(applicant);
        var request = submitNewLoanRequest(applicant, "TERM", "60000", "12");

        Employee maker = freshEmployee("MK");
        grantRole(maker, "JCIECCS_MAKER"); // V94: JCIECCS_VIEW + JCIECCS_PREPARE only

        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(asBareAuthenticated(maker))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void jciEccsAdmin_holdingApprove_canApproveSomeoneElsesRequest() throws Exception {
        Employee applicant = freshEmployee("ADAP");
        memberFor(applicant);
        var request = submitNewLoanRequest(applicant, "EMERGENCY", "20000", "6");

        Employee checker = freshEmployee("CHK");
        grantRole(checker, "JCIECCS_ADMIN"); // V94: JCIECCS_VIEW + JCIECCS_APPROVE + ...

        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(asBareAuthenticated(checker))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.resultingLoanId").exists());
    }

    @Test
    void legacyCoopAdminRole_canApprove_butLegacyFinanceOrSuperAdminCannot() throws Exception {
        Employee applicant = freshEmployee("LGAP");
        memberFor(applicant);
        var request = submitNewLoanRequest(applicant, "TERM", "70000", "12");

        Employee financeAdmin = freshEmployee("FADM");
        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(withLegacyRole(financeAdmin, "FINANCE_ADMIN"))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isForbidden());

        Employee superAdmin = freshEmployee("SADM");
        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(withLegacyRole(superAdmin, "SUPER_ADMIN"))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isForbidden());

        Employee coopAdmin = freshEmployee("COAD");
        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(withLegacyRole(coopAdmin, "COOP_ADMIN"))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- self-approval denial even with checker authority

    @Test
    void applicantHoldingCheckerAuthority_cannotApproveTheirOwnRequest() throws Exception {
        Employee e = freshEmployee("SELFCHK");
        memberFor(e);
        grantRole(e, "JCIECCS_ADMIN"); // the applicant separately holds real checker authority

        var request = submitNewLoanRequest(e, "TERM", "45000", "12");

        mvc.perform(post("/api/jcieccs/loan-requests/" + request.id + "/approve").with(asBareAuthenticated(e))
                        .contentType("application/json")
                        .content("{\"effectiveDate\":\"2026-01-01\",\"expectedVersion\":" + request.version + "}"))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- widened CPF / JCIECCS self-access

    @Test
    void cpfLoanSelfAccess_ownEmployeeIdSucceeds_otherEmployeeIdForbidden() throws Exception {
        Employee owner = freshEmployee("CPFOWN");
        CpfLoanApplication loan = cpfLoanApplications.save(
                new CpfLoanApplication("CPFL-JLHS-" + owner.getId(), owner, CpfLoanType.REFUNDABLE_LOAN, "HOUSING", new BigDecimal("50000")));

        mvc.perform(get("/api/v1/payroll/trust/loans/employee/" + owner.getId()).with(asEmployee(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(loan.getId().intValue()));
        mvc.perform(get("/api/v1/payroll/trust/loans/" + loan.getId() + "/recovery-history").with(asEmployee(owner)))
                .andExpect(status().isOk());

        Employee other = freshEmployee("CPFOTH");
        mvc.perform(get("/api/v1/payroll/trust/loans/employee/" + owner.getId()).with(asEmployee(other)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payroll/trust/loans/" + loan.getId() + "/recovery-history").with(asEmployee(other)))
                .andExpect(status().isForbidden());
    }

    @Test
    void jciEccsLoanSelfAccess_ownEmployeeIdSucceeds_otherEmployeeIdForbidden() throws Exception {
        Employee owner = freshEmployee("JEOWN");
        memberFor(owner);
        var loan = jciEccsLoanService.createLoan(new JciEccsLoanCreateRequest(owner.getEmployeeCode(), JciEccsLoanProductCode.TERM,
                new BigDecimal("90000"), 12, LocalDate.now(), LocalDate.now(), LocalDate.now()), owner.getId(), "setup");

        mvc.perform(get("/api/jcieccs/loans/employee/" + owner.getId()).with(asBareAuthenticated(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(loan.id().intValue()));
        mvc.perform(get("/api/jcieccs/loans/" + loan.id() + "/schedule").with(asBareAuthenticated(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(12)));

        Employee other = freshEmployee("JEOTH");
        mvc.perform(get("/api/jcieccs/loans/employee/" + owner.getId()).with(asEmployee(other)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/jcieccs/loans/" + loan.id() + "/schedule").with(asEmployee(other)))
                .andExpect(status().isForbidden());
    }

    @Test
    void mappedStaffWithoutEmployeeRole_canUseSelfServiceButNotAnotherEmployeesData() throws Exception {
        Employee owner = freshEmployee("NOROLE");
        Employee other = freshEmployee("NOROLEOTHER");
        memberFor(owner);
        var auth = asBareAuthenticated(owner);
        mvc.perform(get("/api/jcieccs/loan-requests/mine").with(auth)).andExpect(status().isOk());
        mvc.perform(get("/api/jcieccs/loan-requests/preview/new-loan").with(auth)
                .param("productCode", "EMERGENCY").param("requestedTenureMonths", "10"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/payroll/trust/withdrawal-applications/employee/" + owner.getEmployeeCode()).with(auth))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/payroll/trust/withdrawal-applications/employee/" + other.getEmployeeCode()).with(auth))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/jcieccs/loan-requests").with(auth)).andExpect(status().isForbidden());
        mvc.perform(get("/api/jcieccs/loan-requests/mine")
                .with(jwt().jwt(j -> j.subject("unmapped"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void migratedPersonnelCodeMembership_hasSameOwnershipForListScheduleAndPreview() throws Exception {
        Employee owner = freshEmployee("LEGACY");
        owner.setEmployeeCode(String.valueOf(SEQ.incrementAndGet()));
        employees.saveAndFlush(owner);
        long legacyEmployeeCode = Long.parseLong(owner.getEmployeeCode());
        jciEccsMembers.saveAndFlush(new JciEccsMember(legacyEmployeeCode, "LEGACY-" + legacyEmployeeCode,
                LocalDate.now().minusYears(3), LocalDate.now().minusYears(3)));
        var loan = jciEccsLoanService.createLoan(new JciEccsLoanCreateRequest(owner.getEmployeeCode(), JciEccsLoanProductCode.TERM,
                new BigDecimal("90000"), 12, LocalDate.now(), LocalDate.now(), LocalDate.now()), owner.getId(), "setup");
        var auth = asBareAuthenticated(owner);
        mvc.perform(get("/api/jcieccs/loans/employee/" + owner.getId()).with(auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(loan.id().intValue()));
        mvc.perform(get("/api/jcieccs/loans/" + loan.id() + "/schedule").with(auth)).andExpect(status().isOk());
        mvc.perform(get("/api/jcieccs/loan-requests/preview/restructure").with(auth)
                .param("loanId", loan.id().toString()).param("requestedTenureMonths", "12"))
                .andExpect(status().isOk());
        Employee other = freshEmployee("LEGACYOTHER");
        mvc.perform(get("/api/jcieccs/loans/" + loan.id() + "/schedule").with(asBareAuthenticated(other)))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- helper

    private record CreatedRequest(long id, long version) {
    }

    private CreatedRequest submitNewLoanRequest(Employee applicant, String productCode, String amount, String tenure) throws Exception {
        String body = "{\"productCode\":\"" + productCode + "\",\"requestedAmount\":" + amount + ",\"requestedTenureMonths\":" + tenure + "}";
        String response = mvc.perform(post("/api/jcieccs/loan-requests/new-loan").with(asEmployee(applicant))
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        var node = json.readTree(response);
        return new CreatedRequest(node.get("id").asLong(), node.get("version").asLong());
    }
}
