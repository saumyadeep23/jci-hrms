package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.dto.TravelClaimFinanceSanction.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.controller.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class TravelClaimFinanceSanctionTest {
    private static final Instant HR_TIME=Instant.parse("2026-12-03T06:00:00Z");
    private static BigDecimal n(String value) {return new BigDecimal(value);}
    private TravelClaimHrAssessment hr() {
        var line=new TravelClaimHrAssessment.Line("LEG:7","JOURNEY",7L,"2026-11-27","Taxi journey",n("400"),n("240"),n("240"),n("200"),"HR verified distance",null,null,List.of(),null,null);
        return new TravelClaimHrAssessment(7,List.of(line),new TravelClaimHrAssessment.Totals(n("400"),n("200"),n("0"),n("200")),null,5L,HR_TIME,"facts");
    }
    private Request request(Boolean checked,Decision... rows) {return new Request(7,HR_TIME,List.of(rows),checked,null,null,null);}
    private TravelClaimFinanceSanction verify(Request request,List<TravelRoadSettlement.ActualOption> road) {
        return TravelClaimFinanceSanctionValidator.validate(hr(),road,request,9L,Instant.parse("2026-12-03T07:00:00Z"));
    }
    private Decision line(String amount,String remarks,boolean actual) {return new Decision("LEG:7",n(amount),remarks,actual);}
    @Test void declarationMustBeExplicitlyTrue() {
        assertThrows(BusinessRuleViolationException.class,()->verify(request(false,line("200","Checked",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(null,line("200","Checked",false)),List.of()));
    }
    @Test void everyDifferenceFromClaimRequiresRemarksEvenAtTheDefaultCeiling() {
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("240",null,false)),List.of()));
        var result=verify(request(true,line("240","Restricted to eligible mileage",false)),List.of());
        assertEquals(0,n("240").compareTo(result.sanctionedTotal()));
        assertEquals(TravelClaimFinanceSanctionValidator.DECLARATION,result.declaration());
        assertEquals(9L,result.checkedBy()); assertNotNull(result.checkedAt());
    }
    @Test void canRestoreHrReductionWithinPolicyLimitButCannotExceedPolicyWithoutSupportedExplicitSanction() {
        assertDoesNotThrow(()->verify(request(true,line("240","Mileage verified by Finance",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("400","Actual fare",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("400","Actual fare",true)),List.of()));
    }
    @Test void actualFareRequiresRequestAndBillAndExplicitRemarks() {
        var supported=new TravelRoadSettlement.ActualOption(7L,7,"TAXI",n("240"),n("400"),true,true,n("200"));
        assertEquals(0,n("400").compareTo(verify(request(true,line("400","Bill checked; actual fare sanctioned",true)),List.of(supported)).sanctionedTotal()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("400",null,true)),List.of(supported)));
        var missingBill=new TravelRoadSettlement.ActualOption(7L,7,"TAXI",n("240"),n("400"),true,false,n("200"));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("400","Actual",true)),List.of(missingBill)));
    }
    @Test void cannotSanctionNegativeOrFractionalPaiseOrForeignDuplicateOrMissingLines() {
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("-1","Invalid",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("100.001","Invalid",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,new Decision("LEG:999",n("200"),"Foreign",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true,line("200","OK",false),line("200","Duplicate",false)),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(request(true),List.of()));
    }
    @Test void staleCalculationOrHrRevisionAndUnsavedHrReviewAreRejected() {
        assertThrows(BusinessRuleViolationException.class,()->verify(new Request(8,HR_TIME,List.of(line("200","Checked",false)),true,null,null,null),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(new Request(7,HR_TIME.minusSeconds(1),List.of(line("200","Checked",false)),true,null,null,null),List.of()));
        var hr=hr();
        var unsaved=new TravelClaimHrAssessment(7,hr.lines(),hr.totals(),null,null,null,"facts");
        assertThrows(BusinessRuleViolationException.class,()->TravelClaimFinanceSanctionValidator.validate(unsaved,List.of(),request(true,line("200","Checked",false)),9L,Instant.now()));
    }
    @Test void totalsAreDerivedAndRoundedOnlyAfterDeductions() {
        var result=verify(new Request(7,HR_TIME,List.of(line("200.49","Verified amount",false)),true,n("0.50"),"Recovery",null),List.of());
        assertEquals(0,n("199.99").compareTo(result.netBeforeDeduction().subtract(result.deductionAmount())));
        assertEquals(0,n("200").compareTo(result.netPayable()));
        assertEquals(0,n("0.01").compareTo(result.roundingAdjustment()));
        var half=verify(request(true,line("200.50","Verified amount",false)),List.of());
        assertEquals(0,n("201").compareTo(half.netPayable()));
    }
    @Test void deductionsRequireCommentsAndCannotExceedNet() {
        assertThrows(BusinessRuleViolationException.class,()->verify(new Request(7,HR_TIME,List.of(line("200","Checked",false)),true,n("1"),null,null),List.of()));
        assertThrows(BusinessRuleViolationException.class,()->verify(new Request(7,HR_TIME,List.of(line("200","Checked",false)),true,n("201"),"Recovery",null),List.of()));
    }
    @Test void oldAggregateEndpointCannotBypassDeclarationOrLineChecks() {
        var controller=new TravelClaimFinanceApprovalController(null,null,null);
        var error=assertThrows(BusinessRuleViolationException.class,()->controller.approve(10L,new TravelClaimFinanceApproveRequest(n("200"),null,null,null),null));
        assertTrue(error.getMessage().contains("mandatory checking declaration"));
    }
    @Test void returnToHrCannotBeSubmittedWithoutComments() {
        var finance=new TravelClaimFinanceApprovalService(null,null,null,null,null,null,null,null,null,null);
        assertThrows(BusinessRuleViolationException.class,()->finance.returnToHr(10L,5L,null));
        assertThrows(BusinessRuleViolationException.class,()->finance.returnToHr(10L,5L,"  "));
    }

    @Test void evidenceIsClaimScopedInlineAndNeverReadsForeignDocuments() {
        var f=new EvidenceFixture();
        var response=f.controller.view(10L,20L);
        assertEquals("inline",response.getHeaders().getFirst("Content-Disposition"));
        assertEquals("no-store",response.getHeaders().getCacheControl());
        assertEquals("nosniff",response.getHeaders().getFirst("X-Content-Type-Options"));
        assertEquals("application/pdf",response.getHeaders().getContentType().toString());
        assertArrayEquals(new byte[]{1,2,3},response.getBody()); assertEquals(1,f.reads.get());
        assertThrows(BusinessRuleViolationException.class,()->f.controller.view(10L,999L));
        assertEquals(1,f.reads.get());
    }
    @Test void unsafeInlineContentAndBillsNotForwardedToFinanceAreRejected() {
        var f=new EvidenceFixture(); f.employeeDocument.setMimeType("text/html");
        assertThrows(BusinessRuleViolationException.class,()->f.controller.view(10L,20L)); assertEquals(0,f.reads.get());
        f.claim.setStatus(TravelClaimStatus.SUBMITTED);
        assertThrows(BusinessRuleViolationException.class,()->f.controller.list(10L));
        assertThrows(BusinessRuleViolationException.class,()->f.controller.view(10L,20L)); assertEquals(0,f.reads.get());
    }
    @Test void roundedLineLedgerReachesTheExistingPaymentHandoffWithoutDoubleRounding() throws Exception {
        var f=new PaymentFixture("100.49");
        var result=f.finance.sanction(10L,5L,new Request(7,f.hr.assessedAt(),List.of(new Decision("LEG:7",n("100.49"),null,false)),true,n("0.51"),"Recovery",null));
        assertEquals(0,n("100").compareTo(result.financeNetPayableAmount()));
        assertEquals(0,n("100").compareTo(f.bill.get().getAmount()));
        assertNotNull(f.fixture.claim.getFinanceSanctionDetail());
        assertTrue(f.fixture.audit.stream().anyMatch(a->a.getActionType()==TravelClaimActionType.FINANCIAL_APPROVE && a.getSupplementaryData().contains("lineWiseSanction")));
    }
    @Test void zeroSanctionDoesNotCreateAnInvalidZeroAmountPaymentRecord() throws Exception {
        var f=new PaymentFixture("100");
        var result=f.finance.sanction(10L,5L,new Request(7,f.hr.assessedAt(),List.of(new Decision("LEG:7",n("0"),"No admissible expenditure",false)),true,null,null,null));
        assertEquals(0,BigDecimal.ZERO.compareTo(result.financeNetPayableAmount())); assertNull(f.bill.get());
    }

    private static void set(Object target,String field,Object value) {try{var f=target.getClass().getDeclaredField(field);f.setAccessible(true);f.set(target,value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    @SuppressWarnings("unchecked") private static <T>T proxy(Class<T> type,java.util.function.BiFunction<String,Object[],Object> handler) {
        return (T)java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(p,m,a)->handler.apply(m.getName(),a));
    }
    private static class EvidenceFixture {
        final TravelClaim claim=new TravelClaim(); final AtomicInteger reads=new AtomicInteger();
        final EmployeeDocument employeeDocument=new EmployeeDocument(null,null,"Ticket","evidence-key");
        final TravelClaimDocument document=new TravelClaimDocument();
        final TravelClaimFinanceEvidenceController controller=new TravelClaimFinanceEvidenceController(
                proxy(TravelClaimRepository.class,(m,a)->Optional.of(claim)),
                proxy(TravelClaimDocumentRepository.class,(m,a)->m.equals("findByIdAndClaim_Id") && Long.valueOf(20).equals(a[0]) && Long.valueOf(10).equals(a[1])?Optional.of(document):Optional.empty()),
                proxy(DocumentStorageService.class,(m,a)->{assertEquals("read",m);reads.incrementAndGet();return new byte[]{1,2,3};}));
        EvidenceFixture(){claim.setStatus(TravelClaimStatus.HR_APPROVED);employeeDocument.setMimeType("application/pdf");document.setEmployeeDocument(employeeDocument);}
    }
    private static class PaymentFixture {
        final TravelClaimHrAssessmentTest.Fixture fixture=new TravelClaimHrAssessmentTest.Fixture();
        final AtomicReference<ClaimSupplementaryBill> bill=new AtomicReference<>();
        final ClaimSupplementaryBillRepository payments=proxy(ClaimSupplementaryBillRepository.class,(m,a)->{
            if(m.equals("findByIdempotencyKey"))return Optional.ofNullable(bill.get());
            if(m.equals("saveAndFlush")){var b=(ClaimSupplementaryBill)a[0];set(b,"id",500L);bill.set(b);return b;}
            return Optional.empty();
        });
        final TravelClaimFinanceApprovalService finance=new TravelClaimFinanceApprovalService(fixture.claims,fixture.actions,fixture.snapshots,
                payments,new ClaimSupplementaryBillService(payments,fixture.employees),fixture.employees,fixture.json,fixture.legs,fixture.documents,fixture.service);
        final TravelClaimHrAssessment hr;
        PaymentFixture(String amount) throws Exception {
            set(fixture.actor,"id",5L); fixture.leg.setFareAmount(n(amount)); fixture.snapshot.setGrandTotal(n(amount));
            fixture.snapshot.setRoadLocalTourDetail("{\"road\":[{\"legId\":7,\"state\":\"RESOLVED\",\"eligibleAmount\":"+amount+",\"ceilingAmount\":240}],\"localTour\":[]}");
            hr=fixture.service.save(10L,5L,new TravelClaimHrAssessment.Request(7,List.of(new TravelClaimHrAssessment.Decision("LEG:7",n(amount),null,null,null)),null));
            fixture.claim.setStatus(TravelClaimStatus.HR_APPROVED);
            fixture.snapshot.setEmployeeContextSnapshot(fixture.json.writeValueAsString(Map.of("roadInputFingerprint",TravelRoadSettlement.fingerprint(List.of(fixture.leg),l->false))));
        }
    }
    @SuppressWarnings("removal") public static void main(String[] args)throws Exception {
        System.setSecurityManager(new SecurityManager(){@Override public void checkPermission(java.security.Permission p){if(p instanceof java.net.SocketPermission)throw new SecurityException("Network disabled for offline Finance sanction tests");}});
        int count=0;for(var m:TravelClaimFinanceSanctionTest.class.getDeclaredMethods())if(m.isAnnotationPresent(Test.class)){
            try{m.invoke(new TravelClaimFinanceSanctionTest());System.out.println("PASS "+m.getName());count++;}
            catch(java.lang.reflect.InvocationTargetException ex){throw new AssertionError(m.getName(),ex.getCause());}
        }
        System.out.println("PASS: "+count+" Finance sanction regressions; network connections denied.");
    }
}
