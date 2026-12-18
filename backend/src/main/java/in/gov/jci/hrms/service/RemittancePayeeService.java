package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.dto.RemittancePayeeProfile;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.multipart.MultipartFile;
import java.math.*;
import java.time.Instant;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class RemittancePayeeService {
    private final ClaimSupplementaryBillRepository bills;
    private final EmployeeRepository employees;
    private final EmployeeNomineeRepository nominees;
    private final EmployeeBankAccountRepository accounts;
    private final RemittanceAllocationRepository allocations;
    private final DocumentStorageService storage;
    private final JdbcTemplate jdbc;
    public RemittancePayeeService(ClaimSupplementaryBillRepository bills,EmployeeRepository employees,
            EmployeeNomineeRepository nominees,EmployeeBankAccountRepository accounts,
            RemittanceAllocationRepository allocations,DocumentStorageService storage,JdbcTemplate jdbc){
        this.bills=bills;this.employees=employees;this.nominees=nominees;this.accounts=accounts;
        this.allocations=allocations;this.storage=storage;this.jdbc=jdbc;
    }
    public record Summary(Long id,String reference,String sourceType,String employee,String employeeCode,String recipient,
            BigDecimal amount,boolean deceased,boolean split,Long parentId,boolean verified,boolean entitlementVerified,boolean locked){}
    public record Recipient(String type,Long nomineeId,String name,String relationship,BigDecimal share){}
    public record Bank(String accountHolder,String accountNo,String ifsc,String bankName,String branch){}
    public record Proof(Long id,String category,String filename,String mime){}
    public record Nominee(Long id,String name,String relationship,String nominationType,BigDecimal share){}
    public record Detail(Summary bill,RemittancePayeeProfile profile,String maskedAccount,String bankName,String branch,String ifsc,
            List<Proof> documents,List<Nominee> nominees,List<Summary> recipients,List<Map<String,Object>> history,String reviewToken){}
    public List<Summary> list(Specification<ClaimSupplementaryBill> scope){
        return bills.findAll(scope.and((root,q,cb)->root.get("status").in(List.of(ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION,ClaimSupplementaryBill.Status.FAILED))))
            .stream().map(this::summary).toList();
    }
    private Summary summary(ClaimSupplementaryBill b){
        var p=RemittancePayeeProfile.read(b.getPayeeDetails());
        return new Summary(b.getId(),b.getSourceReference(),b.getSourceType(),b.getEmployee().getFullName(),b.getEmployee().getEmployeeCode(),
            p==null?b.getEmployee().getFullName():p.name(),b.getAmount(),b.isDeceasedPayment(),b.isRecipientSplit(),b.getParentBillId(),b.isPayeeVerified() && (b.getParentBillId()!=null || in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.matches(b,accounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(b.getEmployee().getId(),BankAccountStatus.ACTIVE).orElse(null))),p!=null&&p.hrVerifiedBy()!=null,
            !editableState(b) || allocations.findReserved(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,b.getId()).isPresent());
    }
    public Detail detail(Long id){
        var b=find(id);var p=b.getParentBillId()==null?null:RemittancePayeeProfile.read(b.getPayeeDetails());
        String account=null,bank=null,branch=null,ifsc=null;
        if(p!=null){account=p.accountNo();bank=p.bankName();branch=p.branch();ifsc=p.ifsc();
            // Never return stored full account numbers as ordinary screen data.
            p=new RemittancePayeeProfile(p.type(),p.nomineeId(),p.name(),p.relationship(),p.share(),p.accountHolder(),null,p.ifsc(),p.bankName(),p.branch(),p.bankProofId(),p.entitlementProofId(),p.hrVerifiedBy(),p.hrVerifiedAt());
        }else if(!b.isDeceasedPayment()){
            var a=accounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(b.getEmployee().getId(),BankAccountStatus.ACTIVE).orElse(null);
            if(a!=null){account=a.getBankAccountNumber();bank=a.getBankName();branch=a.getBankBranch();ifsc=a.getBankIfsc();}
        }
        return new Detail(summary(b),p,mask(account),bank,branch,ifsc,proofs(id),
            nominees.findByEmployeeId(b.getEmployee().getId()).stream().map(n->new Nominee(n.getId(),n.getName(),n.getRelationship().name(),n.getNomineeFor().name(),n.getSharePercentage())).toList(),
            bills.findByParentBillIdOrderByIdAsc(id).stream().filter(r->r.getStatus()!=ClaimSupplementaryBill.Status.REVERSED && r.getStatus()!=ClaimSupplementaryBill.Status.CANCELLED).map(this::summary).toList(),
            jdbc.queryForList("SELECT a.action_type, e.full_name AS actor, a.remarks, a.acted_at FROM claim_payee_actions a JOIN employees e ON e.id=a.actor_id WHERE a.bill_id=? ORDER BY a.id",id),reviewToken(b));
    }
    @Transactional public void split(Long id,List<Recipient> requested,Long actorId,String token){
        var parent=editable(id);requireReview(parent,token);
        if(!parent.isDeceasedPayment() || parent.getParentBillId()!=null)throw rule("Recipient allocation is only available for a deceased employee's original bill");
        if(parent.isRecipientSplit())throw rule("Recipients are already allocated; existing allocations cannot be replaced silently");
        var shares=amounts(parent.getAmount(),requested);
        Employee actor=actor(actorId);Set<Long> nominated=new HashSet<>();Set<String> identities=new HashSet<>();
        for(int i=0;i<requested.size();i++){
            var r=requested.get(i);String name=r.name(),relationship=r.relationship();
            if("NOMINEE".equals(r.type())){
                if(r.nomineeId()==null || !nominated.add(r.nomineeId()))throw rule("Select each nominee once");
                var n=nominees.findById(r.nomineeId()).orElseThrow(()->rule("Nominee not found"));
                if(!n.getEmployee().getId().equals(parent.getEmployee().getId()))throw rule("Nominee belongs to another employee");
                name=n.getName();relationship=n.getRelationship().name();
            }else if(!"LEGAL_HEIR".equals(r.type()))throw rule("Select nominee or legal heir");
            name=text(name,150);relationship=text(relationship,50);
            if(!identities.add(name.toLowerCase(Locale.ROOT)+"|"+relationship.toLowerCase(Locale.ROOT)))throw rule("Duplicate recipient");
            var child=new ClaimSupplementaryBill("RECIPIENT:"+UUID.randomUUID(),parent.getSourceType(),parent.getSourceId(),parent.getSourceReference(),parent.getEmployee(),shares.get(i),actor);
            child.setParentBillId(id);
            child.setPayeeDetails(new RemittancePayeeProfile(r.type(),r.nomineeId(),name,relationship,r.share(),null,null,null,null,null,null,null,null,null).json());
            bills.saveAndFlush(child);audit(child.getId(),actorId,"RECIPIENT_CREATED","Entitlement requires HR confirmation for this payment head");
        }
        parent.setRecipientSplit(true);audit(id,actorId,"RECIPIENTS_ALLOCATED","Allocated "+requested.size()+" recipients; parent bill blocked from direct payment");
    }
    public static List<BigDecimal> amounts(BigDecimal total,List<Recipient> rows){
        if(rows==null||rows.isEmpty()||rows.size()>20)throw rule("Supply 1 to 20 recipients");
        BigDecimal sum=BigDecimal.ZERO;
        for(var r:rows){if(r==null||r.share()==null||r.share().signum()<=0||r.share().scale()>2)throw rule("Each recipient needs a positive share with at most two decimals");sum=sum.add(r.share());}
        if(sum.compareTo(new BigDecimal("100"))!=0)throw rule("Recipient shares must total 100%");
        List<BigDecimal> result=new ArrayList<>();BigDecimal allocated=BigDecimal.ZERO;
        for(int i=0;i<rows.size();i++){var value=i==rows.size()-1?total.subtract(allocated):total.multiply(rows.get(i).share()).divide(new BigDecimal("100"),2,RoundingMode.DOWN);
            if(value.signum()<=0)throw rule("Every recipient must have a positive payment amount");result.add(value);allocated=allocated.add(value);}
        return result;
    }
    @Transactional public void resetRecipients(Long id,String reason,Long actorId,String token){
        var parent=editable(id);requireReview(parent,token);reason=text(reason,500);
        if(!parent.isRecipientSplit() || parent.getParentBillId()!=null)throw rule("Original allocated bill required");
        for(var row:bills.findByParentBillIdOrderByIdAsc(id)){
            if(row.getStatus()==ClaimSupplementaryBill.Status.REVERSED || row.getStatus()==ClaimSupplementaryBill.Status.CANCELLED)continue;
            var child=editable(row.getId());child.reverse(reason);audit(child.getId(),actorId,"RECIPIENT_ALLOCATION_REVERSED",reason);
        }
        parent.setRecipientSplit(false);audit(id,actorId,"RECIPIENT_ALLOCATION_RESET",reason);
    }
    @Transactional public void bank(Long id,Bank bank,Long actorId,String token){
        if(bank==null)throw rule("Bank details are required");
        var b=editable(id);requireReview(b,token);var p=profile(b);String account=bank.accountNo()==null||bank.accountNo().isBlank()?p.accountNo():bank.accountNo().trim();
        var next=new RemittancePayeeProfile(p.type(),p.nomineeId(),p.name(),p.relationship(),p.share(),text(bank.accountHolder(),150),account,
            text(bank.ifsc(),11).toUpperCase(Locale.ROOT),text(bank.bankName(),100),text(bank.branch(),100),null,null,null,null);
        if(!next.complete())throw rule("Enter valid recipient bank details, including account holder, account number, bank/branch and IFSC");
        b.setPayeeDetails(next.json());invalidateParent(b);audit(id,actorId,"BANK_DETAILS_CHANGED","Account "+mask(p.accountNo())+" to "+mask(next.accountNo())+"; IFSC "+p.ifsc()+" to "+next.ifsc()+". Fresh bank proof, entitlement proof and verification are required");
    }
    @Transactional public void upload(Long id,String category,MultipartFile file,Long actorId,String token){
        var b=editable(id);requireReview(b,token);var p=profile(b);
        if(!Set.of("BANK_PROOF","ENTITLEMENT").contains(category))throw rule("Unsupported proof category");
        if(file==null||file.isEmpty()||file.getSize()>8*1024*1024)throw rule("Upload a PDF, PNG or JPEG no larger than 8 MB");
        try{
            byte[] bytes=file.getBytes();String mime=proofMime(bytes);
            String key="remittance-payees/"+id+"/"+UUID.randomUUID();storage.store(key,bytes);
            String filename=Objects.toString(file.getOriginalFilename(),"proof").replaceAll("[\\\\/\\r\\n]","_");if(filename.length()>255)filename=filename.substring(filename.length()-255);
            Long docId=jdbc.queryForObject("INSERT INTO claim_payee_documents(bill_id,category,original_filename,mime_type,storage_key,uploaded_by) VALUES(?,?,?,?,?,?) RETURNING id",Long.class,id,category,filename,mime,key,actorId);
            b.setPayeeDetails(p.withDocuments("BANK_PROOF".equals(category)?docId:p.bankProofId(),"ENTITLEMENT".equals(category)?docId:p.entitlementProofId()).json());
            invalidateParent(b);
            audit(id,actorId,"PROOF_UPLOADED",category+" document "+docId);
        }catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
    }
    public static String proofMime(byte[] b){
        if(b.length>=5 && new String(b,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-"))return "application/pdf";
        if(b.length>=8 && b[0]==(byte)137 && b[1]==80 && b[2]==78 && b[3]==71 && b[4]==13 && b[5]==10 && b[6]==26 && b[7]==10)return "image/png";
        if(b.length>=3 && b[0]==(byte)255 && b[1]==(byte)216 && b[2]==(byte)255)return "image/jpeg";
        throw rule("Only PDF, PNG or JPEG proof is accepted");
    }
    @Transactional public void entitlement(Long id,Long actorId,String remarks,String token){
        var b=editable(id);requireReview(b,token);var p=profile(b);proofsRequired(id,p);
        remarks=text(remarks,2000);if(p.hrVerifiedBy()!=null)throw rule("Entitlement has already been verified");
        b.setPayeeDetails(p.verified(actorId,Instant.now().toString()).json());invalidateParent(b);audit(id,actorId,"HR_ENTITLEMENT_VERIFIED",remarks);
    }
    @Transactional public void verify(Long id,Long actorId,boolean declaration,String token){
        if(!declaration)throw rule("Confirm that recipient and bank details have been checked against supporting records");
        var b=editable(id);requireReview(b,token);
        if(b.isRecipientSplit())throw rule("Verify each recipient payment separately");
        if(b.getParentBillId()!=null){var p=profile(b);proofsRequired(id,p);if(p.hrVerifiedBy()==null)throw rule("HR must confirm entitlement before payee verification");}
        else{
            if(b.isDeceasedPayment())throw rule("Allocate nominee/legal-heir recipients; the deceased employee's account cannot be used");
            var account=accounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(b.getEmployee().getId(),BankAccountStatus.ACTIVE).orElseThrow(()->rule("Employee has no active primary disbursal bank account"));
            if(account.getBankAccountNumber()==null || !account.getBankAccountNumber().matches("[0-9]{6,35}") || account.getBankIfsc()==null || !account.getBankIfsc().matches("[A-Z]{4}0[A-Z0-9]{6}"))throw rule("Correct the employee's bank details in PIMS before verification");
            requireReview(b,token);
            b.setPayeeDetails(in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.capture(b.getEmployee(),account));
        }
        b.verifyPayee(actor(actorId));audit(id,actorId,"PAYEE_VERIFIED","Recipient and bank details checked; eligible for remittance preparation");
        if(b.getParentBillId()!=null){
            var parent=bills.findForUpdate(b.getParentBillId()).orElseThrow(()->rule("Original bill not found"));
            var children=bills.findByParentBillIdOrderByIdAsc(parent.getId()).stream().filter(r->r.getStatus()!=ClaimSupplementaryBill.Status.REVERSED && r.getStatus()!=ClaimSupplementaryBill.Status.CANCELLED).toList();
            if(!children.isEmpty() && children.stream().allMatch(ClaimSupplementaryBill::isPayeeVerified))parent.verifyPayee(actor(actorId));
        }
    }
    private void proofsRequired(Long id,RemittancePayeeProfile p){
        if(!p.complete()||p.bankProofId()==null||p.entitlementProofId()==null)throw rule("Complete bank details and upload bank proof and entitlement proof");
        var docs=proofs(id);
        if(docs.stream().noneMatch(d->d.id().equals(p.bankProofId())&&d.category().equals("BANK_PROOF"))||docs.stream().noneMatch(d->d.id().equals(p.entitlementProofId())&&d.category().equals("ENTITLEMENT")))throw rule("Supporting documents do not belong to this recipient");
    }
    public List<Proof> proofs(Long id){return jdbc.query("SELECT id,category,original_filename,mime_type FROM claim_payee_documents WHERE bill_id=? ORDER BY id",(rs,n)->new Proof(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4)),id);}
    public record Content(byte[] bytes,String mime){}
    public Content content(Long id,Long documentId){
        find(id);var rows=jdbc.queryForList("SELECT storage_key,mime_type FROM claim_payee_documents WHERE id=? AND bill_id=?",documentId,id);
        if(rows.size()!=1)throw rule("Supporting document not found for this payment");
        try{return new Content(storage.read((String)rows.getFirst().get("storage_key")),(String)rows.getFirst().get("mime_type"));}catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
    }
    private RemittancePayeeProfile profile(ClaimSupplementaryBill b){var p=RemittancePayeeProfile.read(b.getPayeeDetails());if(b.getParentBillId()==null||p==null)throw rule("Allocate recipients first");return p;}
    private void invalidateParent(ClaimSupplementaryBill b){if(b.getParentBillId()!=null)bills.findForUpdate(b.getParentBillId()).orElseThrow(()->rule("Original bill not found")).resetPayeeVerification();}
    private ClaimSupplementaryBill find(Long id){return bills.findById(id).orElseThrow(()->rule("Payment not found"));}
    private ClaimSupplementaryBill editable(Long id){
        var initial=find(id);
        if(initial.getParentBillId()!=null)bills.findForUpdate(initial.getParentBillId()).orElseThrow(()->rule("Original bill not found"));
        var b=bills.findForUpdate(id).orElseThrow(()->rule("Payment not found"));
        if(!editableState(b) || allocations.findReserved(RemittanceItem.CLAIM_SUPPLEMENTARY_BILL,id).isPresent())throw rule("Payment instructions are locked once allocated or processed");return b;
    }
    private static boolean editableState(ClaimSupplementaryBill b){return b.getStatus()==ClaimSupplementaryBill.Status.PENDING_AUTHORIZATION || b.getStatus()==ClaimSupplementaryBill.Status.FAILED;}
    String reviewToken(ClaimSupplementaryBill b){
        String snapshot=b.getId()+"|"+b.getStatus()+"|"+b.getAmount()+"|"+b.isRecipientSplit()+"|"+b.isPayeeVerified()+"|"+b.getPayeeDetails();
        if(b.isRecipientSplit())for(var recipient:bills.findByParentBillIdOrderByIdAsc(b.getId()))snapshot+="|"+recipient.getId()+":"+recipient.getStatus()+":"+recipient.getPayeeDetails()+":"+recipient.isPayeeVerified();
        if(b.getParentBillId()==null && !b.isDeceasedPayment()){
            var bank=accounts.findByEmployeeIdAndPrimaryDisbursalTrueAndStatus(b.getEmployee().getId(),BankAccountStatus.ACTIVE).orElse(null);
            snapshot+="|"+(bank==null?"missing":in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.capture(b.getEmployee(),bank));
        }
        return in.gov.jci.hrms.dto.RemittancePayeeBankSnapshot.fingerprint(snapshot);
    }
    private void requireReview(ClaimSupplementaryBill b,String token){if(token==null || !token.equals(reviewToken(b)))throw rule("Payment or bank details changed. Close and reopen the record, review the latest details and try again.");}
    private Employee actor(Long id){return employees.findById(id).orElseThrow(()->rule("Official not found"));}
    private void audit(Long id,Long actor,String action,String remarks){actor(actor);jdbc.update("INSERT INTO claim_payee_actions(bill_id,actor_id,action_type,remarks) VALUES(?,?,?,?)",id,actor,action,remarks);}
    private static String mask(String s){return s==null?null:"****"+s.substring(Math.max(0,s.length()-4));}
    private static String text(String s,int max){if(s==null||s.isBlank()||s.trim().length()>max)throw rule("Required text is missing or too long");return s.trim();}
    private static BusinessRuleViolationException rule(String s){return new BusinessRuleViolationException(s);}
}
