package in.gov.jci.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.service.LeavePolicyFixture;
import in.gov.jci.hrms.service.ClaimSupplementaryBillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP security, DB-backed grants and SQL scope predicates, with the dormant controller enabled. */
@SpringBootTest(properties = "hrms.features.medical-claims.enabled=true")
@AutoConfigureMockMvc
@Transactional
class MedicalCeaAuthorizationSecurityIT extends LeavePolicyFixture {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired RegionalOfficeRepository offices;
    @Autowired ApplicationUserRepository users;
    @Autowired UserRoleAssignmentRepository grants;
    @Autowired MedicalClaimRepository medical;
    @Autowired MedicalClaimItemRepository items;
    @Autowired EmployeeCeaClaimRepository cea;
    @Autowired ClaimSupplementaryBillService supplementary;
    @Autowired DepartmentalPurchaseCentreRepository dpcs;

    private Employee north, south, sub, head, reviewer, finance, allJci, hoReviewer;
    private RegionalOffice roNorth, roSouth, subordinate, ho;
    private MedicalClaim ownClaim, otherClaim, subClaim, hoClaim;
    private EmployeeCeaClaim ownCea, otherCea;

    @BeforeEach void setUpClaims() {
        roNorth = offices.save(new RegionalOffice("71", "Claim North " + seq, "State", CityClass.X, true));
        roSouth = offices.save(new RegionalOffice("72", "Claim South " + seq, "State", CityClass.X, true));
        subordinate = new RegionalOffice("73", "Claim Sub " + seq, "State", CityClass.X, true);
        subordinate.setOfficeType(OfficeType.SUBORDINATE_OFFICE);
        subordinate.setParentRoId(roNorth.getId()); subordinate = offices.save(subordinate);
        ho = new RegionalOffice("74", "Claim HO " + seq, "State", CityClass.X, true);
        ho.setOfficeType(OfficeType.HEAD_OFFICE); ho = offices.save(ho);
        north = at(regular("MCN", Gender.MALE), roNorth);
        south = at(regular("MCS", Gender.FEMALE), roSouth);
        sub = at(regular("MCU", Gender.MALE), subordinate);
        head = at(regular("MCH", Gender.MALE), ho);
        reviewer = at(regular("MCR", Gender.FEMALE), roNorth);
        finance = at(regular("MCF", Gender.MALE), roNorth);
        allJci = regular("MCA", Gender.MALE);
        hoReviewer = at(regular("MCB", Gender.FEMALE), ho);
        grant(north, "USER", ScopeType.SELF);
        grant(south, "USER", ScopeType.SELF);
        grant(reviewer, "HR_MAKER_PERS", ScopeType.OFFICE);
        grant(reviewer, "HR_MAKER_BILL", ScopeType.OFFICE);
        grant(finance, "FIN_ADMIN_DISB", ScopeType.OFFICE);
        grant(allJci, "HR_ADMIN", ScopeType.ALL_JCI);
        grant(hoReviewer, "HR_MAKER_BILL", ScopeType.HO);
        ownClaim = claim(north); otherClaim = claim(south); subClaim = claim(sub); hoClaim = claim(head);
        ownCea = ceaClaim(north); otherCea = ceaClaim(south);
    }

