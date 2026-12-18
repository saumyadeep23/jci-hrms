package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.dto.TourView.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.repository.*;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.time.*;
import java.util.*;

@Service
@Transactional(readOnly=true)
public class TourWorkflowService {
    private final TourRequestRepository tours;
    private ReportingAuthorityService reportingAuthorities;
    @org.springframework.beans.factory.annotation.Autowired
    public void setReportingAuthorities(ReportingAuthorityService service) { this.reportingAuthorities=service; }
    private final EmployeeRepository employees;
    private final LeaveApplicationRepository leaves;
    private final LeaveSanctionAuthorityResolver resolver;
    private final AttendanceAggregationService attendance;
    private final TravelClaimService claims;
    private final TravelClaimRepository claimRepository;
    private final DocumentUploadService uploads;
    private final DocumentStorageService storage;
    private final ObjectMapper json;
    private Clock clock = Clock.system(ZoneId.of("Asia/Kolkata"));
    public TourWorkflowService(TourRequestRepository tours, EmployeeRepository employees,
        LeaveApplicationRepository leaves, LeaveSanctionAuthorityResolver resolver,
        AttendanceAggregationService attendance, TravelClaimService claims, TravelClaimRepository claimRepository,
        DocumentUploadService uploads, DocumentStorageService storage, ObjectMapper json) {
        this.tours=tours; this.employees=employees; this.leaves=leaves; this.resolver=resolver;
        this.attendance=attendance; this.claims=claims; this.claimRepository=claimRepository;
        this.uploads=uploads; this.storage=storage; this.json=json;
    }
    public void setClock(Clock clock) { this.clock=clock; }
    private LocalDate today() { return LocalDate.now(clock); }
    private Employee employee(Long actor) {
        if(actor==null) throw new AccessDeniedException("An employee-linked account is required");
        return employees.findById(actor).orElseThrow(()->new AccessDeniedException("Employee account unavailable"));
    }
    private TourRequest find(Long id, boolean lock) {
        return (lock?tours.findForUpdate(id):tours.findById(id))
            .orElseThrow(()->new BusinessRuleViolationException("Tour request not found"));
    }
    private void owner(TourRequest t, Long actor) {
        employee(actor);
        if(!t.getEmployee().getId().equals(actor)) throw new AccessDeniedException("This tour belongs to another official");
    }
    private void readable(TourRequest t, Long actor) {
        employee(actor);
        if(t.getEmployee().getId().equals(actor)) return;
        if(route(t).stream().noneMatch(s->s.employeeId().equals(actor)))
            throw new AccessDeniedException("You are not a participant in this tour approval route");
    }
    private void editable(TourRequest t) {
        if(t.getStatus()!=TourRequestStatus.DRAFT && t.getStatus()!=TourRequestStatus.RETURNED)
            fail("Only a draft or returned tour can be edited");
    }
    private <T> T read(String value, TypeReference<T> type, T empty) {
        if(value==null) return empty;
        try { return json.readValue(value,type); } catch(java.io.IOException e) { throw new IllegalStateException("Stored tour data is invalid",e); }
    }
    private String write(Object value) {
        try { return json.writeValueAsString(value); } catch(java.io.IOException e) { throw new IllegalStateException(e); }
    }
    private List<RouteStep> route(TourRequest t) { return read(t.getRouteJson(),new TypeReference<List<RouteStep>>(){},List.of()); }
    private List<Document> documents(TourRequest t) { return read(t.getDocumentsJson(),new TypeReference<List<Document>>(){},List.of()); }
    private TourForm form(TourRequest t) { return read(t.getDetailsJson(),new TypeReference<TourForm>(){},null); }
    private void action(TourRequest t, String verb, Long actor, String remarks) {
        var history = new ArrayList<>(read(t.getHistoryJson(),new TypeReference<List<Action>>(){},List.of()));
        history.add(new Action(verb,actor,employee(actor).getFullName(),remarks,Instant.now(clock)));
        t.setHistoryJson(write(history));
    }
    private TourView view(TourRequest t) {
        Employee e=t.getEmployee();
        return new TourView(t.getId(),t.getRequestNumber(),e.getId(),e.getEmployeeCode(),e.getFullName(),
            e.getDesignation()==null?null:e.getDesignation().getTitle(),t.getStatus().name(),t.isPostFacto(),form(t),
            route(t),t.getRoutePosition(),t.getCurrentAssigneeId(),
            read(t.getHistoryJson(),new TypeReference<List<Action>>(){},List.of()),
            documents(t).stream().map(d->new Document(d.id(),d.name(),null,d.mimeType(),d.bytes())).toList(),
            t.getSubmittedAt(),t.getApprovedAt(),t.getVersion(),
            claimRepository.findByTourRequestId(t.getId()).map(TravelClaim::getId).orElse(null));
    }
    public List<TourView> mine(Long actor) { employee(actor); return tours.findByEmployeeIdOrderByCreatedAtDesc(actor).stream().map(this::view).toList(); }
    public List<TourView> participated(Long actor) { employee(actor); return tours.findRoutedTo(actor).stream().map(this::view).toList(); }
    public List<TourView> inbox(Long actor) { employee(actor); return tours.findByCurrentAssigneeIdAndStatusOrderBySubmittedAtAsc(actor,TourRequestStatus.PENDING_APPROVAL).stream().map(this::view).toList(); }
    public TourView get(Long id, Long actor) { var t=find(id,false);readable(t,actor);return view(t); }
    public List<RouteStep> preview(Long actor) {
        employee(actor);
        return resolveRoute(actor);
    }
    private List<RouteStep> resolveRoute(Long actor) {
        if(employee(actor).isExternalOfficer()) {
            if(reportingAuthorities==null) throw new BusinessRuleViolationException("External officer tour authority is not configured");
            var sanction=reportingAuthorities.resolve(actor,today(),"TOUR_SANCTION")
                .orElseThrow(()->new BusinessRuleViolationException("Configure an authorised Tour Sanction mapping for this external officer"));
            List<RouteStep> externalRoute=new ArrayList<>();
            reportingAuthorities.resolve(actor,today()).filter(r->!r.employee().getId().equals(sanction.employee().getId()))
                .ifPresent(r->externalRoute.add(new RouteStep(r.employee().getId(),r.employee().getFullName(),r.employee().getDesignation().getTitle(),"REPORTING_AUTHORITY")));
            externalRoute.add(new RouteStep(sanction.employee().getId(),sanction.employee().getFullName(),sanction.employee().getDesignation().getTitle(),"SANCTIONING_AUTHORITY"));
            return List.copyOf(externalRoute);
        }
        var r=resolver.resolve(actor,today());
        var steps=r.route().stream().map(n->new RouteStep(n.employee().getId(),n.employee().getFullName(),
            n.post()!=null && n.post().getDesignation()!=null?n.post().getDesignation().getTitle():null,n.type())).toList();
        if(steps.isEmpty() || !steps.get(steps.size()-1).employeeId().equals(r.sanctionAuthority().getId()))
            fail("The leave approval route has no final sanctioning authority");
        return steps;
    }
    @Transactional
    public TourView create(TourForm f, Long actor) {
        Employee e=employee(actor); validate(f,false);
        String ref="TOUR/"+today().getYear()+"/"+String.format("%06d",tours.nextReference());
        var t=new TourRequest(ref,e,f.purpose().strip(),f.origin().strip(),f.destination().strip(),f.startDate(),f.endDate(),postFacto(f));
        t.setDetailsJson(write(f)); t=tours.saveAndFlush(t);action(t,"DRAFT_CREATED",actor,null);
        return view(tours.saveAndFlush(t));
    }
    @Transactional
    public TourView update(Long id, TourForm f, long version, Long actor) {
        var t=find(id,true);owner(t,actor);editable(t);version(t,version); validate(f,false);
        t.revise(f.purpose().strip(),f.origin().strip(),f.destination().strip(),f.startDate(),f.endDate(),postFacto(f));
        t.setDetailsJson(write(f));action(t,"DRAFT_UPDATED",actor,null);return view(tours.saveAndFlush(t));
    }
    private boolean postFacto(TourForm f) { return f.startDate().isBefore(today()); }
    static void validateWindow(TourForm f, LocalDate today) {
        if(f.startDate().isBefore(today)) {
            if(today.isAfter(f.endDate().plusDays(5))) fail("Post facto submission is allowed only up to 5 calendar days after tour completion");
            if(f.delayedReason()==null || f.delayedReason().isBlank()) fail("Reason for delayed submission is mandatory for post facto requests");
        }
    }
    private void validate(TourForm f, boolean submitting) {
        if(f.endDate().isBefore(f.startDate())) fail("Tour completion cannot precede departure");
        if(java.time.temporal.ChronoUnit.DAYS.between(f.startDate(),f.endDate())>366) fail("Tour period cannot exceed 366 days");
        if(!"MULTIPLE_DAYS".equals(f.duration()) && !f.startDate().equals(f.endDate())) fail("Select Multiple Days for a tour spanning more than one date");
        if("MULTIPLE_DAYS".equals(f.duration()) && !f.endDate().isAfter(f.startDate())) fail("Multiple Days requires at least two dates");
        if("FIRST_HALF".equals(f.duration()) && (!"FIRST_HALF".equals(f.startSession()) || !"FIRST_HALF".equals(f.endSession()))) fail("First-half duration requires first-half sessions");
        if("SECOND_HALF".equals(f.duration()) && (!"SECOND_HALF".equals(f.startSession()) || !"SECOND_HALF".equals(f.endSession()))) fail("Second-half duration requires second-half sessions");
        if("FULL_DAY".equals(f.duration()) && (!"FIRST_HALF".equals(f.startSession()) || !"SECOND_HALF".equals(f.endSession()))) fail("Full Day must cover both sessions");
        if(f.startDate().equals(f.endDate()) && "SECOND_HALF".equals(f.startSession()) && "FIRST_HALF".equals(f.endSession())) fail("End session precedes start session");
        for(var j:f.journeys()) {
            if(j.date().isBefore(f.startDate())||j.date().isAfter(f.endDate())) fail("Journey dates must fall within the tour period");
            if("OTHER".equals(j.mode()) && (j.otherMode()==null||j.otherMode().isBlank())) fail("Describe the Other transport mode");
        }
        if(!f.officeVehicleRequired() && f.journeys().stream().anyMatch(j->"OFFICE_VEHICLE".equals(j.mode()))) fail("Office vehicle travel requires a separate vehicle requirement");
        if(f.officeVehicleRequired() && f.vehicles().isEmpty()) fail("Add at least one office vehicle requirement");
        if(!f.officeVehicleRequired() && !f.vehicles().isEmpty()) fail("Remove vehicle rows or select Office vehicle required");
        for(var v:f.vehicles()) {
            if(v.pickupAt().toLocalDate().isBefore(f.startDate())||v.pickupAt().toLocalDate().isAfter(f.endDate())) fail("Vehicle pickup must fall within the tour period");
            if("OUTSTATION_DUTY".equals(v.requirement()) && v.returnAt()==null) fail("Expected return is required for an outstation vehicle");
            if(v.returnAt()!=null && (v.returnAt().isBefore(v.pickupAt())||v.returnAt().toLocalDate().isAfter(f.endDate()))) fail("Vehicle return must follow pickup and fall within the tour period");
        }
        if(submitting) validateWindow(f,today());
    }
    private static void fail(String text) { throw new BusinessRuleViolationException(text); }
    private void version(TourRequest t, long v) { if(t.getVersion()!=v) fail("This request changed. Refresh it before continuing"); }
    private void checkOverlaps(TourRequest t) {
        // Serialise submissions/approvals for this applicant before checking session overlap.
        employees.findForWorkflowUpdate(t.getEmployee().getId()).orElseThrow(()->new AccessDeniedException("Employee unavailable"));
        var others=tours.findByEmployeeIdOrderByCreatedAtDesc(t.getEmployee().getId()).stream()
            .filter(o->!o.getId().equals(t.getId()) && (o.getStatus()==TourRequestStatus.APPROVED||o.getStatus()==TourRequestStatus.PENDING_APPROVAL)).toList();
        var applications=new ArrayList<LeaveApplication>();
        for(var status:List.of(LeaveApplicationStatus.APPROVED,LeaveApplicationStatus.PENDING_APPROVAL))
            applications.addAll(leaves.findByEmployeeIdAndStatusAndStartDateLessThanEqualAndEndDateGreaterThanEqual(t.getEmployee().getId(),status,t.getEndDate(),t.getStartDate()));
        for(LocalDate d=t.getStartDate();!d.isAfter(t.getEndDate());d=d.plusDays(1)) {
            for(var o:others) if((t.sessionsOn(d)&o.sessionsOn(d))!=0) fail("Overlapping tour request: "+o.getRequestNumber()+" on "+d);
            for(var l:applications) if(!d.isBefore(l.getStartDate())&&!d.isAfter(l.getEndDate())) {
                int mask=l.getLeaveSession()==LeaveSession.FIRST_HALF?1:l.getLeaveSession()==LeaveSession.SECOND_HALF?2:3;
                if((t.sessionsOn(d)&mask)!=0) fail("Leave overlaps the requested tour on "+d);
            }
        }
    }
    @Transactional
    public TourView submit(Long id, long version, Long actor) {
        var t=find(id,true);owner(t,actor);editable(t);version(t,version);
        var f=form(t); if(f==null) fail("Complete the tour application before submitting");
        validate(f,true);checkOverlaps(t);
        var steps=resolveRoute(actor); t.setRouteJson(write(steps));t.setRoutePosition(0);
        t.setCurrentAssigneeId(steps.get(0).employeeId());t.setStatus(TourRequestStatus.PENDING_APPROVAL);
        t.setSubmittedAt(Instant.now(clock));
        t.revise(t.getPurpose(),t.getOrigin(),t.getDestination(),t.getStartDate(),t.getEndDate(),postFacto(f));
        action(t,"SUBMITTED",actor,null);return view(tours.saveAndFlush(t));
    }
    @Transactional
    public TourView decide(Long id, String decision, String remarks, long version, Long actor) {
        var t=find(id,true);employee(actor);version(t,version);
        if(t.getStatus()!=TourRequestStatus.PENDING_APPROVAL || !Objects.equals(t.getCurrentAssigneeId(),actor))
            throw new AccessDeniedException("Only the current assigned official can act on this request");
        if(t.getEmployee().getId().equals(actor)) throw new AccessDeniedException("Self approval is not permitted");
        var steps=route(t);int pos=t.getRoutePosition();boolean last=pos==steps.size()-1;
        switch(decision) {
            case "FORWARD" -> {
                if(last) fail("Final authority must approve or return/reject");
                t.setRoutePosition(pos+1);t.setCurrentAssigneeId(steps.get(pos+1).employeeId());
            }
            case "APPROVE" -> {
                if(!last) fail("Forward to the final authority for approval");
                checkOverlaps(t);t.setStatus(TourRequestStatus.APPROVED);t.setApprovedAt(Instant.now(clock));t.setCurrentAssigneeId(null);
            }
            case "RETURN", "REJECT" -> {
                if(remarks==null||remarks.isBlank()) fail("Remarks are mandatory when returning or rejecting a request");
                t.setStatus("RETURN".equals(decision)?TourRequestStatus.RETURNED:TourRequestStatus.REJECTED);t.setCurrentAssigneeId(null);
            }
            default -> fail("Unknown tour decision");
        }
        action(t,decision,actor,remarks);tours.saveAndFlush(t);
        if(t.getStatus()==TourRequestStatus.APPROVED) recalculate(t);
        return view(t);
    }
    private void recalculate(TourRequest t) {
        if(t.getEmployee().isExternalOfficer()) return;
        for(LocalDate d=t.getStartDate();!d.isAfter(t.getEndDate())&&!d.isAfter(today());d=d.plusDays(1))
            attendance.evaluateRecordedOfficialDuty(t.getEmployee().getId(),d);
    }
    @Transactional
    public TourView withdraw(Long id, String remarks, long version, Long actor) {
        var t=find(id,true);owner(t,actor);version(t,version);
        if(t.getStatus()!=TourRequestStatus.DRAFT && t.getStatus()!=TourRequestStatus.RETURNED && t.getStatus()!=TourRequestStatus.PENDING_APPROVAL)
            fail("Only a draft, returned or pending request can be withdrawn");
        t.setStatus(TourRequestStatus.WITHDRAWN);t.setCurrentAssigneeId(null);action(t,"WITHDRAWN",actor,remarks);
        return view(tours.saveAndFlush(t));
    }
    @Transactional
    public TourView upload(Long id, MultipartFile file, Long actor) {
        var t=find(id,true);owner(t,actor);editable(t);var docs=new ArrayList<>(documents(t));
        if(docs.size()>=10) fail("Maximum 10 supporting documents per tour");
        var result=uploads.upload(file,UploadCategory.TOUR_SUPPORTING_DOCUMENT);
        docs.add(new Document(UUID.randomUUID().toString(),result.originalFileName(),result.fileS3Key(),result.mimeType(),result.fileSizeBytes()));
        t.setDocumentsJson(write(docs));action(t,"DOCUMENT_ADDED",actor,result.originalFileName());return view(tours.saveAndFlush(t));
    }
    @Transactional
    public TourView removeDocument(Long id, String documentId, Long actor) {
        var t=find(id,true);owner(t,actor);editable(t);var docs=new ArrayList<>(documents(t));
        if(!docs.removeIf(d->d.id().equals(documentId))) fail("Document not found");
        t.setDocumentsJson(write(docs));action(t,"DOCUMENT_REMOVED",actor,documentId);return view(tours.saveAndFlush(t));
    }
    public Document document(Long id, String documentId, Long actor) {
        var t=find(id,false);readable(t,actor);return documents(t).stream().filter(d->d.id().equals(documentId)).findFirst()
            .orElseThrow(()->new BusinessRuleViolationException("Document not found"));
    }
    public byte[] download(Long id, String documentId, Long actor) {
        var doc=document(id,documentId,actor);
        try {return storage.read(doc.key());} catch(java.io.IOException e) {throw new java.io.UncheckedIOException(e);}
    }
    @Transactional
    public Long createClaim(Long id, Long actor) {
        var t=find(id,true);owner(t,actor);
        if(t.getStatus()!=TourRequestStatus.APPROVED) fail("TA/DA claim requires an approved tour");
        var existing=claimRepository.findByTourRequestId(id);if(existing.isPresent()) return existing.get().getId();
        if(t.getEndDate().isAfter(today())) fail("Create the TA/DA claim after tour completion");
        var f=form(t);if(f==null) fail("Legacy tour requires manual TA/DA entry");
        var req=new TravelClaimRequest(t.getRequestNumber(),t.getApprovedAt().atZone(ZoneId.of("Asia/Kolkata")).toLocalDate(),
            t.getPurpose(),"Native HRMS tour sanction. Office vehicle requested: "+(f.officeVehicleRequired()?"Yes; confirm actual provision in journey entries":"No"),
            t.getStartDate(),t.getEndDate(),null,null,"LOCAL".equals(f.tourType())?"LOCAL_TOUR":"OUTSTATION");
        var created=claims.createDraft(req,t.getEmployee().getEmployeeCode());
        var claim=claimRepository.findById(created.id()).orElseThrow();claim.setTourRequestId(t.getId());claimRepository.saveAndFlush(claim);
        action(t,"TA_DA_DRAFT_CREATED",actor,"Claim ID "+claim.getId());return claim.getId();
    }
}
