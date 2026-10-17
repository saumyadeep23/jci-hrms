package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.TravelClaimJourneyLegRequest;
import in.gov.jci.hrms.dto.TravelClaimPhysicalBillReceiptRequest;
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
import in.gov.jci.hrms.service.TravelClaimPhysicalBillReceiptService;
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
 * TA5: HTTP RBAC for the Finance Bill Examination, Approval, and Payment Recording workspace.
 * Uses real Spring SecurityConfig + DB-backed RBAC against the real FIN_MAKER_DISB/FIN_ADMIN_DISB/
 * FIN_ADMIN roles (no mocked authorization) - validates the actual V219 role_permissions grants.
 * Disposable Testcontainers PostgreSQL; never touches operational jcihrms.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TravelClaimFinanceApprovalSecurityIT {

    private static final AtomicInteger SEQ = new AtomicInteger((int) (System.currentTimeMillis() % 500_000) + 600_000);
    private static final byte[] PDF_BYTES = "%PDF-1.4 fake pdf content".getBytes(StandardCharsets.US_ASCII);
    private static final String BASE = "/api/v1/travel-claims/finance";

    @Autowired private MockMvc mvc;
    @Autowired private EmployeeRepository employees;
    @Autowired private ApplicationUserRepository users;
    @Autowired private UserRoleAssignmentRepository roleAssignments;
    @Autowired private DepartmentRepository departments;
    @Autowired private DesignationRepository designations;
    @Autowired private TravelClaimService claimService;
    @Autowired private TravelClaimJourneyLegService legService;
    @Autowired private TravelClaimDocumentService documentService;
    @Autowired private TravelClaimPhysicalBillReceiptService receiptService;

    private final List<Long> grants = new ArrayList<>();
    private Department dept;
    private Designation desig;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        dept = departments.save(new Department("TFAS-D" + n, "Travel Claim Finance Security Dept " + n));
        desig = designations.save(new Designation("TFAS Officer " + n));
    }

    @AfterEach
    void cleanUp() {
        grants.forEach(id ->
                roleAssignments.findById(id).ifPresent(a -> {
                    if (a.getRevokedAt() == null) {
                        a.revoke(null, "TA5 security IT cleanup");
                        roleAssignments.save(a);
                    }
                }));
    }

    // ---- Fixtures -----------------------------------------------------------

    private Employee freshEmployee(String tag) {
        int n = SEQ.incrementAndGet();
        String pan = "ZTFA" + (char) ('A' + n % 26) + String.format("%04d", n % 10000) + "Q";
        Employee e = new Employee("TFAS" + tag + n, Salutation.MR, "First" + n, "Last" + n, Gender.MALE,
                LocalDate.of(1990, 1, 1), MaritalStatus.SINGLE,
                pan, "CPFTFAS" + n,
                n + "@tfas.test", "9" + String.format("%09d", n), LocalDate.of(2020, 1, 1), dept, desig);
        return employees.save(e);
    }

    private void grantRole(Employee e, String roleCode) {
        ApplicationUser u = users.save(new ApplicationUser(e, "tfas-" + roleCode.toLowerCase() + "-" + e.getId()));
        Long grantId = roleAssignments.save(new UserRoleAssignment(u, roleCode, ScopeType.ALL_JCI, null, null)).getId();
        grants.add(grantId);
    }

    private RequestPostProcessor jwtFor(Employee e) {
        return jwt().jwt(j -> j.subject("tfas-" + e.getId()).claim("employee_id", e.getId()));
    }

    /** Drives a fresh claim all the way to HR_APPROVED directly via the service layer - this test only exercises TA5's HTTP boundary. */
    private TravelClaimResponse hrApprovedClaim(Employee owner, Employee hr) {
        TravelClaimRequest req = new TravelClaimRequest(
                "OO/2026/TEST/FINSEC", LocalDate.of(2026, 3, 1), "Official tour",
                "Approved by HOD", LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 5),
                BigDecimal.valueOf(500), null, "OUTSTATION");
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
        var submitted = claimService.submit(claim.id(), owner.getEmployeeCode(), UUID.randomUUID().toString());
        receiptService.record(submitted.id(), hr.getId(), new TravelClaimPhysicalBillReceiptRequest("RECEIVED", null));
        receiptService.confirmCheckComplete(submitted.id(), hr.getId());
        receiptService.forwardToFinance(submitted.id(), hr.getId(), "Forwarded");
        return claimService.getClaim(submitted.id());
    }

    // ---- Unauthorised roles -------------------------------------------------------

    @Test
    void unauthenticated_is401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    @Test
    void noRole_cannotViewWorkspace() throws Exception {
        Employee noAccess = freshEmployee("NOACC");
        mvc.perform(get(BASE).with(jwtFor(noAccess))).andExpect(status().isForbidden());
    }

    @Test
    void noRole_cannotExamineOrApprove() throws Exception {
        Employee owner = freshEmployee("OWN1");
        Employee hr = freshEmployee("HR1");
        Employee noAccess = freshEmployee("NOACC2");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(post(BASE + "/" + claim.id() + "/examination").with(jwtFor(noAccess))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(noAccess))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrAdminBill_canViewFinanceWorkspaceReadOnly_butCannotExamineReturnOrApprove() throws Exception {
        Employee owner = freshEmployee("OWN2");
        Employee hr = freshEmployee("HR2");
        grantRole(hr, "HR_ADMIN_BILL");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(get(BASE).with(jwtFor(hr))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/" + claim.id()).with(jwtFor(hr))).andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/examination").with(jwtFor(hr))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(hr))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(hr))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isForbidden());
    }

    // ---- FIN_MAKER_DISB: view + examine only ----------------------------------------

    @Test
    void finMakerDisb_canViewAndExamine_butNotReturnOrApprove() throws Exception {
        Employee owner = freshEmployee("OWN3");
        Employee hr = freshEmployee("HR3");
        Employee maker = freshEmployee("MAKER");
        grantRole(maker, "FIN_MAKER_DISB");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(get(BASE).with(jwtFor(maker))).andExpect(status().isOk());
        mvc.perform(get(BASE + "/" + claim.id()).with(jwtFor(maker))).andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/examination").with(jwtFor(maker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Consistent with the pinned snapshot\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(maker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"test\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(maker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isForbidden());
    }

    // ---- FIN_ADMIN_DISB: full checker authority -------------------------------------

    @Test
    void finAdminDisb_canReturnToHr_withReason_deniedWithoutReason() throws Exception {
        Employee owner = freshEmployee("OWN4");
        Employee hr = freshEmployee("HR4");
        Employee checker = freshEmployee("ADMDISB");
        grantRole(checker, "FIN_ADMIN_DISB");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Total does not reconcile\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void finAdminDisb_cannotApproveWhileReturnedToHr_canApproveAfterHrReforwards() throws Exception {
        Employee owner = freshEmployee("OWN5");
        Employee hr = freshEmployee("HR5");
        Employee checker = freshEmployee("ADMDISB2");
        grantRole(hr, "HR_ADMIN_BILL");
        grantRole(checker, "FIN_ADMIN_DISB");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"needs correction\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isBadRequest());

        // HR's own re-forward, gated by its own pre-existing TRAVEL_CLAIM_FORWARD_TO_FINANCE permission
        mvc.perform(post(BASE + "/" + claim.id() + "/hr-reforward").with(jwtFor(checker)))
                .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + claim.id() + "/hr-reforward").with(jwtFor(hr))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"corrected\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isOk());
    }

    @Test
    void hrMakerBill_cannotReforwardAfterFinanceReturn() throws Exception {
        Employee owner = freshEmployee("OWN6");
        Employee hr = freshEmployee("HR6");
        Employee checker = freshEmployee("ADMDISB3");
        Employee hrMaker = freshEmployee("HRMAKER");
        grantRole(hrMaker, "HR_MAKER_BILL");
        grantRole(checker, "FIN_ADMIN_DISB");
        var claim = hrApprovedClaim(owner, hr);
        mvc.perform(post(BASE + "/" + claim.id() + "/return-to-hr").with(jwtFor(checker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"needs correction\"}"))
                .andExpect(status().isOk());

        mvc.perform(post(BASE + "/" + claim.id() + "/hr-reforward").with(jwtFor(hrMaker)))
                .andExpect(status().isForbidden());
    }

    // ---- FIN_ADMIN: supervisory, same full checker authority ------------------------

    @Test
    void finAdmin_hasSupervisoryAccess_canApproveDirectly() throws Exception {
        Employee owner = freshEmployee("OWN7");
        Employee hr = freshEmployee("HR7");
        Employee supervisor = freshEmployee("SUP");
        grantRole(supervisor, "FIN_ADMIN");
        var claim = hrApprovedClaim(owner, hr);

        mvc.perform(post(BASE + "/" + claim.id() + "/approve").with(jwtFor(supervisor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approvedNetClaim\":4500}"))
                .andExpect(status().isOk());
    }
}