    private Employee at(Employee e, RegionalOffice office) { e.setRegionalOffice(office); return employees.save(e); }
    private void grant(Employee e, String role, ScopeType scope) {
        ApplicationUser u = users.findByEmployee_Id(e.getId()).orElseGet(() -> users.save(new ApplicationUser(e, "claim-" + e.getId())));
        grants.saveAndFlush(new UserRoleAssignment(u, role, scope, null, null));
    }
    private RequestPostProcessor as(Employee e) {
        return jwt().jwt(j -> j.subject("claim-" + e.getId()).claim("employee_id", e.getId()))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }
    private MedicalClaim claim(Employee e) {
        MedicalClaim c = new MedicalClaim("TEST-MC-" + e.getId(), e, null);
        c.setTotalClaimedAmount(new BigDecimal("100")); c = medical.saveAndFlush(c);
        items.saveAndFlush(new MedicalClaimItem(c, ExpenseType.CONSULTATION, new BigDecimal("100"), "SYNTHETIC", LocalDate.now()));
        return c;
    }
    private EmployeeCeaClaim ceaClaim(Employee e) {
        EmployeeDependent d = new EmployeeDependent(e, "Synthetic child", FamilyRelationshipType.SON, true, false);
        d.setDateOfBirth(LocalDate.of(2015, 1, 1)); d = dependents.saveAndFlush(d);
        return cea.saveAndFlush(new EmployeeCeaClaim("TEST-CEA-" + e.getId(), e, d, "2026-2027", CeaClaimType.CEA,
                "Synthetic School", "V", LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31), BigDecimal.TEN, BigDecimal.TEN));
    }
    private Set<Long> ids(String url, Employee caller) throws Exception {
        JsonNode rows = json.readTree(mvc.perform(get(url).with(as(caller))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        if (rows.has("content")) rows = rows.get("content");
        Set<Long> result = new HashSet<>(); rows.forEach(row -> result.add(row.get("id").asLong())); return result;
    }

    @Test void legacySelfReadAndListCannotReadAnotherClaimant() throws Exception {
        mvc.perform(get("/api/reimbursements/medical/" + ownClaim.getId()).with(as(north))).andExpect(status().isOk());
        mvc.perform(get("/api/reimbursements/medical/" + otherClaim.getId()).with(as(north))).andExpect(status().isForbidden());
        assertThat(ids("/api/reimbursements/medical?size=500", north)).containsExactly(ownClaim.getId());
    }
    @Test void legacyCreateCannotForgeEmployeeOrDependent() throws Exception {
        String payload = "{\"claimNumber\":\"FORGED\",\"employeeId\":" + south.getId()
                + ",\"contractOverride\":false,\"items\":[{\"expenseType\":\"CONSULTATION\",\"claimedAmount\":100,\"billNumber\":\"SYNTHETIC\",\"billDate\":\"2026-10-01\"}]}";
        mvc.perform(post("/api/reimbursements/medical").with(as(north)).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        String dependentPayload = payload.replace(south.getId().toString(), north.getId().toString())
                .replace("\"contractOverride\"", "\"dependentId\":" + otherCea.getDependent().getId() + ",\"contractOverride\"");
        mvc.perform(post("/api/reimbursements/medical").with(as(north)).contentType(MediaType.APPLICATION_JSON).content(dependentPayload))
                .andExpect(status().isNotFound());
    }
    @Test void legacySubmitChecksOwnershipBeforeMutation() throws Exception {
        mvc.perform(post("/api/reimbursements/medical/" + otherClaim.getId() + "/submit").with(as(north)))
                .andExpect(status().isForbidden());
        assertThat(medical.findById(otherClaim.getId()).orElseThrow().getStatus()).isEqualTo(ReimbursementClaimStatus.DRAFT);
        mvc.perform(post("/api/reimbursements/medical/" + ownClaim.getId() + "/submit").with(as(north))).andExpect(status().isOk());
    }
    @Test void legacyReviewCannotCrossOfficeOrUseForgedJwtRoles() throws Exception {
        mvc.perform(post("/api/reimbursements/medical/" + otherClaim.getId() + "/approve").param("approvedBy", "spoof")
                .with(as(finance))).andExpect(status().isForbidden());
        mvc.perform(post("/api/reimbursements/medical/" + ownClaim.getId() + "/approve").param("approvedBy", "spoof")
                .with(jwt().jwt(j -> j.claim("employee_id", north.getId())).authorities(new SimpleGrantedAuthority("ROLE_FINANCE_ADMIN"))))
                .andExpect(status().isForbidden());
    }
    @Test void legacyCannotChangeModernSubmission() throws Exception {
        ownClaim.setCurrentVersion(1); medical.saveAndFlush(ownClaim);
        mvc.perform(post("/api/reimbursements/medical/" + ownClaim.getId() + "/submit").with(as(north)))
                .andExpect(status().isForbidden());
    }
    @Test void medicalReviewerOfficeRegionHoAndAllJciQueries() throws Exception {
        for (MedicalClaim c : new MedicalClaim[]{ownClaim, otherClaim, subClaim, hoClaim}) c.setStatus(ReimbursementClaimStatus.SUBMITTED);
        medical.flush();
        String queue = "/api/v1/medical-claims/bill-section/claims";
        assertThat(ids(queue, reviewer)).containsExactly(ownClaim.getId());
        grant(reviewer, "HR_MAKER_BILL", ScopeType.REGION);
        assertThat(ids(queue, reviewer)).containsExactlyInAnyOrder(ownClaim.getId(), subClaim.getId());
        reviewer.setRegionalOffice(subordinate); employees.saveAndFlush(reviewer);
        assertThat(ids(queue, reviewer)).containsExactlyInAnyOrder(ownClaim.getId(), subClaim.getId());
        assertThat(ids(queue, hoReviewer)).containsExactly(hoClaim.getId());
        assertThat(ids(queue, allJci)).contains(ownClaim.getId(), otherClaim.getId(), subClaim.getId(), hoClaim.getId());
    }
    @Test void medicalReviewerCannotReadOtherOfficeDetailHistoryOrMutate() throws Exception {
        String root = "/api/v1/medical-claims/bill-section/claims/" + otherClaim.getId();
        mvc.perform(get(root).with(as(reviewer))).andExpect(status().isForbidden());
        mvc.perform(get(root + "/history").with(as(reviewer))).andExpect(status().isForbidden());
        mvc.perform(post(root + "/physical-receipt").with(as(reviewer)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"RECEIVED\"}")).andExpect(status().isForbidden());
    }
    @Test void medicalDashboardDoesNotCountOtherOfficeClaims() throws Exception {
        ownClaim.setStatus(ReimbursementClaimStatus.SUBMITTED); otherClaim.setStatus(ReimbursementClaimStatus.SUBMITTED); medical.flush();
        mvc.perform(get("/api/v1/medical-claims/dashboard/bill-section").with(as(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingReceiptCount").value(1));
    }
    @Test void portalCannotSwapEmployeeCodeEvenWithBroadSubmitScope() throws Exception {
        grant(north, "USER", ScopeType.ALL_JCI);
        mvc.perform(get("/api/v1/medical-claims/portal/employee/" + south.getEmployeeCode() + "/claims/" + otherClaim.getId())
                .with(as(north))).andExpect(status().isForbidden());
    }
    @Test void portalCannotSwapClaimDocumentLineOrSubmissionUnderOwnCode() throws Exception {
        String root = "/api/v1/medical-claims/portal/employee/" + north.getEmployeeCode() + "/claims/" + otherClaim.getId();
        for (String suffix : new String[]{"", "/documents", "/bill-lines", "/submissions/1/admissibility", "/print"}) {
            mvc.perform(get(root + suffix).with(as(north))).andExpect(status().is4xxClientError());
        }
    }
    @Test void authorityHistoryIsNotAvailableToArbitraryAuthenticatedEmployee() throws Exception {
        mvc.perform(get("/api/v1/medical-claims/authority/claims/" + otherClaim.getId() + "/history").with(as(north)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/medical-claims/authority/claims/" + ownClaim.getId() + "/history").with(as(north)))
                .andExpect(status().isOk());
    }
    @Test void ceaReviewerQueuesDetailsHistoryAndDownloadsAreScoped() throws Exception {
        assertThat(ids("/api/v1/admin/cea-claims", reviewer)).containsExactly(ownCea.getId());
        assertThat(ids("/api/v1/admin/cea-claims/pending-verification", reviewer)).containsExactly(ownCea.getId());
        String root = "/api/v1/admin/cea-claims/" + otherCea.getId();
        for (String suffix : new String[]{"", "/history", "/documents/123/download"})
            mvc.perform(get(root + suffix).with(as(reviewer))).andExpect(status().isForbidden());
    }
    @Test void ceaDashboardAndRegisterTotalsAreScopedBeforeAggregation() throws Exception {
        mvc.perform(get("/api/v1/admin/cea-claims/dashboard").with(as(finance))).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClaimedAmount").value(10));
        mvc.perform(get("/api/v1/admin/cea-claims/register").param("regionalOfficeId", roSouth.getId().toString()).with(as(finance)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
    }
    @Test void ceaFinanceCannotRejectHrStageOrCrossOfficeVerifiedClaim() throws Exception {
        String root = "/api/v1/admin/cea-claims/";
        mvc.perform(put(root + ownCea.getId() + "/reject").with(as(finance)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Test\"}")).andExpect(status().isForbidden());
        otherCea.setClaimStatus(CeaClaimStatus.VERIFIED); cea.flush();
        mvc.perform(put(root + otherCea.getId() + "/reject").with(as(finance)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Test\"}")).andExpect(status().isForbidden());
        assertThat(otherCea.getClaimStatus()).isEqualTo(CeaClaimStatus.VERIFIED);
    }
    @Test void missingIdentityAndUnauthenticatedRequestsCannotReadClaims() throws Exception {
        mvc.perform(get("/api/reimbursements/medical/" + ownClaim.getId())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reimbursements/medical/" + ownClaim.getId()).with(jwt())).andExpect(status().isForbidden());
    }

    @Test void officeGrantWithoutPostingFailsClosedForQueriesAndDetail() throws Exception {
        reviewer.setRegionalOffice(null); employees.saveAndFlush(reviewer);
        ownClaim.setStatus(ReimbursementClaimStatus.SUBMITTED); medical.flush();
        assertThat(ids("/api/v1/medical-claims/bill-section/claims", reviewer)).isEmpty();
        mvc.perform(get("/api/v1/medical-claims/bill-section/claims/" + ownClaim.getId()).with(as(reviewer)))
                .andExpect(status().isForbidden());
    }

    @Test void allJciDoesNotBypassActionPermissionOrPermitSelfApproval() throws Exception {
        grant(north, "USER", ScopeType.ALL_JCI);
        mvc.perform(get("/api/v1/medical-claims/bill-section/claims/" + otherClaim.getId()).with(as(north)))
                .andExpect(status().isForbidden());
        grant(north, "HR_ADMIN", ScopeType.ALL_JCI);
        ownClaim.setStatus(ReimbursementClaimStatus.SUBMITTED); medical.flush();
        mvc.perform(post("/api/v1/medical-claims/bill-section/claims/" + ownClaim.getId() + "/reject")
                .with(as(north)).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Test\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/admin/cea-claims/" + ownCea.getId() + "/verify").with(as(north))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test void medicalFinanceDetailHistoryAndExaminationAreScoped() throws Exception {
        ownClaim.setStatus(ReimbursementClaimStatus.VERIFIED_BY_HR);
        otherClaim.setStatus(ReimbursementClaimStatus.VERIFIED_BY_HR); medical.flush();
        assertThat(ids("/api/v1/medical-claims/finance/claims", finance)).containsExactly(ownClaim.getId());
        String root = "/api/v1/medical-claims/finance/claims/" + otherClaim.getId();
        mvc.perform(get(root).with(as(finance))).andExpect(status().isForbidden());
        mvc.perform(get(root + "/history").with(as(finance))).andExpect(status().isForbidden());
        mvc.perform(post(root + "/examination").with(as(finance))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/medical-claims/dashboard/finance").with(as(finance)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pendingExaminationCount").value(1));
    }

    @Test void ceaFinanceCanRejectVerifiedSameOfficeClaim() throws Exception {
        ownCea.setClaimStatus(CeaClaimStatus.VERIFIED); cea.flush();
        mvc.perform(put("/api/v1/admin/cea-claims/" + ownCea.getId() + "/reject").with(as(finance))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Synthetic rejection\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.claimStatus").value("REJECTED"));
    }

    @Test void authorityActionsDenyNonHoldersBeforeReadingClaimState() throws Exception {
        String root = "/api/v1/medical-claims/authority/claims/" + otherClaim.getId();
        for (String action : new String[]{"director-finance-concurrence", "managing-director-approval"})
            mvc.perform(post(root + "/" + action).with(as(allJci)).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"Test\"}")).andExpect(status().isForbidden());
    }

    @Test void paymentReadyMedicalAndCeaRowsAreScopedAndPickupCannotCrossOffice() throws Exception {
        grant(reviewer, "HR_ADMIN_BILL", ScopeType.OFFICE);
        ownClaim.setStatus(ReimbursementClaimStatus.APPROVED_BY_FINANCE);
        otherClaim.setStatus(ReimbursementClaimStatus.APPROVED_BY_FINANCE); medical.flush();
        ownCea.setClaimStatus(CeaClaimStatus.BILL_PASSED); otherCea.setClaimStatus(CeaClaimStatus.BILL_PASSED); cea.flush();
        JsonNode rows = json.readTree(mvc.perform(get("/api/v1/claims-bill/payment-ready").with(as(reviewer)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(rows.size()).isEqualTo(2);
        rows.forEach(row -> assertThat(row.get("employeeId").asLong()).isEqualTo(north.getId()));
        mvc.perform(post("/api/v1/claims-bill/medical/" + otherClaim.getId() + "/pickup").with(as(reviewer)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/claims-bill/payroll-readiness").param("cycleYear", "2026").param("cycleMonth", "10")
                .with(as(reviewer))).andExpect(status().isForbidden());
    }

    /**
     * authorize/pay/fail/reverse are RETIRED from this controller (Payments & Remittance Workspace,
     * V272-V275) - RemittanceWorkspaceController is now the sole caller of ClaimSupplementaryBillService
     * .authorize/markPaid/markFailed, inside its own office-scope-enforced maker/checker controls
     * (covered by RemittanceServiceIT). Only verify-payee remains on this controller; the cross-office
     * scope check for it is exercised here.
     */
    @Test void supplementaryPaymentRouteCannotLeakOrChangeOtherOfficeMedicalBills() throws Exception {
        ClaimSupplementaryBill allowed = supplementary.createFor(ClaimSupplementaryBill.MEDICAL_REIMBURSEMENT,
                ownClaim.getId(), ownClaim.getClaimNumber(), north, BigDecimal.TEN, reviewer);
        ClaimSupplementaryBill denied = supplementary.createFor(ClaimSupplementaryBill.MEDICAL_REIMBURSEMENT,
                otherClaim.getId(), otherClaim.getClaimNumber(), south, BigDecimal.TEN, reviewer);
        String root = "/api/v1/claims-bill/supplementary-bills";
        assertThat(ids(root, finance)).containsExactly(allowed.getId());
        mvc.perform(patch(root + "/" + denied.getId() + "/verify-payee").with(as(finance))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Test\",\"paymentReference\":\"SYNTHETIC\",\"paymentDate\":\"2026-10-25\"}"))
                .andExpect(status().isForbidden());
        for (String action : new String[]{"authorize", "pay", "fail", "reverse"}) {
            mvc.perform(patch(root + "/" + denied.getId() + "/" + action).with(as(finance))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"Test\",\"paymentReference\":\"SYNTHETIC\",\"paymentDate\":\"2026-10-25\"}"))
                    .andExpect(status().isNotFound());
        }
    }

    @Test void legacyCreationForAuthenticatedEmployeeStillWorks() throws Exception {
        String body = "{\"claimNumber\":\"LEGIT-" + seq + "\",\"employeeId\":" + north.getId()
                + ",\"items\":[{\"expenseType\":\"CONSULTATION\",\"claimedAmount\":100,\"billNumber\":\"SYNTHETIC\",\"billDate\":\"2026-10-01\"}]}";
        mvc.perform(post("/api/reimbursements/medical").with(as(north)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(north.getId()));
    }

    @Test void legacyApprovalUsesAuthenticatedActorRatherThanRequestParameter() throws Exception {
        ownClaim.setStatus(ReimbursementClaimStatus.VERIFIED_BY_HR); medical.flush();
        mvc.perform(post("/api/reimbursements/medical/" + ownClaim.getId() + "/approve").with(as(finance))
                .param("approvedBy", "spoofed-finance-identity")).andExpect(status().isOk());
        assertThat(ownClaim.getApprovedByFinance()).isEqualTo("claim-" + finance.getId());
    }

    @Test void officeQueriesAndDirectChecksUseTheSameDpcPostingFallback() throws Exception {
        DepartmentalPurchaseCentre dpc = dpcs.saveAndFlush(new DepartmentalPurchaseCentre(
                roNorth, "7101", "Synthetic claim DPC", "District", "State", true));
        for (Employee e : new Employee[]{north, reviewer}) {
            e.setRegionalOffice(null); e.setDepartmentalPurchaseCentre(dpc); employees.saveAndFlush(e);
        }
        ownClaim.setStatus(ReimbursementClaimStatus.SUBMITTED); medical.flush();
        assertThat(ids("/api/v1/medical-claims/bill-section/claims", reviewer)).containsExactly(ownClaim.getId());
        mvc.perform(get("/api/v1/medical-claims/bill-section/claims/" + ownClaim.getId()).with(as(reviewer)))
                .andExpect(status().isOk());
        grant(reviewer, "FIN_ADMIN_DISB", ScopeType.OFFICE);
        mvc.perform(get("/api/v1/admin/cea-claims/register").param("regionalOfficeId", roNorth.getId().toString()).with(as(reviewer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1));
    }
}
