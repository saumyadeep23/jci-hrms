package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.dto.RemittancePayeeProfile;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;
import java.math.*;
import java.time.*;
import java.util.*;
import java.lang.reflect.*;
import static org.junit.jupiter.api.Assertions.*;

class RemittancePayeeTest {
    private static BigDecimal n(String v){return new BigDecimal(v);}
    private static RemittancePayeeProfile profile(){return new RemittancePayeeProfile("LEGAL_HEIR",null,"Recipient A","SPOUSE",n("100"),"Recipient A","12345678901","SBIN0001234","SBI","Kolkata",11L,12L,null,null);}
    @Test void splitConservesEveryPaisaAndRejectsInvalidShares(){
        var rows=List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","SPOUSE",n("33.33")),new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"B","CHILD",n("33.33")),new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"C","CHILD",n("33.34")));
        var amounts=RemittancePayeeService.amounts(n("100.01"),rows);
        assertEquals(0,n("100.01").compareTo(amounts.stream().reduce(BigDecimal.ZERO,BigDecimal::add)));
        assertThrows(BusinessRuleViolationException.class,()->RemittancePayeeService.amounts(n("100"),rows.subList(0,2)));
        assertThrows(BusinessRuleViolationException.class,()->RemittancePayeeService.amounts(n("100"),List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","CHILD",n("0")))));
    }
    @Test void deceasedEmployeeCannotBeVerifiedForPaymentToOwnAccount(){var f=new Fixture();assertThrows(BusinessRuleViolationException.class,()->f.verify(1L,2L,true));}
    @Test void recipientsRequireProofsAndHrEntitlementBeforeBankVerification(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());
        assertThrows(BusinessRuleViolationException.class,()->f.verify(1L,2L,true));
        f.entitlement(1L,2L,"HR checked entitlement and 100% share for this TA bill");
        f.verify(1L,2L,true);assertTrue(f.bill.isPayeeVerified());
        assertThrows(BusinessRuleViolationException.class,()->f.verify(1L,2L,false));
    }
    @Test void proofFromAnotherPaymentCannotEstablishEntitlement(){
        var f=new Fixture();f.bill.setParentBillId(99L);var p=profile();f.bill.setPayeeDetails(p.withDocuments(111L,12L).json());
        assertThrows(BusinessRuleViolationException.class,()->f.entitlement(1L,2L,"Checked"));
    }
    @Test void bankChangeClearsVerificationAndRequiresFreshProofs(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().verified(2L,Instant.now().toString()).json());f.bill.verifyPayee(f.actor);
        f.bank(1L,new RemittancePayeeService.Bank("Recipient A","98765432101","SBIN0001234","SBI","Kolkata"),2L);
        var p=RemittancePayeeProfile.read(f.bill.getPayeeDetails());assertFalse(f.bill.isPayeeVerified());assertNull(p.hrVerifiedBy());assertNull(p.bankProofId());assertNull(p.entitlementProofId());
        assertThrows(BusinessRuleViolationException.class,()->f.verify(1L,2L,true));
    }
    @Test void allocatedInstructionsCannotBeChanged(){
        var f=new Fixture();f.allocated=true;f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());
        assertThrows(BusinessRuleViolationException.class,()->f.bank(1L,new RemittancePayeeService.Bank("A","12345678901","SBIN0001234","SBI","Branch"),2L));
    }
    @Test void releasedFailedRecipientCanHaveBankDetailsCorrected(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());f.bill.failed("Bank account rejected");
        f.bank(1L,new RemittancePayeeService.Bank("Recipient A","98765432101","SBIN0001234","SBI","Kolkata"),2L);
        assertFalse(f.bill.isPayeeVerified());assertNull(RemittancePayeeProfile.read(f.bill.getPayeeDetails()).hrVerifiedBy());
    }
    @Test void paidRecipientBankDetailsCannotBeChanged(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());f.bill.paid(f.checker,"NEFT-A",LocalDate.of(2026,12,3));
        assertThrows(BusinessRuleViolationException.class,()->f.bank(1L,new RemittancePayeeService.Bank("A","12345678901","SBIN0001234","SBI","Branch"),2L));
    }
    @Test void splitBlocksParentAndCreatesSeparateExactPayments(){
        var f=new Fixture();f.split(1L,List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","SPOUSE",n("60")),new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"B","CHILD",n("40"))),2L);
        assertTrue(f.bill.isRecipientSplit());assertEquals(3,f.rows.size());assertEquals(0,n("60.00").compareTo(f.rows.get(3L).getAmount()));
        assertEquals(1L,f.rows.get(3L).getParentBillId());assertFalse(f.rows.get(3L).isPayeeVerified());
        assertThrows(BusinessRuleViolationException.class,()->f.split(1L,List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","SPOUSE",n("100"))),2L));
        assertThrows(BusinessRuleViolationException.class,()->f.verify(1L,2L,true));
    }
    @Test void unknownOrForeignNomineesAreRejected(){var f=new Fixture();assertThrows(BusinessRuleViolationException.class,()->f.split(1L,List.of(new RemittancePayeeService.Recipient("NOMINEE",999L,null,null,n("100"))),2L));}
    @Test void proofTypesAreDetectedFromContentInsteadOfClientMime(){
        assertEquals("application/pdf",RemittancePayeeService.proofMime("%PDF-1.7".getBytes()));
        assertThrows(BusinessRuleViolationException.class,()->RemittancePayeeService.proofMime("<html>pretend.pdf</html>".getBytes()));
    }
    @Test void ordinaryDetailsMaskSavedRecipientAccount(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());
        var d=f.service.detail(1L);assertEquals("****8901",d.maskedAccount());assertNull(d.profile().accountNo());
    }
    @Test void deceasedLegacyVerifyEndpointCannotBypassRecipientChecks(){
        var f=new Fixture();var service=new ClaimSupplementaryBillService(f.repo,f.employees);
        assertThrows(BusinessRuleViolationException.class,()->service.verifyPayee(1L,2L));
    }
    @Test void employeeBankVersionChangeRequiresFreshVerification(){
        var f=new Fixture();f.employee.setStatus(EmployeeStatus.ACTIVE);
        var account=new EmployeeBankAccount(f.employee,"SBI","Kolkata","12345678901","SBIN0001234");set(account,"id",10L);set(account,"version",1L);
        f.bill.setPayeeDetails(in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.capture(f.employee,account));
        assertTrue(in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.matches(f.bill,account));
        set(account,"version",2L);
        assertFalse(in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.matches(f.bill,account));
    }
    @Test void recipientInstructionUsesRecipientBankAndDetectsLaterDrift()throws Exception {
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().verified(2L,"2026-12-03T00:00:00Z").json());f.bill.verifyPayee(f.actor);
        var engine=new RemittanceService(null,null,null,null,null,null,null,null,null,null,null,f.repo,null,null,null,null,null,null);
        var lookup=RemittanceService.class.getDeclaredMethod("loadBeneficiarySnapshot",String.class,Long.class,Employee.class);lookup.setAccessible(true);
        var bank=lookup.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,1L,f.employee);
        var number=bank.getClass().getDeclaredMethod("accountNo");number.setAccessible(true);assertEquals("12345678901",number.invoke(bank));
        var sourceMethod=RemittanceService.class.getDeclaredMethod("loadSourceState",String.class,Long.class);sourceMethod.setAccessible(true);
        var source=sourceMethod.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,1L);
        var signature=source.getClass().getDeclaredMethod("signature");signature.setAccessible(true);
        assertTrue(((String)signature.invoke(source)).length()<=200);assertFalse(((String)signature.invoke(source)).contains("12345678901"));
        var revision=new RemittanceItemInstructionRevision(10L,1,f.bill.getAmount(),RemittancePaymentMethod.NEFT,null,null,"12345678901","SBIN0001234","Recipient A","PENDING_AUTHORIZATION",(String)signature.invoke(source),f.actor);
        var matches=RemittanceService.class.getDeclaredMethod("materialSignatureMatches",String.class,source.getClass(),RemittanceItemInstructionRevision.class);matches.setAccessible(true);
        f.bill.authorize(f.checker);
        assertEquals(true,matches.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,sourceMethod.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,1L),revision));
        var p=profile();f.bill.setPayeeDetails(new RemittancePayeeProfile(p.type(),null,p.name(),p.relationship(),p.share(),p.accountHolder(),"22222222222",p.ifsc(),p.bankName(),p.branch(),11L,12L,2L,"2026-12-03T00:00:00Z").json());f.bill.verifyPayee(f.actor);
        assertEquals(false,matches.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,sourceMethod.invoke(engine,RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,1L),revision));
    }
    @Test void parentIsPaidOnlyAfterEveryRecipientPaymentIsPaid(){
        var f=new Fixture();f.split(1L,List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","SPOUSE",n("60")),new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"B","CHILD",n("40"))),2L);
        f.rows.get(3L).authorize(f.checker);f.rows.get(4L).authorize(f.checker);
        var payments=new ClaimSupplementaryBillService(f.repo,f.employees);
        payments.markPaid(3L,"NEFT-A",LocalDate.of(2026,12,3),3L);assertEquals(ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION,f.bill.getStatus());
        payments.markPaid(4L,"NEFT-B",LocalDate.of(2026,12,3),3L);assertEquals(ClaimSupplementaryBill.Status.PAID,f.bill.getStatus());
    }
    @Test void recipientCorrectionRetainsTheEarlierAllocationRecords(){
        var f=new Fixture();f.split(1L,List.of(new RemittancePayeeService.Recipient("LEGAL_HEIR",null,"A","SPOUSE",n("100"))),2L);
        f.resetRecipients(1L,"Correct the approved allocation before payment",2L);
        assertFalse(f.bill.isRecipientSplit());assertEquals(ClaimSupplementaryBill.Status.REVERSED,f.rows.get(3L).getStatus());
        assertEquals(2,f.rows.size());
    }
    @Test void financeSanctionerMayAuthorizeAfterIndependentPayeeVerification(){
        var f=new Fixture();f.bill.verifyPayee(f.checker);
        var service=new ClaimSupplementaryBillService(f.repo,f.employees);
        assertThrows(BusinessRuleViolationException.class,()->service.authorize(1L,3L));
        service.authorize(1L,2L);assertEquals(ClaimSupplementaryBill.Status.AUTHORIZED,f.bill.getStatus());
        assertThrows(BusinessRuleViolationException.class,()->service.markPaid(1L,"NEFT",LocalDate.of(2026,12,3),3L));
    }
    @Test void staleProofReviewCannotConfirmEntitlementOrPayee(){
        var f=new Fixture();f.bill.setParentBillId(99L);f.bill.setPayeeDetails(profile().json());var old=f.service.reviewToken(f.bill);
        f.bill.setPayeeDetails(profile().withDocuments(33L,12L).json());
        assertTrue(assertThrows(BusinessRuleViolationException.class,()->f.service.entitlement(1L,2L,"Checked",old)).getMessage().contains("changed"));
        assertTrue(assertThrows(BusinessRuleViolationException.class,()->f.service.verify(1L,2L,true,old)).getMessage().contains("changed"));
        assertFalse(f.bill.isPayeeVerified());
    }
    @SuppressWarnings("unchecked") static <T>T proxy(Class<T> type,java.util.function.BiFunction<String,Object[],Object> call){return (T)Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(p,m,a)->call.apply(m.getName(),a));}
    static void set(Object o,String field,Object value){try{var f=o.getClass().getDeclaredField(field);f.setAccessible(true);f.set(o,value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    static class Fixture {
        final Employee employee=new Employee("E1","Test","Employee","test@example.invalid",LocalDate.of(2000,1,1),new Department("IT","IT"),new Designation("Manager"));
        final Employee actor=new Employee("H2","Test","Official","official@example.invalid",LocalDate.of(2000,1,1),new Department("HR","HR"),new Designation("Manager"));
        final Employee checker=new Employee("F3","Test","Checker","checker@example.invalid",LocalDate.of(2000,1,1),new Department("Finance","Finance"),new Designation("Manager"));
        final ClaimSupplementaryBill bill;ClaimSupplementaryBill parent;final Map<Long,ClaimSupplementaryBill> rows=new LinkedHashMap<>();boolean allocated;
        final EmployeeRepository employees=proxy(EmployeeRepository.class,(m,a)->Optional.of(Objects.equals(a[0],3L)?checker:actor));
        final ClaimSupplementaryBillRepository repo=proxy(ClaimSupplementaryBillRepository.class,(m,a)->switch(m){
            case "findById","findForUpdate"->Optional.ofNullable(Objects.equals(a[0],99L)?parent:rows.get(a[0]));
            case "findByParentBillIdOrderByIdAsc"->rows.values().stream().filter(b->Objects.equals(b.getParentBillId(),a[0])).toList();
            case "saveAndFlush"->{var b=(ClaimSupplementaryBill)a[0];long id=rows.size()+2L;set(b,"id",id);rows.put(id,b);yield b;}
            default->List.of();
        });
        final JdbcTemplate jdbc=new JdbcTemplate(){
            @Override public int update(String sql,Object...args){return 1;}
            @Override public List<Map<String,Object>> queryForList(String sql,Object...args){return List.of();}
            @Override public <T>List<T> query(String sql,RowMapper<T> mapper,Object...args){
                List<T> out=new ArrayList<>();for(var doc:List.of(new Object[]{11L,"BANK_PROOF","bank.pdf","application/pdf"},new Object[]{12L,"ENTITLEMENT","entitlement.pdf","application/pdf"})){
                    var rs=proxy(java.sql.ResultSet.class,(m,a)->doc[(Integer)a[0]-1]);try{out.add(mapper.mapRow(rs,0));}catch(Exception ex){throw new IllegalStateException(ex);}}
                return out;
            }
        };
        final RemittancePayeeService service;
        void split(Long id,List<RemittancePayeeService.Recipient> rows,Long actor){service.split(id,rows,actor,service.reviewToken(bill));}
        void bank(Long id,RemittancePayeeService.Bank bank,Long actor){service.bank(id,bank,actor,service.reviewToken(bill));}
        void entitlement(Long id,Long actor,String remarks){service.entitlement(id,actor,remarks,service.reviewToken(bill));}
        void verify(Long id,Long actor,boolean checked){service.verify(id,actor,checked,service.reviewToken(bill));}
        void resetRecipients(Long id,String reason,Long actor){service.resetRecipients(id,reason,actor,service.reviewToken(bill));}
        Fixture(){set(employee,"id",1L);employee.setStatus(EmployeeStatus.DECEASED);set(actor,"id",2L);set(checker,"id",3L);
            parent=new ClaimSupplementaryBill("PARENT",ClaimSupplementaryBill.TADA_REIMBURSEMENT,5L,"TADA-5",employee,n("100.01"),actor);set(parent,"id",99L);
            bill=new ClaimSupplementaryBill("TADA:1",ClaimSupplementaryBill.TADA_REIMBURSEMENT,5L,"TADA-5",employee,n("100.01"),actor);set(bill,"id",1L);rows.put(1L,bill);
            service=new RemittancePayeeService(repo,employees,proxy(EmployeeNomineeRepository.class,(m,a)->m.equals("findById")?Optional.empty():List.of()),
                proxy(EmployeeBankAccountRepository.class,(m,a)->Optional.empty()),proxy(RemittanceAllocationRepository.class,(m,a)->allocated?Optional.of(new RemittanceAllocation(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,1L)):Optional.empty()),null,jdbc);
        }
    }
    @SuppressWarnings("removal") public static void main(String[] args)throws Exception{
        System.setSecurityManager(new SecurityManager(){@Override public void checkPermission(java.security.Permission p){if(p instanceof java.net.SocketPermission)throw new SecurityException("Network disabled");}});
        int count=0;for(var m:RemittancePayeeTest.class.getDeclaredMethods())if(m.isAnnotationPresent(Test.class)){try{m.invoke(new RemittancePayeeTest());count++;}catch(InvocationTargetException ex){throw new AssertionError(m.getName(),ex.getCause());}}
        System.out.println("PASS: "+count+" recipient payment regressions; network disabled.");
    }
}
