package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TravelClaimHrAssessment;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.dto.TravelClaimHrAssessment.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Map;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class TravelClaimHrAssessmentTest {
    private static BigDecimal n(String value) {return new BigDecimal(value);}
    private Line line(String key,String component,String claim,String limit) {
        var max=n(claim).min(n(limit));
        return new Line(key,component,1L,"2026-11-26",key,n(claim),n(limit),max,max,null,
                "DA".equals(component)?n("100"):null,"DA".equals(component)?n("100"):null,
                "DA".equals(component)?List.of(new Rate(1L,"OTHERS / E3",n("560"))):List.of(),
                "DA".equals(component)?1L:null,"DA".equals(component)?n("560"):null);
    }
    private TravelClaimHrAssessment model(Line... lines) {
        return new TravelClaimHrAssessment(7,List.of(lines),new Totals(n("2020"),n("1800"),n("100"),n("1700")),null,null,null,"facts-v7");
    }
    private TravelClaimHrAssessment verify(TravelClaimHrAssessment base, Decision... lines) {
        return TravelClaimHrAssessmentService.validate(base,new Request(7,List.of(lines),"HR checked"),5L,Instant.parse("2026-12-03T06:00:00Z"));
    }
    @Test void acceptsDocumentedReductionAndReconcilesSummaryWithAdvance() {
        var result=verify(model(line("LEG:1","JOURNEY","260","240"),line("STAY:2","ACCOMMODATION","1200","1000"),line("DA:1","DA","560","560")),
                new Decision("LEG:1",n("200"),"Verified distance",null,null),
                new Decision("STAY:2",n("800"),"Non-admissible hotel services excluded",null,null),
                new Decision("DA:1",null,"Meals provided",n("50"),1L));
        assertEquals(0,n("2020").compareTo(result.totals().claimedTotal()));
        assertEquals(0,n("1280").compareTo(result.totals().recommendedTotal()));
        assertEquals(0,n("1180").compareTo(result.totals().netRecommended()));
        assertEquals("facts-v7",result.inputFingerprint());
    }
    @Test void rejectsReductionWithoutRemarks() {
        assertThrows(BusinessRuleViolationException.class,() -> verify(model(line("LEG:1","JOURNEY","240","240")),new Decision("LEG:1",n("100")," ",null,null)));
    }
    @Test void rejectsAmountAboveClaimEvenWhenCeilingIsHigher() {
        assertThrows(BusinessRuleViolationException.class,() -> verify(model(line("LEG:1","JOURNEY","80","240")),new Decision("LEG:1",n("100"),null,null,null)));
    }
    @Test void rejectsHotelAmountAboveEligibleCeiling() {
        assertThrows(BusinessRuleViolationException.class,() -> verify(model(line("STAY:2","ACCOMMODATION","3000","2000")),new Decision("STAY:2",n("2500"),null,null,null)));
    }
    @Test void cannotReimburseOfficePaidAccommodation() {
        assertThrows(BusinessRuleViolationException.class,() -> verify(model(line("STAY:2","ACCOMMODATION","0","0")),new Decision("STAY:2",n("1"),null,null,null)));
    }
    @Test void rejectsNegativeAndFractionalPaiseAmounts() {
        var base=model(line("LEG:1","JOURNEY","240","240"));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("LEG:1",n("-1"),"Invalid",null,null)));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("LEG:1",n("100.001"),"Invalid",null,null)));
    }
    @Test void rejectsForeignOrDuplicateOrMissingLines() {
        var base=model(line("LEG:1","JOURNEY","240","240"),line("STAY:2","ACCOMMODATION","1000","1000"));
        var d=new Decision("LEG:1",n("240"),null,null,null);
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,d));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,d,d));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,d,new Decision("STAY:999",n("1000"),null,null,null)));
    }
    @Test void cannotInventDaRateOrExceedEligiblePercentage() {
        var base=model(line("DA:1","DA","560","560"));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("DA:1",null,null,n("100"),999L)));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("DA:1",null,null,n("110"),1L)));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("DA:1",null,null,n("-1"),1L)));
    }
    @Test void ignoresClientSuppliedDaMoneyAndCalculatesFromPolicyRate() {
        var result=verify(model(line("DA:1","DA","560","560")),new Decision("DA:1",n("99999"),null,n("100"),1L));
        assertEquals(0,n("560").compareTo(result.lines().getFirst().recommendedAmount()));
    }
    @Test void loweredDaPercentageRequiresRemarksAndDoesNotExceedClaim() {
        var base=model(line("DA:1","DA","560","560"));
        assertThrows(BusinessRuleViolationException.class,() -> verify(base,new Decision("DA:1",null,null,n("50"),1L)));
        var result=verify(base,new Decision("DA:1",null,"Duty meals supplied",n("50"),1L));
        assertEquals(0,n("280").compareTo(result.lines().getFirst().recommendedAmount()));
    }

    @Test void assemblesDefaultsFromActualJourneyClaimsAndSnapshotEligibility() {
        var f=new Fixture(); var defaults=f.service.get(10L);
        assertEquals(1,defaults.lines().size());
        assertEquals(0,n("100").compareTo(defaults.lines().getFirst().recommendedAmount()));
        assertNull(defaults.assessedAt());
    }
    @Test void savingPersistsServerTotalsAndImmutableAuditAndAllowsCurrentForwarding() {
        var f=new Fixture();
        var saved=f.service.save(10L,5L,new Request(7,List.of(new Decision("LEG:7",n("80"),"Verified distance",null,null)),"Checked"));
        assertEquals(0,n("80").compareTo(saved.totals().netRecommended()));
        assertNotNull(f.claim.getHrAssessment()); assertEquals(1,f.audit.size());
        assertEquals(TravelClaimActionType.HR_VERIFY,f.audit.getFirst().getActionType());
        assertDoesNotThrow(() -> f.service.requireCurrent(f.claim));
    }
    @Test void unsavedOrStaleAssessmentCannotBeForwarded() {
        var f=new Fixture();
        assertThrows(BusinessRuleViolationException.class,() -> f.service.requireCurrent(f.claim));
        f.service.save(10L,5L,new Request(7,List.of(new Decision("LEG:7",n("100"),null,null,null)),null));
        f.snapshot.setSnapshotVersion(8);
        assertThrows(BusinessRuleViolationException.class,() -> f.service.requireCurrent(f.claim));
        assertNull(f.service.get(10L).assessedAt());
    }
    @Test void receiptAndWorkflowStateAreEnforcedAndOfficeHotelCannotBeClaimed() {
        var f=new Fixture(); f.claim.setPhysicalBillStatus(TravelClaimPhysicalBillStatus.PENDING);
        assertThrows(BusinessRuleViolationException.class,() -> f.service.save(10L,5L,new Request(7,List.of(),null)));
        f.claim.setPhysicalBillStatus(TravelClaimPhysicalBillStatus.RECEIVED);
        f.claim.setStatus(TravelClaimStatus.HR_APPROVED);
        assertThrows(BusinessRuleViolationException.class,() -> f.service.save(10L,5L,new Request(7,List.of(),null)));
        f.claim.setStatus(TravelClaimStatus.SUBMITTED);
        var stay=new TravelClaimOvernightStay(); set(stay,"id",12L); stay.setOfficeArranged(true); stay.setClaimedAmount(n("3000"));
        f.stayRows.add(stay);
        var hotel=f.service.get(10L).lines().stream().filter(l -> l.component().equals("ACCOMMODATION")).findFirst().orElseThrow();
        assertEquals(0,ZERO.compareTo(hotel.defaultAmount()));
    }
    @Test void financeCannotIgnoreALowerHrVerifiedNet() throws Exception {
        var f=new Fixture();
        f.service.save(10L,5L,new Request(7,List.of(new Decision("LEG:7",n("80"),"Verified distance",null,null)),null));
        f.claim.setStatus(TravelClaimStatus.HR_APPROVED);
        f.snapshot.setEmployeeContextSnapshot(f.json.writeValueAsString(Map.of("roadInputFingerprint",
                TravelRoadSettlement.fingerprint(List.of(f.leg),l -> false))));
        var finance=new TravelClaimFinanceApprovalService(f.claims,f.actions,f.snapshots,
                repository(ClaimSupplementaryBillRepository.class,(method,args)->Optional.empty()),null,f.employees,f.json,
                f.legs,f.documents,f.service);
        var error=assertThrows(BusinessRuleViolationException.class,() -> finance.approve(10L,5L,n("100"),null,null,"Sanction",List.of()));
        assertTrue(error.getMessage().contains("exceeds"));
    }

    @Test void legacyBillLoadsDaDropdownFromSavedE3ContextWithMissingSnapshotIds() throws Exception {
        var f=new Fixture();f.snapshot.setPolicyId(null);f.snapshot.setEmployeeContextSnapshot("{\"gradeScaleCode\":\"E3\"}");
        f.snapshot.setDayWiseDaDetail("[{\"date\":\"2026-11-26\",\"cityCategory\":\"OTHERS\",\"state\":\"RESOLVED\",\"ratePercent\":100,\"eligibleAmount\":560}]");
        var constructor=TadaPolicy.class.getDeclaredConstructor();constructor.setAccessible(true);var policy=constructor.newInstance();set(policy,"id",1L);set(policy,"effectiveFrom",java.time.LocalDate.of(2017,4,1));
        var gradeConstructor=GradeScaleMaster.class.getDeclaredConstructor();gradeConstructor.setAccessible(true);var grade=gradeConstructor.newInstance();set(grade,"id",3L);set(grade,"scaleCode","E3");
        var rate=new TadaOutstationEntitlement();set(rate,"id",33L);set(rate,"policy",policy);set(rate,"gradeScale",grade);set(rate,"cityCategory","OTHERS");set(rate,"active",true);set(rate,"daAmount",n("560"));f.rateRows.add(rate);
        var xRate=new TadaOutstationEntitlement();set(xRate,"id",22L);set(xRate,"policy",policy);set(xRate,"gradeScale",grade);set(xRate,"cityCategory","X_CITY");set(xRate,"active",true);set(xRate,"daAmount",n("700"));f.rateRows.add(xRate);
        var otherGrade=gradeConstructor.newInstance();set(otherGrade,"id",4L);set(otherGrade,"scaleCode","E4");
        var excluded=new TadaOutstationEntitlement();set(excluded,"id",44L);set(excluded,"policy",policy);set(excluded,"gradeScale",otherGrade);set(excluded,"cityCategory","OTHERS");set(excluded,"active",true);set(excluded,"daAmount",n("900"));f.rateRows.add(excluded);
        var da=f.service.get(10L).lines().stream().filter(l -> "DA".equals(l.component())).findFirst().orElseThrow();
        assertEquals(33L,da.ratePolicyRowId());assertEquals(0,n("560").compareTo(da.recommendedAmount()));
        assertEquals(2,da.rateOptions().size());
        assertTrue(da.rateOptions().stream().anyMatch(r -> r.label().contains("X_CITY / E3 / 700")));
        assertFalse(da.rateOptions().stream().anyMatch(r -> r.policyRowId().equals(44L)));
        var saved=f.service.save(10L,5L,new Request(7,List.of(new Decision("LEG:7",n("100"),null,null,null),new Decision("DA:2026-11-26",null,"Half-day verified",n("50"),22L)),null));
        var selected=saved.lines().stream().filter(l -> "DA".equals(l.component())).findFirst().orElseThrow();
        assertEquals(22L,selected.ratePolicyRowId());assertEquals(0,n("350").compareTo(selected.recommendedAmount()));
    }
    @Test void legacySnapshotUsesSavedScaleAndEffectiveTourPolicyWithoutGuessing() throws Exception {
        var snapshot=new TravelClaimCalculationSnapshot();snapshot.setEmployeeContextSnapshot("{\"gradeScaleCode\":\"E3\"}");
        var constructor=TadaPolicy.class.getDeclaredConstructor();constructor.setAccessible(true);var policy=constructor.newInstance();set(policy,"id",1L);set(policy,"effectiveFrom",java.time.LocalDate.of(2017,4,1));
        var gradeConstructor=GradeScaleMaster.class.getDeclaredConstructor();gradeConstructor.setAccessible(true);var grade=gradeConstructor.newInstance();set(grade,"id",3L);set(grade,"scaleCode","E3");
        var rate=new TadaOutstationEntitlement();set(rate,"policy",policy);set(rate,"gradeScale",grade);
        assertTrue(TravelClaimHrAssessmentService.matchesSnapshotRate(rate,snapshot,java.time.LocalDate.of(2026,11,26)));
        snapshot.setEmployeeContextSnapshot("{\"gradeScaleCode\":\"E2\"}");
        assertFalse(TravelClaimHrAssessmentService.matchesSnapshotRate(rate,snapshot,java.time.LocalDate.of(2026,11,26)));
        snapshot.setGradeScaleId(3L);snapshot.setPolicyId(1L);
        assertTrue(TravelClaimHrAssessmentService.matchesSnapshotRate(rate,snapshot,java.time.LocalDate.of(2026,11,26)));
        assertFalse(TravelClaimHrAssessmentService.matchesSnapshotRate(rate,snapshot,java.time.LocalDate.of(2016,11,26)));
        snapshot.setPolicyId(2L);assertFalse(TravelClaimHrAssessmentService.matchesSnapshotRate(rate,snapshot,java.time.LocalDate.of(2026,11,26)));
    }
    private static final BigDecimal ZERO=BigDecimal.ZERO;
    private static void set(Object target,String field,Object value) {
        try {var declared=target.getClass().getDeclaredField(field);declared.setAccessible(true);declared.set(target,value);}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }
    @SuppressWarnings("unchecked")
    private static <T>T repository(Class<T> type,java.util.function.BiFunction<String,Object[],Object> handler) {
        return (T)java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (proxy,method,args)->handler.apply(method.getName(),args));
    }
    static class Fixture {
        final TravelClaim claim=new TravelClaim();
        final TravelClaimCalculationSnapshot snapshot=new TravelClaimCalculationSnapshot();
        final TravelClaimJourneyLeg leg=new TravelClaimJourneyLeg();
        final List<TravelClaimOvernightStay> stayRows=new ArrayList<>();
        final List<TravelClaimAction> audit=new ArrayList<>();
        final List<TadaOutstationEntitlement> rateRows=new ArrayList<>();
        final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
        final TravelClaimRepository claims=repository(TravelClaimRepository.class,(m,a)->m.startsWith("find")?Optional.of(claim):claim);
        final TravelClaimCalculationSnapshotRepository snapshots=repository(TravelClaimCalculationSnapshotRepository.class,(m,a)->List.of(snapshot));
        final TravelClaimJourneyLegRepository legs=repository(TravelClaimJourneyLegRepository.class,(m,a)->List.of(leg));
        final TravelClaimDocumentRepository documents=repository(TravelClaimDocumentRepository.class,(m,a)->false);
        final TravelClaimActionRepository actions=repository(TravelClaimActionRepository.class,(m,a)->{if(m.equals("save")){audit.add((TravelClaimAction)a[0]);return a[0];}return List.of();});
        final Employee actor=new Employee("HR-5","HR","Officer","hr@example.invalid",java.time.LocalDate.of(2020,1,1),new Department("HR","HR"),new Designation("Manager"));
        final EmployeeRepository employees=repository(EmployeeRepository.class,(m,a)->Optional.of(actor));
        final TravelClaimHrAssessmentService service=new TravelClaimHrAssessmentService(claims,snapshots,legs,
                repository(TravelClaimOvernightStayRepository.class,(m,a)->stayRows),documents,
                repository(TravelClaimDaClaimLineRepository.class,(m,a)->List.of()),
                repository(TadaOutstationEntitlementRepository.class,(m,a)->rateRows),actions,employees,json);
        Fixture() {
            set(claim,"id",10L); claim.setStatus(TravelClaimStatus.SUBMITTED); claim.setEmployee(actor);
            claim.setPhysicalBillStatus(TravelClaimPhysicalBillStatus.RECEIVED);
            set(snapshot,"id",15L); snapshot.setSnapshotVersion(7); snapshot.setPolicyId(1L); snapshot.setGrandTotal(n("100"));
            snapshot.setRoadLocalTourDetail("{\"road\":[{\"legId\":7,\"state\":\"RESOLVED\",\"eligibleAmount\":100,\"ceilingAmount\":240}],\"localTour\":[]}");
            set(leg,"id",7L); leg.setClaim(claim); leg.setSequenceNo(1); leg.setJourneyMode("ROAD"); leg.setRoadVehicleType("TAXI");
            leg.setDepartureStation("A"); leg.setArrivalStation("B"); leg.setFareAmount(n("100")); leg.setDistanceKm(n("15"));
        }
    }

    /** Offline fallback: all test methods execute in a JVM where every network connection is denied. */
    @SuppressWarnings("removal")
    public static void main(String[] args) throws Exception {
        System.setSecurityManager(new SecurityManager() {
            @Override public void checkPermission(java.security.Permission permission) {
                if(permission instanceof java.net.SocketPermission) throw new SecurityException("Network is disabled for offline HR verification tests");
            }
        });
        int count=0;
        for(var method:TravelClaimHrAssessmentTest.class.getDeclaredMethods()) if(method.isAnnotationPresent(Test.class)) {
            try { method.invoke(new TravelClaimHrAssessmentTest()); System.out.println("PASS "+method.getName()); count++; }
            catch(java.lang.reflect.InvocationTargetException ex) {throw new AssertionError(method.getName(),ex.getCause());}
        }
        System.out.println("PASS: "+count+" backend HR-assessment regression tests; network connections denied.");
    }
}
