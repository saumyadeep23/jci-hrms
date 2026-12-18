package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.dto.TourView.RouteStep;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TourWorkflowServiceTest {
    final TourRequestRepository tours=mock(TourRequestRepository.class);
    final EmployeeRepository employees=mock(EmployeeRepository.class);
    final LeaveApplicationRepository leaves=mock(LeaveApplicationRepository.class);
    final LeaveSanctionAuthorityResolver resolver=mock(LeaveSanctionAuthorityResolver.class);
    final AttendanceAggregationService attendance=mock(AttendanceAggregationService.class);
    final TravelClaimService claims=mock(TravelClaimService.class);
    final TravelClaimRepository claimRepo=mock(TravelClaimRepository.class);
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final TourWorkflowService service=new TourWorkflowService(tours,employees,leaves,resolver,attendance,claims,claimRepo,
        mock(DocumentUploadService.class),mock(DocumentStorageService.class),json);
    final LocalDate today=LocalDate.of(2026,12,11);
    Employee applicant, reporter, authority;
    TourRequest tour;
    Employee employee(long id) {
        var e=new Employee("E"+id,"Official","Name","test@example.com",LocalDate.of(2020,1,1),new Department("IT","IT"),new Designation("Manager"));
        ReflectionTestUtils.setField(e,"id",id);return e;
    }
    TourForm form(LocalDate start,LocalDate end,String reason) {
        return new TourForm("OUTSTATION",start.equals(end)?"FULL_DAY":"MULTIPLE_DAYS",start,end,"FIRST_HALF","SECOND_HALF",
            "Kolkata","Delhi","Review meeting",reason,"",false,
            List.of(new TourForm.Journey("Kolkata","Delhi",start,"AIR","")),List.of());
    }
    @BeforeEach void setup() throws Exception {
        service.setClock(Clock.fixed(Instant.parse("2026-12-11T06:00:00Z"),ZoneId.of("Asia/Kolkata")));
        applicant=employee(1);reporter=employee(2);authority=employee(3);
        for(var e:List.of(applicant,reporter,authority)) when(employees.findById(e.getId())).thenReturn(Optional.of(e));
        when(employees.findForWorkflowUpdate(1L)).thenReturn(Optional.of(applicant));
        tour=new TourRequest("TOUR/2026/1000",applicant,"Review meeting","Kolkata","Delhi",today.minusDays(2),today,false);
        ReflectionTestUtils.setField(tour,"id",10L);
        tour.setDetailsJson(json.writeValueAsString(form(tour.getStartDate(),tour.getEndDate(),"Urgent instructions")));
        tour.setRouteJson(json.writeValueAsString(List.of(new RouteStep(2L,"Reporter","Manager","REPORTING_AUTHORITY"),new RouteStep(3L,"Authority","Director","SANCTIONING_AUTHORITY"))));
        when(tours.findForUpdate(10L)).thenReturn(Optional.of(tour));when(tours.findById(10L)).thenReturn(Optional.of(tour));
        when(tours.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));
        when(tours.findByEmployeeIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(tour));
    }
    @Test void fifthDayAfterCompletionIsAllowed() { assertThatCode(()->TourWorkflowService.validateWindow(form(today.minusDays(9),today.minusDays(5),"Reason"),today)).doesNotThrowAnyException(); }
    @Test void sixthDayAfterCompletionIsBlocked() { assertThatThrownBy(()->TourWorkflowService.validateWindow(form(today.minusDays(9),today.minusDays(6),"Reason"),today)).isInstanceOf(BusinessRuleViolationException.class).hasMessageContaining("completion"); }
    @Test void windowIsFromCompletionNotCommencement() { assertThatCode(()->TourWorkflowService.validateWindow(form(today.minusDays(30),today.minusDays(1),"Urgent work"),today)).doesNotThrowAnyException(); }
    @Test void postFactoReasonCannotBeWhitespace() { assertThatThrownBy(()->TourWorkflowService.validateWindow(form(today.minusDays(2),today,"  "),today)).hasMessageContaining("mandatory"); }
    @Test void advanceRequestDoesNotRequireDelayReason() { assertThatCode(()->TourWorkflowService.validateWindow(form(today.plusDays(1),today.plusDays(2),""),today)).doesNotThrowAnyException(); }
    @Test void unrelatedOfficialCannotRead() { assertThatThrownBy(()->service.get(10L,99L)).isInstanceOf(AccessDeniedException.class); }
    @Test void currentRouteParticipantCanRead() { assertThat(service.get(10L,2L).reference()).isEqualTo(tour.getRequestNumber()); }
    @Test void missingEmployeeIdentityCannotRead() { assertThatThrownBy(()->service.get(10L,null)).isInstanceOf(AccessDeniedException.class); }
    void pending(long assignee,int position) {tour.setStatus(TourRequestStatus.PENDING_APPROVAL);tour.setCurrentAssigneeId(assignee);tour.setRoutePosition(position);}
    @Test void onlyCurrentAssigneeCanForward() {pending(2,0);assertThatThrownBy(()->service.decide(10L,"FORWARD","",0,3L)).isInstanceOf(AccessDeniedException.class);}
    @Test void intermediateOfficialCannotApprove() {pending(2,0);assertThatThrownBy(()->service.decide(10L,"APPROVE","",0,2L)).hasMessageContaining("final authority");}
    @Test void forwardingMovesToNextConfiguredOfficer() {pending(2,0);var result=service.decide(10L,"FORWARD","Recommended",0,2L);assertThat(result.currentAssigneeId()).isEqualTo(3);assertThat(result.history()).hasSize(1);verifyNoInteractions(attendance);}
    @Test void returnRequiresRemarks() {pending(2,0);assertThatThrownBy(()->service.decide(10L,"RETURN"," ",0,2L)).hasMessageContaining("mandatory");}
    @Test void returnedRequestBelongsBackToApplicant() {pending(2,0);var result=service.decide(10L,"RETURN","Please correct destination",0,2L);assertThat(result.status()).isEqualTo("RETURNED");assertThat(result.currentAssigneeId()).isNull();}
    @Test void finalApprovalRecalculatesEveryCompletedDay() {pending(3,1);var result=service.decide(10L,"APPROVE","Sanctioned",0,3L);assertThat(result.status()).isEqualTo("APPROVED");assertThat(result.approvedAt()).isNotNull();verify(attendance).evaluateRecordedOfficialDuty(1L,today.minusDays(2));verify(attendance).evaluateRecordedOfficialDuty(1L,today.minusDays(1));verify(attendance).evaluateRecordedOfficialDuty(1L,today);}
    @Test void staleRevisionIsRejected() {pending(2,0);assertThatThrownBy(()->service.decide(10L,"FORWARD","",9,2L)).hasMessageContaining("Refresh");}
    @Test void approvedTourCannotBeWithdrawn() {tour.setStatus(TourRequestStatus.APPROVED);assertThatThrownBy(()->service.withdraw(10L,"",0,1L)).hasMessageContaining("withdrawn");}
    @Test void claimRequiresApproval() {assertThatThrownBy(()->service.createClaim(10L,1L)).hasMessageContaining("approved");verifyNoInteractions(claims);}
    @Test void creatingClaimTwiceReturnsExistingClaim() {tour.setStatus(TourRequestStatus.APPROVED);var c=new TravelClaim();ReflectionTestUtils.setField(c,"id",88L);when(claimRepo.findByTourRequestId(10L)).thenReturn(Optional.of(c));assertThat(service.createClaim(10L,1L)).isEqualTo(88);verifyNoInteractions(claims);}
    @Test void legacyTourCoversBothSessions() {tour.setDetailsJson(null);assertThat(tour.sessionsOn(today)).isEqualTo(3);}
    @Test void sessionMaskHandlesPartialDepartureAndReturn() throws Exception {var f=new TourForm("OUTSTATION","MULTIPLE_DAYS",tour.getStartDate(),today,"SECOND_HALF","FIRST_HALF","Kolkata","Delhi","Meeting","Reason","",false,List.of(new TourForm.Journey("Kolkata","Delhi",tour.getStartDate(),"AIR","")),List.of());tour.setDetailsJson(json.writeValueAsString(f));assertThat(tour.sessionsOn(tour.getStartDate())).isEqualTo(2);assertThat(tour.sessionsOn(today.minusDays(1))).isEqualTo(3);assertThat(tour.sessionsOn(today)).isEqualTo(1);}
    @Test void overlappingApprovedTourBlocksFinalSanction() {pending(3,1);var other=new TourRequest("OTHER",applicant,"Meeting","Kolkata","Delhi",today,today,false);ReflectionTestUtils.setField(other,"id",20L);other.setStatus(TourRequestStatus.APPROVED);when(tours.findByEmployeeIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(tour,other));assertThatThrownBy(()->service.decide(10L,"APPROVE","",0,3L)).hasMessageContaining("Overlapping tour");}
    @Test void submitRechecksExpiredDraftAgainstCompletion() throws Exception {
        tour.revise("Meeting","Kolkata","Delhi",today.minusDays(9),today.minusDays(6),false);
        tour.setDetailsJson(json.writeValueAsString(form(tour.getStartDate(),tour.getEndDate(),"Reason")));
        assertThatThrownBy(()->service.submit(10L,0,1L)).hasMessageContaining("5 calendar days");
        verifyNoInteractions(resolver);
    }
    @Test void submitResolvesAndSnapshotsTheLeaveRoute() {
        var resolution=mock(LeaveSanctionAuthorityResolver.Resolution.class);
        when(resolution.route()).thenReturn(List.of(new LeaveSanctionAuthorityResolver.RouteNode(reporter,null,"REPORTING_AUTHORITY"),new LeaveSanctionAuthorityResolver.RouteNode(authority,null,"SANCTIONING_AUTHORITY")));
        when(resolution.sanctionAuthority()).thenReturn(authority);
        when(resolver.resolve(1L,today)).thenReturn(resolution);
        var result=service.submit(10L,0,1L);
        assertThat(result.status()).isEqualTo("PENDING_APPROVAL");assertThat(result.currentAssigneeId()).isEqualTo(2);
        assertThat(result.route()).extracting(RouteStep::employeeId).containsExactly(2L,3L);
        verify(resolver).resolve(1L,today);verifyNoInteractions(attendance);
    }
}
