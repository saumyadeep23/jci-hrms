package in.gov.jci.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.Employee360Response;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class TravelClaimBillRendererTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    private TravelClaim claim() {
        var c=new TravelClaim();set(c,"id",10L);c.setClaimRef("TADA-CLAIM/2026/12/000001");
        c.setStatus(TravelClaimStatus.SUBMITTED);c.setPurpose("Inspection of Siliguri and Malda offices");
        c.setTourStartDate(LocalDate.of(2026,11,26));c.setTourEndDate(LocalDate.of(2026,11,27));
        c.setSubmittedAt(Instant.parse("2026-12-02T10:00:00Z"));c.setAdvanceReceived(BigDecimal.ZERO);
        c.setEmployee(new Employee("2801","Saumyadeep","Ghosh","it@example.invalid",LocalDate.of(2013,1,1),new Department("IT","IT"),new Designation("Manager (IT)")));
        set(c.getEmployee(),"id",5L);return c;
    }
    private TravelClaimCalculationSnapshot snapshot() {
        var s=new TravelClaimCalculationSnapshot();s.setSnapshotVersion(7);s.setJourneyEligibilityDetail("[]");
        s.setRoadLocalTourDetail("{\"road\":[{\"legId\":5,\"eligibleAmount\":80},{\"legId\":7,\"eligibleAmount\":240}],\"localTour\":[]}");
        s.setRoadComponentTotal(new BigDecimal("320"));s.setDaComponentTotal(BigDecimal.ZERO);s.setLocalTourComponentTotal(BigDecimal.ZERO);s.setGrandTotal(new BigDecimal("320"));return s;
    }
    private TravelClaimJourneyLeg leg(TravelClaim c,long id,String vehicle,boolean own,BigDecimal fare) {
        var l=new TravelClaimJourneyLeg();set(l,"id",id);l.setClaim(c);l.setSequenceNo((int)id);l.setJourneyMode("ROAD");l.setRoadVehicleType(vehicle);
        l.setSelfVehicleMileageClaim(own);l.setFareAmount(fare);l.setDistanceKm(new BigDecimal(own?"15":"10"));
        l.setDepartureStation(own?"Howrah Rly. Station":"Malda Town Rly. Station");l.setArrivalStation(own?"Konnagar - Residence":"Malda - Hotel");
        l.setDepartureDate(LocalDate.of(2026,11,26));l.setDepartureTime(LocalTime.of(23,10));l.setArrivalDate(LocalDate.of(2026,11,27));l.setArrivalTime(LocalTime.of(0,30));return l;
    }
    private TravelClaimBillRenderer renderer() {
        var profile=json.convertValue(Map.of("fullName","Saumyadeep Ghosh","designationTitle","Manager (IT)","currentScaleCode","E3",
                "currentBasicPay",new BigDecimal("90100"),"entryBasicPay",new BigDecimal("61800"),"roName","Head Office, Kolkata"),Employee360Response.class);
        var pims=new Employee360Service(null){@Override public Employee360Response getById(Long id){assertEquals(5L,id);return profile;}};
        return new TravelClaimBillRenderer(pims,json);
    }
    private byte[] pdf(TravelClaim c,TravelClaimCalculationSnapshot s,List<TravelClaimJourneyLeg> legs) {return renderer().render(c,s,legs,List.of(),Instant.parse("2026-12-03T06:00:00Z"));}
    private String text(byte[] bytes)throws Exception {try(var doc=Loader.loadPDF(bytes)){return new PDFTextStripper().getText(doc).replaceAll("\\s+"," ");}}

    @Test void fetchesLivePimsPostingScaleAndCurrentBasicAndUsesSavedPurpose()throws Exception {
        var c=claim();String text=text(pdf(c,snapshot(),List.of(leg(c,7,"CAR",true,null))));
        assertTrue(text.contains("Head Office, Kolkata"));assertTrue(text.contains("Manager (IT) (E3)"));
        assertTrue(text.contains("90,100.00"));assertFalse(text.contains("61,800"));
        assertTrue(text.indexOf(c.getPurpose())<text.indexOf("Tour period"));assertFalse(text.contains("Not recorded in source bill"));
    }
    @Test void displaysOwnCarMileageAutoClassDistanceAndIndependentOvernightDates()throws Exception {
        var c=claim();String text=text(pdf(c,snapshot(),List.of(leg(c,5,"AUTO",false,new BigDecimal("80")),leg(c,7,"CAR",true,null))));
        for(String expected:List.of("Auto","Own car","10.00","15.00","80.00","240.00","26 Nov 2026 23:10","27 Nov 2026 00:30","Amount claimed"))assertTrue(text.contains(expected),expected);
        assertTrue(text.contains("I did not take a higher-rate road journey when ordinary public conveyance was available."));
    }
    @Test void ordinaryBillWithTwoDaDaysFitsTwoPages()throws Exception {
        var c=claim();var s=snapshot();s.setDayWiseDaDetail("[{\"date\":\"2026-11-26\",\"eligibleAmount\":560,\"ratePercent\":100},{\"date\":\"2026-11-27\",\"eligibleAmount\":560,\"ratePercent\":100}]");
        try(var doc=Loader.loadPDF(pdf(c,s,List.of(leg(c,5,"AUTO",false,new BigDecimal("80")),leg(c,7,"CAR",true,null))))){assertEquals(2,doc.getNumberOfPages());}
    }
    @Test void longBillsPaginateAndDoNotTruncateTheFinalJourneyOrDeclarations()throws Exception {
        var c=claim();var s=snapshot();List<TravelClaimJourneyLeg> rows=new ArrayList<>();
        for(int i=1;i<=35;i++){var l=leg(c,i,"AUTO",false,BigDecimal.ONE);l.setRemarks("Detailed official journey remarks ".repeat(35)+"END-OF-REMARKS-"+i);rows.add(l);}
        // Persisted fares supply the claim amount even when this synthetic large schedule has no road snapshot rows.
        s.setRoadLocalTourDetail("{\"road\":[],\"localTour\":[]}");
        byte[] bytes=pdf(c,s,rows);try(var doc=Loader.loadPDF(bytes)){
            assertTrue(doc.getNumberOfPages()>2);for(var page:doc.getPages())assertTrue(page.getMediaBox().getHeight()>page.getMediaBox().getWidth());
        }
        var extracted=text(bytes);assertTrue(extracted.contains("END-OF-REMARKS-35"));assertTrue(extracted.contains("Original invoices and tickets are enclosed"));
    }
    @Test void printsActualFinanceSanctionAndDifferenceRemarksWithoutInventingPendingValues()throws Exception {
        var c=claim();c.setStatus(TravelClaimStatus.FINANCIALLY_APPROVED);
        c.setHrAssessment("{\"snapshotVersion\":7,\"assessedAt\":\"2026-12-03T06:00:00Z\",\"lines\":[{\"key\":\"LEG:7\",\"component\":\"JOURNEY\",\"claimedAmount\":240,\"recommendedAmount\":200}],\"totals\":{\"netRecommended\":200}}");
        c.setFinanceSanctionDetail("{\"snapshotVersion\":7,\"checkedAt\":\"2026-12-03T07:00:00Z\",\"sanctionedTotal\":180,\"netBeforeDeduction\":180,\"deductionAmount\":0,\"netPayable\":180,\"roundingAdjustment\":0,\"declaration\":\"Checked and found correct\",\"lines\":[{\"key\":\"LEG:7\",\"component\":\"JOURNEY\",\"description\":\"Own car journey\",\"claimedAmount\":240,\"sanctionedAmount\":180,\"remarks\":\"Distance corrected\"}]}");
        var extracted=text(pdf(c,snapshot(),List.of(leg(c,7,"CAR",true,null))));
        assertTrue(extracted.contains("Distance corrected"));assertTrue(extracted.contains("Net sanctioned / payable"));assertTrue(extracted.contains("Finance declaration"));assertFalse(extracted.contains("Pending sanction"));
    }
    @Test void resolvesTheSanctionPinnedSnapshotInsteadOfAnUnrelatedNewerCalculation() {
        var c=claim();c.setStatus(TravelClaimStatus.FINANCIALLY_APPROVED);c.setFinanceSanctionDetail("{\"snapshotVersion\":7}");
        var older=snapshot();var newer=snapshot();newer.setSnapshotVersion(8);
        var repo=(TravelClaimCalculationSnapshotRepository)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{TravelClaimCalculationSnapshotRepository.class},(p,m,a)->List.of(newer,older));
        var service=new TravelClaimBillService(null,repo,null,null,null,null);
        assertSame(older,service.resolveSnapshot(c));c.setFinanceSanctionDetail("{\"snapshotVersion\":6}");
        assertThrows(BusinessRuleViolationException.class,()->service.resolveSnapshot(c));
    }
    private static void set(Object target,String field,Object value){try{var f=target.getClass().getDeclaredField(field);f.setAccessible(true);f.set(target,value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    @SuppressWarnings("removal") public static void main(String[] args)throws Exception {
        System.setSecurityManager(new SecurityManager(){@Override public void checkPermission(java.security.Permission p){if(p instanceof java.net.SocketPermission)throw new SecurityException("Network disabled for PDF tests");}});
        int count=0;for(var m:TravelClaimBillRendererTest.class.getDeclaredMethods())if(m.isAnnotationPresent(Test.class)){
            try{m.invoke(new TravelClaimBillRendererTest());System.out.println("PASS "+m.getName());count++;}catch(java.lang.reflect.InvocationTargetException ex){throw new AssertionError(m.getName(),ex.getCause());}}
        var test=new TravelClaimBillRendererTest();var c=test.claim();Files.write(Path.of("E:/jci-hrms-dev-env/.tmp/pdf-redesign/production-renderer-validation.pdf"),test.pdf(c,test.snapshot(),List.of(test.leg(c,5,"AUTO",false,new BigDecimal("80")),test.leg(c,7,"CAR",true,null))));
        System.out.println("PASS: "+count+" bill renderer regressions; network disabled.");
    }
}
