package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EsbServiceBookReadModelDto;
import in.gov.jci.hrms.dto.EsbServiceBookReadModelDto.*;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.EsbEventLedger;
import in.gov.jci.hrms.entity.EsbMaster;
import in.gov.jci.hrms.entity.LeaveLedgerEntry;
import in.gov.jci.hrms.repository.EmployeeEmploymentCategoryRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.EsbEventLedgerRepository;
import in.gov.jci.hrms.repository.EsbMasterRepository;
import in.gov.jci.hrms.repository.RegularPayFixationRepository;
import in.gov.jci.hrms.repository.LeaveLedgerEntryRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Aggregates the six official read-only Service Book parts from their ESB ledger representation. */
@Service
public class EsbViewService {
 private static final ZoneId IST=ZoneId.of("Asia/Kolkata"); private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd-MM-yyyy"); private static final DateTimeFormatter STAMP=DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss").withZone(IST);
 private final EmployeeRepository employees; private final EsbMasterRepository masters; private final EsbEventLedgerRepository ledger;
 private final EmployeeServiceBookRepository legacyEvents; private final EmployeeEmploymentCategoryRepository employmentCategories; private final RegularPayFixationRepository payFixations; private final LeaveLedgerEntryRepository leaveLedger;
 @Autowired public EsbViewService(EmployeeRepository employees,EsbMasterRepository masters,EsbEventLedgerRepository ledger, EmployeeServiceBookRepository legacyEvents, EmployeeEmploymentCategoryRepository employmentCategories, RegularPayFixationRepository payFixations, LeaveLedgerEntryRepository leaveLedger){this.employees=employees;this.masters=masters;this.ledger=ledger;this.legacyEvents=legacyEvents;this.employmentCategories=employmentCategories;this.payFixations=payFixations;this.leaveLedger=leaveLedger;}
 /** Compatibility constructor retained for focused ESB read-model tests written before the optional read-through sources were introduced. */
 public EsbViewService(EmployeeRepository employees, EsbMasterRepository masters, EsbEventLedgerRepository ledger){this(employees,masters,ledger,null,null,null,null);}
 @Transactional(readOnly=true) public EsbServiceBookReadModelDto getEmployeeServiceBook(Long employeeId,String requestingUserId,Set<String> roles){
  Employee employee=employees.findById(employeeId).orElseThrow(()->new IllegalArgumentException("Employee not found: "+employeeId)); authorize(employeeId,requestingUserId,roles);
  EsbMaster master=masters.findByEmployeeIdAndActiveTrue(employeeId).orElse(null); String number=master==null?null:master.getServiceBookNumber();
  List<LedgerEventDto> all=part(master,"III"); List<LedgerEventDto> postings=part(master,"IV");
  // Existing service-book facts remain visible during ESB digitisation.  Once a Part has
  // approved ESB entries, the immutable ESB ledger is the displayed source for that Part.
  if(all.isEmpty()) all=legacy(employeeId, Set.of("PROMOTION","PAY_FIXATION","INCREMENT","JOINING","TRANSFER"));
  if(postings.isEmpty()) postings=legacy(employeeId, Set.of("TRANSFER","POSTING","TRANSFER_CUM_PROMOTION","PROMOTION"));
  return new EsbServiceBookReadModelDto(employee.getEmployeeCode(),number,personal(employee,number),new QualificationsDto(part(master,"II")),new ServiceRecordsDto(all),new PostingsDto(postings),new LtcHistoryDto(part(master,"V")),new LeaveAccountDto(part(master,"VI"),leaveTransactions(employeeId)));
 }
 @Transactional(readOnly=true) public EsbServiceBookReadModelDto getEmployeeServiceBookByCode(String code,String requestingUserId,Set<String> roles){return getEmployeeServiceBook(employees.findByEmployeeCode(code).orElseThrow(()->new IllegalArgumentException("Employee not found: "+code)).getId(),requestingUserId,roles);}
 public Object getPart(Long employeeId,String part,String requestingUserId,Set<String> roles){EsbServiceBookReadModelDto book=getEmployeeServiceBook(employeeId,requestingUserId,roles);return switch(part){case "I"->book.partI();case "II"->book.partII();case "III"->book.partIII();case "IV"->book.partIV();case "V"->book.partV();case "VI"->book.partVI();default->throw new IllegalArgumentException("partNumber must be I through VI");};}
 private void authorize(Long employeeId,String user,Set<String> roles){Set<String> safe=roles==null?Set.of():roles;if(String.valueOf(employeeId).equals(user)||safe.stream().anyMatch(Set.of("HR_PERS_VIEW","HR_PERS_ADMIN","HR_PERS_MAKER","HR_PERS_CHECKER","HR_ADMIN","HR_ADMIN_PERS","HR_MAKER_PERS")::contains))return;throw new AccessDeniedException("You are not authorised to view this Service Book");}
 private PersonalDataDto personal(Employee e,String number){String basic=payFixations==null?null:payFixations.findByEmployeeIdAndCurrentTrue(e.getId()).map(f->f.getBasicPay().toPlainString()).orElseGet(()->employmentCategories==null?null:employmentCategories.findByEmployeeId(e.getId()).map(c->c.getRegularBasicPay()==null?null:c.getRegularBasicPay().toPlainString()).orElse(null));return new PersonalDataDto(e.getEmployeeCode(),e.getFullName(),date(e.getDateOfBirth()),date(e.getDateOfJoining()),e.getDepartment()==null?null:e.getDepartment().getName(),e.getDesignation()==null?null:e.getDesignation().getTitle(),e.getRegionalOffice()==null?null:e.getRegionalOffice().getName(),basic,number);}
 private List<LedgerEventDto> part(EsbMaster master,String part){return master==null?List.of():ledger.findByEsbMasterIdAndPartNumberOrderByEffectiveDateDescEventRankAscOrderDateDescOrderReferenceDescIdDesc(master.getId(),part).stream().map(this::event).toList();}
 private LedgerEventDto event(EsbEventLedger e){return new LedgerEventDto(e.getId(),e.getEventType(),e.getEventRank(),date(e.getEffectiveDate()),date(e.getOrderDate()),e.getOrderReference(),e.getEventSnapshot(),e.getEvidentiaryStatus(),e.getWorkflowStatus(),stamp(e.getCreatedAt()));}
 private List<LeaveAccountEntryDto> leaveTransactions(Long employeeId){if(leaveLedger==null)return List.of();return leaveLedger.findByEmployeeId(employeeId).stream().filter(e->Set.of("EL","HPL").contains(e.getLeaveType().getCode().toUpperCase())).sorted(Comparator.comparing(LeaveLedgerEntry::getEntryDate).reversed().thenComparing(LeaveLedgerEntry::getId,Comparator.reverseOrder())).map(e->new LeaveAccountEntryDto(e.getId(),e.getLeaveType().getCode(),date(e.getEntryDate()),e.getSource().name(),e.getDeltaDays().signum()>0?e.getDeltaDays().toPlainString():null,e.getDeltaDays().signum()<0?e.getDeltaDays().abs().toPlainString():null,e.getDescription(),e.getSanctionReference()!=null?e.getSanctionReference():e.getRelatedLeaveApplication()==null?null:"Application #"+e.getRelatedLeaveApplication().getId(),stamp(e.getCreatedAt()))).toList();}
 private List<LedgerEventDto> legacy(Long employeeId,Set<String> eventTypes){if(legacyEvents==null)return List.of();return legacyEvents.findByEmployeeIdOrderByEventDateAscIdAsc(employeeId).stream().filter(e->eventTypes.contains(e.getEventType())).sorted(Comparator.comparing(EmployeeServiceBook::getEventDate).reversed().thenComparing(EmployeeServiceBook::getId,Comparator.reverseOrder())).map(e->{Map<String,Object> snapshot=new LinkedHashMap<>();if(e.getDesignation()!=null)snapshot.put("designation",e.getDesignation().getTitle());if(e.getDepartment()!=null)snapshot.put("department",e.getDepartment().getName());if(e.getRegionalOffice()!=null)snapshot.put("posting",e.getRegionalOffice().getName());if(e.getBasicPay()!=null)snapshot.put("basicPay",e.getBasicPay());if(e.getRemarks()!=null)snapshot.put("remarks",e.getRemarks());return new LedgerEventDto(e.getId(),e.getEventType(),null,date(e.getEventDate()),date(e.getOrderDate()),e.getOrderNumber(),snapshot,"MIGRATED_REFERENCE","APPROVED",stamp(e.getCreatedAt()));}).toList();}
 private String date(LocalDate d){return d==null?null:DATE.format(d);} private String stamp(Instant i){return i==null?null:STAMP.format(i);}
}
