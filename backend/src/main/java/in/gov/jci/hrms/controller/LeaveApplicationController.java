package in.gov.jci.hrms.controller;

import in.gov.jci.hrms.dto.LeaveApplicationPreviewRequest;
import in.gov.jci.hrms.dto.LeaveApplicationPreviewResponse;
import in.gov.jci.hrms.dto.LeaveApplicationRequest;
import in.gov.jci.hrms.dto.LeaveApplicationResponse;
import in.gov.jci.hrms.dto.LeaveDecisionRequest;
import in.gov.jci.hrms.security.AttendanceAggregationSecurity;
import in.gov.jci.hrms.security.SecurityUtils;
import in.gov.jci.hrms.service.LeaveApplicationService;
import in.gov.jci.hrms.service.CommutedLeaveLifecycleService;
import in.gov.jci.hrms.dto.FitnessCertificateRequest;
import in.gov.jci.hrms.dto.EvidenceVerificationRequest;
import org.springframework.beans.factory.annotation.Autowired;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.StationLeaveRequestRepository;
import in.gov.jci.hrms.dto.EssApplicationHistoryItemResponse;
import in.gov.jci.hrms.dto.EssApplicationHistoryResponse;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

@RestController
@RequestMapping("/api/leave-applications")
@PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_SELF_APPLY') or hasRole('HR_ADMIN')")
public class LeaveApplicationController {

    private final LeaveApplicationService leaveApplicationService;
    private final AttendanceAggregationSecurity attendanceAggSec;
    private final LeaveApplicationRepository leaveApplicationRepository;
    private final StationLeaveRequestRepository stationLeaveRequestRepository;
    private CommutedLeaveLifecycleService commutedLeaveLifecycleService;

    public LeaveApplicationController(LeaveApplicationService leaveApplicationService, AttendanceAggregationSecurity attendanceAggSec,
            LeaveApplicationRepository leaveApplicationRepository, StationLeaveRequestRepository stationLeaveRequestRepository) {
        this.leaveApplicationService = leaveApplicationService;
        this.attendanceAggSec = attendanceAggSec;
        this.leaveApplicationRepository = leaveApplicationRepository;
        this.stationLeaveRequestRepository = stationLeaveRequestRepository;
    }

    @Autowired void setCommutedLeaveLifecycleService(CommutedLeaveLifecycleService value){this.commutedLeaveLifecycleService=value;}

    private in.gov.jci.hrms.service.LeavePolicyService leavePolicyService;
    private in.gov.jci.hrms.service.LeavePolicyWorkflowService leavePolicyWorkflowService;
    private in.gov.jci.hrms.repository.EmployeeRepository employeeRepository;
    @Autowired(required = false) void setLeavePolicyService(in.gov.jci.hrms.service.LeavePolicyService value){this.leavePolicyService=value;}
    @Autowired(required = false) void setLeavePolicyWorkflowService(in.gov.jci.hrms.service.LeavePolicyWorkflowService value){this.leavePolicyWorkflowService=value;}
    private in.gov.jci.hrms.service.LeavePolicyRepository leavePolicyRepository;
    @Autowired(required = false) void setLeavePolicyRepository(in.gov.jci.hrms.service.LeavePolicyRepository value){this.leavePolicyRepository=value;}
    @Autowired(required = false) void setEmployeeRepository(in.gov.jci.hrms.repository.EmployeeRepository value){this.employeeRepository=value;}

    public record EvidenceAttachRequest(@jakarta.validation.constraints.NotBlank String evidenceType, @jakarta.validation.constraints.NotNull Long documentId) { }
    public record PersonnelClearanceRequest(@jakarta.validation.constraints.NotBlank String remarks) { }
    public record ResumptionRequest(@jakarta.validation.constraints.NotNull java.time.LocalDate actualResumptionDate) { }

