package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimRequest;
import in.gov.jci.hrms.dto.TravelClaimResponse;
import in.gov.jci.hrms.entity.ApplicationUser;
import in.gov.jci.hrms.entity.Department;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.Gender;
import in.gov.jci.hrms.entity.MaritalStatus;
import in.gov.jci.hrms.entity.Salutation;
import in.gov.jci.hrms.entity.ScopeType;
import in.gov.jci.hrms.entity.UserRoleAssignment;
import in.gov.jci.hrms.repository.ApplicationUserRepository;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.UserRoleAssignmentRepository;
import in.gov.jci.hrms.service.TravelClaimDocumentService;
import in.gov.jci.hrms.service.TravelClaimJourneyLegService;
import in.gov.jci.hrms.service.TravelClaimService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TA4: HTTP RBAC for the HR Bill Receipt and Verification workspace. Uses real Spring
 * SecurityConfig + DB-backed RBAC against the real HR_MAKER_BILL/HR_ADMIN_BILL/HR_ADMIN roles
 * (no mocked authorization) - validates the actual V217 role_permissions grants.
 * Disposable Testcontainers PostgreSQL; never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TravelClaimPhysicalBillReceiptSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 800_000);
    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final String BASE = "/api/v1/travel-claims/hr";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private ApplicationUserRepository users;
    @Autowired private UserRoleAssignmentRepository roleAssignments;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimDocumentService documentService;

    private final List<Long> grants = new ArrayList<>();
    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("TCRS-D" + n, "Travel Claim Receipt Security Dept " + n));
        desig = designations.save(new Designation("TCRS Officer " + n));
    }

    @AfterEach
    void cleanUp() {
        grants.forEach(id ->
                roleAssignments.findById(id).ifPresent(a -> {
                    if (a.getRevokedAt() == null) {
                        a.revoke(null, "TA4 security IT cleanup");
                        roleAssignments.save(a);
                    }
                }));
    }

    // ---- Fixtures -----------------------------------------------------------

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        // PAN must match the standard 5-letter + 4-digit + 1-letter format (ck_employees_pan_number) -
        // the varying-length tag cannot go directly into it, unlike the employee code.
        String pan = "ZTCR" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("TCRS" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFTCRS" + n,
                n + "@tcrs.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private void grantRole(Employee e, String roleCode) {
        ApplicationUser u = users.save(new ApplicationUser(e, "tcrs-" + roleCode.toLowerCase() + "-" + e.getId()));
        Long grantId = roleAssignments.save(new UserRoleAssignment(u, roleCode, ScopeType.ALL_JCI, null, null)).getId();
        grants.add(grantId);
    }

    private RequestPostProcessor jwtFor(Employee e) {
        return jwt().jwt(j -> j.subject("tcrs-" + e.getId()).claim("employee_id", e.getId()));
    }

    private TravelClaimResponse submittedClaim(Employee owner) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/SEC", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                null, null, "OUTSTATION");
        var claim = claimService.createDraft(req, owner.getEmployeeCode());
        var legReq = new TravelClaimJourneyLegRequest(
                "Kolkata", LocalDate.of(2026, 3, 1), LocalTime.of(9, 0), "Delhi", LocalDate.of(2026, 3, 1), LocalTime.of(18, 0),
                "AIR", "Economy", null, "TICKET-1", BigDecimal.valueOf(5000),
                null, null, null, false, null, false, null, "Tour", null,
                null, null, null, null, false, null);
        var leg = legService.addLeg(claim.id(), owner.getEmployeeCode(), legReq).get(0);
        documentService.upload(claim.id(), owner.getEmployeeCode(), "TOUR_PRIOR_APPROVAL", null, null,
                new MockMultipartFile("file", "approval.pdf", "application/pdf", PDF_BYTES));
        documentService.upload(claim.id(), owner.getEmployeeCode(), "AIR_TICKET", leg.id(), null,
                new MockMultipartFile("file", "ticket.pdf", "application/pdf", PDF_BYTES));
        return claimService.submit(claim.id(), owner.getEmployeeCode(), UUID.randomUUID().toString());
    }

    // ---- Unauthorised roles -------------------------------------------------------

    @Test
    void noRole_cannotViewWorkspace() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        mvc.perform(get(BASE + "/physical-bill-receipts").with(jwtFor(noAccess)))
                .andExpect(status().isForbidden());
    }

    @Test
    void noRole_cannotRecordReceipt() throws Exception {
        Employee owner = freshEmployee("OWN1");
        Employee noAccess = freshEmployee("NOACC2");
        var claim = submittedClaim(owner);

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt").with(jwtFor(noAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"RECEIVED\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticated_is401() throws Exception {
        mvc.perform(get(BASE + "/physical-bill-receipts"))
                .andExpect(status().isUnauthorized());
    }

    // ---- HR_MAKER_BILL: view + record only ------------------------------------------

    @Test
    void hrMakerBill_canViewAndRecord_butNotRevokeConfirmOrForward() throws Exception {
        Employee owner = freshEmployee("OWN2");
        Employee maker = freshEmployee("MAKER");
        grantRole(maker, "HR_MAKER_BILL");
        var claim = submittedClaim(owner);

        mvc.perform(get(BASE + "/physical-bill-receipts").with(jwtFor(maker)))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt").with(jwtFor(maker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"RECEIVED\",\"remarks\":\"received at counter\"}"))
                .andExpect(status().isOk());

        // HR_MAKER_BILL cannot correct/revoke a final receipt decision
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/revoke").with(jwtFor(maker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"test\"}"))
                .andExpect(status().isForbidden());

        // HR_MAKER_BILL cannot confirm the check complete
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/confirm").with(jwtFor(maker)))
                .andExpect(status().isForbidden());

        // HR_MAKER_BILL cannot forward to Finance
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(maker)))
                .andExpect(status().isForbidden());
    }

    // ---- HR_ADMIN_BILL: full checker authority --------------------------------------

    @Test
    void hrAdminBill_canForward_onlyAfterPhysicalReceiptAndCheckComplete() throws Exception {
        Employee owner = freshEmployee("OWN3");
        Employee checker = freshEmployee("ADMBILL");
        grantRole(checker, "HR_ADMIN_BILL");
        var claim = submittedClaim(owner);

        // Forward is rejected (business rule, not RBAC) before the physical bill is received
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(checker)))
                .andExpect(status().isBadRequest());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"RECEIVED\"}"))
                .andExpect(status().isOk());

        // Still rejected: check-complete confirmation has not happened yet
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(checker)))
                .andExpect(status().isBadRequest());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/confirm").with(jwtFor(checker)))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(checker)))
                .andExpect(status().isOk());
    }

    @Test
    void hrAdminBill_canRevokeWithReason_deniedWithoutReason() throws Exception {
        Employee owner = freshEmployee("OWN4");
        Employee checker = freshEmployee("ADMBILL2");
        grantRole(checker, "HR_ADMIN_BILL");
        var claim = submittedClaim(owner);

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"RECEIVED\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/revoke").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/revoke").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Mis-recorded by maker\"}"))
                .andExpect(status().isOk());
    }

    // ---- HR_ADMIN: supervisory, same full checker authority -------------------------

    @Test
    void hrAdmin_canForward_onlyAfterPhysicalReceiptAndCheckComplete() throws Exception {
        Employee owner = freshEmployee("OWN5");
        Employee admin = freshEmployee("ADMIN");
        grantRole(admin, "HR_ADMIN");
        var claim = submittedClaim(owner);

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(admin)))
                .andExpect(status().isBadRequest());

        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt").with(jwtFor(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"RECEIVED\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/confirm").with(jwtFor(admin)))
                .andExpect(status().isOk());
        mvc.perform(post(BASE + "/claims/" + claim.id() + "/physical-bill-receipt/forward").with(jwtFor(admin)))
                .andExpect(status().isOk());
    }
}
