package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TravelRoadFinanceApprovalTest {
    private final TravelClaimRepository claims = mock(TravelClaimRepository.class);
    private final TravelClaimCalculationSnapshotRepository snapshots = mock(TravelClaimCalculationSnapshotRepository.class);
    private final TravelClaimJourneyLegRepository legs = mock(TravelClaimJourneyLegRepository.class);
    private final TravelClaimDocumentRepository docs = mock(TravelClaimDocumentRepository.class);
    private final ClaimSupplementaryBillService payments = mock(ClaimSupplementaryBillService.class);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final TravelClaimActionRepository actions = mock(TravelClaimActionRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final TravelClaimFinanceApprovalService service = new TravelClaimFinanceApprovalService(claims,
            actions, snapshots, mock(ClaimSupplementaryBillRepository.class), payments,
            employees, mapper, legs, docs, mock(TravelClaimHrAssessmentService.class));

    private void fixture(boolean bill) throws Exception {
        TravelClaim claim = new TravelClaim(); ReflectionTestUtils.setField(claim, "id", 10L);
        claim.setStatus(TravelClaimStatus.HR_APPROVED); claim.setEmployeeCode("EMP-1"); claim.setEmployee(mock(Employee.class));
        when(claims.findByIdForUpdate(10L)).thenReturn(Optional.of(claim)); when(claims.findById(10L)).thenReturn(Optional.of(claim));
        var leg = new TravelClaimJourneyLeg(); ReflectionTestUtils.setField(leg, "id", 7L);
        leg.setSequenceNo(1); leg.setJourneyMode("ROAD"); leg.setRoadVehicleType("TAXI");
        leg.setDistanceKm(new BigDecimal("15")); leg.setFareAmount(new BigDecimal("400")); leg.setActualFareClaim(true);
        when(legs.findByClaim_IdOrderBySequenceNoAsc(10L)).thenReturn(List.of(leg));
        when(docs.existsByClaim_IdAndCategoryAndLeg_Id(10L, "ROAD_TICKET", 7L)).thenReturn(bill);
        var snapshot = new TravelClaimCalculationSnapshot(); snapshot.setGrandTotal(new BigDecimal("1000"));
        snapshot.setEmployeeContextSnapshot(mapper.writeValueAsString(Map.of("roadInputFingerprint",
                TravelRoadSettlement.fingerprint(List.of(leg), l -> bill))));
        var road = new TravelClaimRoadLegCalculation(7L, 1, "TAXI", "RESOLVED", null, 1L, "RATE_CEILING",
                new BigDecimal("240"), new BigDecimal("240"), true, new BigDecimal("400"), bill);
        snapshot.setRoadLocalTourDetail(mapper.writeValueAsString(new TravelClaimRoadLocalTourDetail(List.of(road), List.of())));
        when(snapshots.findByClaim_IdOrderBySnapshotVersionDesc(10L)).thenReturn(List.of(snapshot));
    }
    @Test void cannotIncreaseSanctionByTypingAnUnapprovedActualAmount() throws Exception {
        fixture(true);
        assertThatThrownBy(() -> service.approve(10L, 99L, new BigDecimal("1160"), null, null, null, List.of()))
                .hasMessageContaining("explicitly approved");
        verifyNoInteractions(payments);
    }
    @Test void evenExplicitSelectionCannotApproveActualFareWithoutBill() throws Exception {
        fixture(false);
        assertThatThrownBy(() -> service.approve(10L, 99L, new BigDecimal("1160"), null, null, null, List.of(7L)))
                .hasMessageContaining("supporting bill");
        verifyNoInteractions(payments);
    }
    @Test void supportedExplicitApprovalRecordsActualFareAndHandsCorrectAmountToPayment() throws Exception {
        fixture(true);
        Employee actor = mock(Employee.class); when(actor.getId()).thenReturn(99L);
        when(employees.findById(99L)).thenReturn(Optional.of(actor));
        var bill = mock(ClaimSupplementaryBill.class); when(bill.getId()).thenReturn(500L);
        when(payments.createFor(any(), any(), any(), any(), any(), any())).thenReturn(bill);
        var result = service.approve(10L, 99L, new BigDecimal("1160"), null, null, "Actual taxi fare approved", List.of(7L));
        assertThat(result.financeNetPayableAmount()).isEqualByComparingTo("1160");
        verify(payments).createFor(eq(ClaimSupplementaryBill.TADA_REIMBURSEMENT), eq(10L), any(), any(), eq(new BigDecimal("1160")), eq(actor));
        verify(actions).save(argThat(action -> action.getActionType() == TravelClaimActionType.FINANCIAL_APPROVE
                && action.getSupplementaryData().contains("actualRoadApprovals") && action.getSupplementaryData().contains("400")));
    }

}