    /** BOLA-safe: the browser never supplies an employee id - eligibility is always evaluated for the authenticated employee. */
    @GetMapping("/policy/eligibility")
    public List<in.gov.jci.hrms.service.LeavePolicyService.CategoryView> policyEligibility(Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        var employee = employeeRepository.findById(employeeId).orElseThrow(() -> new in.gov.jci.hrms.exception.EmployeeNotFoundException(employeeId));
        return leavePolicyService.eligibility(employee, java.time.LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }

    /** Category-wise leave register (HR Personnel): aggregate counts only - no employee data. */
    @GetMapping("/policy/category-register")
    @PreAuthorize("@rbac.hasPermission(authentication, 'LEAVE_AUTHORITY_RULE_VIEW')")
    public List<in.gov.jci.hrms.service.LeavePolicyRepository.CategoryRegisterRow> categoryRegister(@org.springframework.web.bind.annotation.RequestParam(required = false) Integer year) {
        return leavePolicyRepository.categoryRegister(year != null ? year : java.time.LocalDate.now(ZoneId.of("Asia/Kolkata")).getYear());
    }

    @GetMapping("/{id}/evidence")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id) or @leaveSec.isApprover(authentication, #id) or @leaveSec.isCurrentAssignee(authentication, #id) or @leaveSec.hasPermissionForApplication(authentication, #id, 'LEAVE_EVIDENCE_VERIFY')")
    public in.gov.jci.hrms.service.LeavePolicyWorkflowService.EvidenceView evidence(@PathVariable Long id) {
        return leavePolicyWorkflowService.evidence(id);
    }

    @PostMapping("/{id}/evidence")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public in.gov.jci.hrms.service.LeavePolicyRepository.Evidence attachEvidence(@PathVariable Long id, @Valid @RequestBody EvidenceAttachRequest request, Authentication authentication) {
        return leavePolicyWorkflowService.attachEvidence(id, request.evidenceType(), request.documentId(), SecurityUtils.currentEmployeeId(authentication));
    }

    /** ESS: upload a file and attach it as the named evidence in one step (the applicant only). */
    @PostMapping(value = "/{id}/evidence/upload", consumes = "multipart/form-data")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public in.gov.jci.hrms.service.LeavePolicyRepository.Evidence uploadEvidence(@PathVariable Long id, @org.springframework.web.bind.annotation.RequestParam("evidenceType") String evidenceType,
            @org.springframework.web.bind.annotation.RequestParam("file") org.springframework.web.multipart.MultipartFile file, Authentication authentication) {
        return leavePolicyWorkflowService.uploadEvidence(id, evidenceType, file, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/evidence/{evidenceId}/verification")
    @PreAuthorize("@leaveSec.hasPermissionForApplication(authentication, #id, 'LEAVE_EVIDENCE_VERIFY') or @leaveSec.isCurrentAssignee(authentication, #id)")
    public in.gov.jci.hrms.service.LeavePolicyRepository.Evidence verifyEvidence(@PathVariable Long id, @PathVariable Long evidenceId, @Valid @RequestBody EvidenceVerificationRequest request, Authentication authentication) {
        return leavePolicyWorkflowService.verifyEvidence(id, evidenceId, request.approved(), request.remarks(), SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/personnel-clearance")
    @PreAuthorize("@leaveSec.hasPermissionForApplication(authentication, #id, 'LEAVE_PERSONNEL_CLEARANCE')")
    public LeaveApplicationResponse personnelClearance(@PathVariable Long id, @Valid @RequestBody PersonnelClearanceRequest request, Authentication authentication) {
        return LeaveApplicationResponse.from(leavePolicyWorkflowService.recordPersonnelClearance(id, request.remarks(), SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{id}/resumption")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse resumption(@PathVariable Long id, @Valid @RequestBody ResumptionRequest request, Authentication authentication) {
        return LeaveApplicationResponse.from(leavePolicyWorkflowService.recordResumption(id, request.actualResumptionDate(), SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{id}/fitness-certificate")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse submitFitness(@PathVariable Long id,@Valid @RequestBody FitnessCertificateRequest request,Authentication authentication){
        return LeaveApplicationResponse.from(commutedLeaveLifecycleService.submitFitness(id,request.documentId(),request.actualResumptionDate(),SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping(value = "/{id}/medical-certificate", consumes = "multipart/form-data")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse uploadMedicalCertificate(@PathVariable Long id, @org.springframework.web.bind.annotation.RequestParam("file") org.springframework.web.multipart.MultipartFile file, Authentication authentication) {
        return LeaveApplicationResponse.from(commutedLeaveLifecycleService.uploadMedicalCertificate(id, file, SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{id}/medical-verification")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveApplicationResponse verifyMedical(@PathVariable Long id,@Valid @RequestBody EvidenceVerificationRequest request,Authentication authentication){
        return LeaveApplicationResponse.from(commutedLeaveLifecycleService.verifyMedical(id,request.approved(),request.remarks(),SecurityUtils.currentEmployeeId(authentication)));
    }

    @PostMapping("/{id}/fitness-verification")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveApplicationResponse verifyFitness(@PathVariable Long id,@Valid @RequestBody EvidenceVerificationRequest request,Authentication authentication){
        return LeaveApplicationResponse.from(commutedLeaveLifecycleService.verifyFitness(id,request.approved(),request.remarks(),SecurityUtils.currentEmployeeId(authentication)));
    }

    /** SEC-007 remediation (docs/security/SEC_001_002_REMEDIATION.md pattern) - overrides the class-level role-only check with an ownership-aware one. */
    @PostMapping
    @PreAuthorize("@attendanceAggSec.canEvaluateFor(authentication, #request.employeeId())")
    public ResponseEntity<LeaveApplicationResponse> create(@Valid @RequestBody LeaveApplicationRequest request, Authentication authentication) {
        Long callerEmployeeId = SecurityUtils.currentEmployeeId(authentication);
        boolean onBehalfOfOthersPermitted = attendanceAggSec.canActOnBehalfOfOthers(authentication);
        LeaveApplicationResponse created = leaveApplicationService.create(request, callerEmployeeId, onBehalfOfOthersPermitted);
        return ResponseEntity.created(URI.create("/api/leave-applications/" + created.id())).body(created);
    }

    /** Dry-run of the same CCS validation create() applies - lets the frontend show calendar-days vs. debitable-days and surface rule violations before the employee submits. */
    @PostMapping("/preview")
    @PreAuthorize("@attendanceAggSec.canEvaluateFor(authentication, #request.employeeId())")
    public LeaveApplicationPreviewResponse preview(@Valid @RequestBody LeaveApplicationPreviewRequest request) {
        return leaveApplicationService.preview(request);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id) or @leaveSec.isApprover(authentication, #id) or @leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveApplicationResponse getById(@PathVariable Long id) {
        return leaveApplicationService.getById(id);
    }

    /** Edits a DRAFT in place - LeaveApplicationService.update() enforces the DRAFT-only status guard. */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse update(@PathVariable Long id, @Valid @RequestBody LeaveApplicationRequest request) {
        return leaveApplicationService.update(id, request);
    }

    @GetMapping
    @PreAuthorize("hasRole('HR_ADMIN')")
    public Page<LeaveApplicationResponse> list(Pageable pageable) {
        return leaveApplicationService.list(pageable);
    }

    /** Browser never supplies an employee id: this is intentionally BOLA-safe ESS history. */
    @GetMapping("/mine")
    public EssApplicationHistoryResponse mine(@org.springframework.web.bind.annotation.RequestParam(required = false) Integer year,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String type,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String status,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        Long employeeId = SecurityUtils.currentEmployeeId(authentication);
        record Row(EssApplicationHistoryItemResponse item, Instant order) { }
        List<Row> rows = new java.util.ArrayList<>();
        leaveApplicationRepository.findByEmployeeId(employeeId).forEach(a -> {
            if (!in.gov.jci.hrms.entity.CombinedLeaveGroup.leader(a)) return;
            // Include the caller's drafts so they can resume or withdraw requests that
            // already reserve a date (in particular standalone RH applications).
            if (a.getStatus() == LeaveApplicationStatus.CANCELLED) return;
            if (year != null && a.getStartDate().getYear() != year) return;
            if (type != null && !type.isBlank() && !(a.getLeaveType().getCode().equalsIgnoreCase(type) || (in.gov.jci.hrms.entity.CombinedLeaveGroup.managed(a) && ("CL".equalsIgnoreCase(type)||"RH".equalsIgnoreCase(type)||"CL+RH".equalsIgnoreCase(type))))) return;
            if (status != null && !status.isBlank() && !a.getStatus().name().equalsIgnoreCase(status)) return;
            var assignee = a.getCurrentAssignedTo();
            rows.add(new Row(new EssApplicationHistoryItemResponse("LV-" + a.getId(), in.gov.jci.hrms.entity.CombinedLeaveGroup.code(a),
                    in.gov.jci.hrms.entity.CombinedLeaveGroup.start(a), in.gov.jci.hrms.entity.CombinedLeaveGroup.end(a), a.getCreatedAt(), a.getStatus().name(),
                    assignee == null ? null : assignee.getFullName(),
                    assignee == null || assignee.getDesignation() == null ? null : assignee.getDesignation().getTitle(),
                    false, a.getStatus() == LeaveApplicationStatus.DRAFT || a.getStatus() == LeaveApplicationStatus.PENDING_APPROVAL,
                    null, null), a.getCreatedAt()));
        });
        stationLeaveRequestRepository.findByEmployeeIdOrderByDepartureAtDesc(employeeId).forEach(s -> {
            var date = s.getDepartureAt().atZone(ZoneId.of("Asia/Kolkata")).toLocalDate();
            if (year != null && date.getYear() != year) return;
            if (type != null && !type.isBlank() && !"STATION_LEAVE".equalsIgnoreCase(type)) return;
            if (status != null && !status.isBlank() && !s.getStatus().name().equalsIgnoreCase(status)) return;
            var assignee = s.getCurrentAssignedTo();
            rows.add(new Row(new EssApplicationHistoryItemResponse("SL-" + s.getId(), "STATION_LEAVE", date,
                    s.getReturnAt().atZone(ZoneId.of("Asia/Kolkata")).toLocalDate(), s.getCreatedAt(), s.getStatus().name(),
                    assignee == null ? null : assignee.getFullName(), null, true,
                    s.getStatus().name().equals("DRAFT") || s.getStatus().name().startsWith("PENDING"),
                    s.getDepartureAt(), s.getReturnAt()), s.getCreatedAt()));
        });
        rows.sort(Comparator.comparing(Row::order).reversed());
        int from = Math.min(Math.max(0, page) * Math.max(1, Math.min(size, 100)), rows.size());
        int to = Math.min(from + Math.max(1, Math.min(size, 100)), rows.size());
        return new EssApplicationHistoryResponse(rows.subList(from, to).stream().map(Row::item).toList(), rows.size());
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasRole('HR_ADMIN') or @leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse submit(@PathVariable Long id) {
        return leaveApplicationService.submit(id);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveApplicationResponse approve(@PathVariable Long id, Authentication authentication) {
        return leaveApplicationService.sanction(id, null, SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("@leaveSec.isCurrentAssignee(authentication, #id)")
    public LeaveApplicationResponse reject(@PathVariable Long id, @RequestBody LeaveDecisionRequest request,
            Authentication authentication) {
        return leaveApplicationService.rejectWithRemarks(id, request.remarks(), SecurityUtils.currentEmployeeId(authentication));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("@leaveSec.isSelf(authentication, #id)")
    public LeaveApplicationResponse cancel(@PathVariable Long id) {
        return leaveApplicationService.cancel(id);
    }
}

