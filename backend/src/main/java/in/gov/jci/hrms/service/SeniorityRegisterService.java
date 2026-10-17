package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.*;
import in.gov.jci.hrms.entity.*;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class SeniorityRegisterService {

    private final SeniorityRegisterRepository registers;
    private final SeniorityRegisterVersionRepository versions;
    private final SeniorityDraftEntryRepository drafts;
    private final SeniorityVersionEntryRepository versionEntries;
    private final SeniorityRepresentationRepository representations;
    private final SeniorityRegisterAuditRepository audit;
    private final SeniorityRegisterExtensionRepository extensions;
    private final EmployeeRepository employees;
    private final ObjectMapper json;

    public SeniorityRegisterService(SeniorityRegisterRepository registers,
            SeniorityRegisterVersionRepository versions,
            SeniorityDraftEntryRepository drafts,
            SeniorityVersionEntryRepository versionEntries,
            SeniorityRepresentationRepository representations,
            SeniorityRegisterAuditRepository audit,
            SeniorityRegisterExtensionRepository extensions,
            EmployeeRepository employees,
            ObjectMapper json) {
        this.registers = registers; this.versions = versions; this.drafts = drafts;
        this.versionEntries = versionEntries; this.representations = representations;
        this.audit = audit; this.extensions = extensions; this.employees = employees;
        this.json = json;
    }

    @Transactional
    public SeniorityRegisterResponse create(SeniorityRegisterCreateRequest req, String actor) {
        if (registers.existsByUnitCode(req.unitCode().trim()))
            throw new IllegalArgumentException("Seniority register already exists for unit: " + req.unitCode());
        SeniorityRegister reg = new SeniorityRegister(req.unitCode().trim(), req.cadreCode().trim(),
                req.gradeCode(), req.description().trim(), actor);
        reg.configure(req.representationPeriodDays(), req.extensionAuthorityRole(), req.separationRuleReference());
        registers.save(reg);
        recordAudit(reg.getId(), null, "CREATED", actor, "HR_MAKER_PERS", "{}", toJson(reg), null, null);
        return SeniorityRegisterResponse.from(reg);
    }

    @Transactional
    public SeniorityDraftEntry addDraftEntry(Long registerId, SeniorityDraftEntryRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getStatus() != SeniorityRegisterStatus.DRAFT)
            throw new IllegalStateException("Draft entries can only be added to DRAFT registers");
        if (drafts.existsByRegister_IdAndEmployee_Id(registerId, req.employeeId()))
            throw new IllegalArgumentException("Employee already has a draft entry in this register");
        if (drafts.existsByRegister_IdAndSeniorityRank(registerId, req.seniorityRank()))
            throw new IllegalArgumentException("Seniority rank " + req.seniorityRank() + " is already taken in this register");
        Employee emp = employees.findById(req.employeeId())
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", req.employeeId()));
        SeniorityAppointmentType apt = SeniorityAppointmentType.valueOf(req.appointmentType());
        SeniorityDraftEntry entry = new SeniorityDraftEntry(reg, emp, req.seniorityRank(), apt,
                req.regularAppointmentDate(), req.selectionOrderReference(), req.selectListReference(),
                req.feederSeniorityRank(), actor);
        reg.markPrepared(actor, role);
        return drafts.save(entry);
    }

    @Transactional
    public List<SeniorityVersionEntryResponse> publishProvisional(Long registerId, SeniorityPublishProvisionalRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getStatus() != SeniorityRegisterStatus.DRAFT)
            throw new IllegalStateException("Only DRAFT registers can be published as provisional");
        List<SeniorityDraftEntry> draftEntries = drafts.findByRegister_IdOrderBySeniorityRank(registerId);
        if (draftEntries.isEmpty())
            throw new IllegalStateException("Cannot publish provisional: no draft entries exist");
        // Validate ordering completeness
        validateOrderingCompleteness(draftEntries);

        int nextVersion = versions.countByRegister_IdAndVersionType(registerId, "PROVISIONAL") + 1;
        SeniorityRegisterVersion ver = versions.save(new SeniorityRegisterVersion(reg, "PROVISIONAL", nextVersion,
                actor, role, req.orderReference(), null));
        List<SeniorityVersionEntry> snapshotEntries = snapshotEntries(ver, draftEntries);
        versionEntries.saveAll(snapshotEntries);
        reg.publishProvisional(ver.getId(), actor, role);
        recordAudit(reg.getId(), ver.getId(), "PROVISIONAL_PUBLISHED", actor, role, "{}", toJson(reg), null, req.orderReference());
        return snapshotEntries.stream().map(SeniorityVersionEntryResponse::from).toList();
    }

    @Transactional
    public SeniorityRepresentation submitRepresentation(Long registerId, Long entryId,
            SeniorityRepresentationSubmitRequest req, Employee employee) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getStatus() != SeniorityRegisterStatus.PROVISIONAL_PUBLISHED)
            throw new IllegalStateException("Representations can only be submitted during PROVISIONAL_PUBLISHED period");
        if (reg.getRepresentationDeadline() != null && Instant.now().isAfter(reg.getRepresentationDeadline()))
            throw new IllegalStateException("Representation period has closed");
        SeniorityVersionEntry entry = versionEntries.findById(entryId)
                .orElseThrow(() -> new MasterDataNotFoundException("SeniorityVersionEntry", entryId));
        if (!entry.getVersion().getId().equals(reg.getProvisionalVersionId()))
            throw new IllegalArgumentException("Entry does not belong to the current provisional version");
        if (representations.findByVersionIdAndEmployee_Id(reg.getProvisionalVersionId(), employee.getId()).isPresent())
            throw new IllegalStateException("You have already submitted a representation for this version");
        SeniorityRepresentation rep = representations.save(new SeniorityRepresentation(entry, employee, req.claim()));
        recordAudit(reg.getId(), reg.getProvisionalVersionId(), "REPRESENTATION_SUBMITTED", employee.getEmployeeCode(), "EMPLOYEE", "{}", toJson(rep), null, null);
        return rep;
    }

    @Transactional
    public SeniorityRepresentation decideRepresentation(Long registerId, Long representationId,
            SeniorityRepresentationDecisionRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getStatus() != SeniorityRegisterStatus.PROVISIONAL_PUBLISHED)
            throw new IllegalStateException("Representations can only be decided for PROVISIONAL_PUBLISHED registers");
        SeniorityRepresentation rep = representations.findById(representationId)
                .orElseThrow(() -> new MasterDataNotFoundException("SeniorityRepresentation", representationId));
        if (!rep.getVersionId().equals(reg.getProvisionalVersionId()))
            throw new IllegalArgumentException("Representation does not belong to the current provisional version");
        String before = toJson(rep);
        rep.decide(req.decision(), actor, role, req.remarks(), req.correctedEntryJson());
        recordAudit(reg.getId(), reg.getProvisionalVersionId(), "REPRESENTATION_DECIDED", actor, role, before, toJson(rep), null, null);
        return representations.save(rep);
    }

    @Transactional
    public SeniorityRegisterResponse closeRepresentations(Long registerId, String actor) {
        SeniorityRegister reg = findRegister(registerId);
        reg.closeRepresentations(actor);
        recordAudit(reg.getId(), reg.getProvisionalVersionId(), "REPRESENTATIONS_CLOSED", actor, "HR_ADMIN_PERS", "{}", toJson(reg), null, null);
        return SeniorityRegisterResponse.from(reg);
    }

    @Transactional
    public SeniorityRegisterResponse finalApprove(Long registerId, SeniorityFinalApproveRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        // Unresolved representations block final approval
        if (reg.getProvisionalVersionId() != null) {
            boolean hasUnresolved = representations.existsByVersionIdAndStatusIn(
                    reg.getProvisionalVersionId(), List.of("SUBMITTED"));
            if (hasUnresolved)
                throw new IllegalStateException("Unresolved representations exist: all representations must be decided before final approval");
        }
        reg.approve(actor, role);
        recordAudit(reg.getId(), reg.getProvisionalVersionId(), "FINAL_APPROVED", actor, role, "{}", toJson(reg), req.remarks(), req.orderReference());
        return SeniorityRegisterResponse.from(reg);
    }

    @Transactional
    public List<SeniorityVersionEntryResponse> publishFinal(Long registerId, SeniorityPublishProvisionalRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getStatus() != SeniorityRegisterStatus.APPROVED)
            throw new IllegalStateException("Only APPROVED registers can be published as final");
        // Build final version from provisional, applying accepted representation corrections
        SeniorityRegisterVersion provisionalVer = versions.findById(reg.getProvisionalVersionId())
                .orElseThrow(() -> new IllegalStateException("Provisional version not found"));
        List<SeniorityVersionEntry> provisionalEntries = versionEntries.findByVersion_IdOrderBySeniorityRank(reg.getProvisionalVersionId());

        int nextVersion = versions.countByRegister_IdAndVersionType(reg.getId(), "FINAL") + 1;
        SeniorityRegisterVersion finalVer = versions.save(new SeniorityRegisterVersion(reg, "FINAL", nextVersion,
                actor, role, req.orderReference(), provisionalVer));
        // Apply accepted representation corrections
        List<SeniorityRepresentation> acceptedReps = representations.findByVersionId(reg.getProvisionalVersionId())
                .stream().filter(r -> "ACCEPTED".equals(r.getStatus())).toList();
        Map<Long, SeniorityRepresentation> correctionsByEntry = new HashMap<>();
        acceptedReps.forEach(r -> correctionsByEntry.put(r.getVersionEntry().getId(), r));

        List<SeniorityVersionEntry> finalEntries = new ArrayList<>();
        for (SeniorityVersionEntry pe : provisionalEntries) {
            SeniorityRepresentation correction = correctionsByEntry.get(pe.getId());
            String correctedJson = correction != null ? correction.getCorrectedEntryJson() : null;
            SeniorityVersionEntry fe = new SeniorityVersionEntry(finalVer, pe.getEmployee(),
                    pe.getSeniorityRank(), pe.getAppointmentType(), pe.getRegularAppointmentDate(),
                    pe.getSelectionOrderReference(), pe.getSelectListReference(),
                    pe.getFeederSeniorityRank(), pe.getEligibilityStatus(), pe.getExclusionReason(),
                    pe.getRemarks(), correctedJson != null ? correctedJson : pe.getRemarks());
            // If there's a correction, apply it
            if (correction != null && correction.getCorrectedEntryJson() != null) {
                applyCorrectionJson(fe, correction.getCorrectedEntryJson());
            }
            finalEntries.add(fe);
        }
        versionEntries.saveAll(finalEntries);
        reg.publishFinal(finalVer.getId(), actor, role);
        recordAudit(reg.getId(), finalVer.getId(), "FINAL_PUBLISHED", actor, role, "{}", toJson(reg), null, req.orderReference());
        return finalEntries.stream().map(SeniorityVersionEntryResponse::from).toList();
    }

    @Transactional
    public SeniorityRegisterResponse extendRepresentationDeadline(Long registerId, SeniorityExtendRequest req, String actor, String role) {
        SeniorityRegister reg = findRegister(registerId);
        Instant oldDeadline = reg.getRepresentationDeadline();
        String before = toJson(reg);
        reg.extendRepresentationDeadline(req.newDeadline(), actor, role);
        SeniorityRegisterExtension ext = extensions.save(new SeniorityRegisterExtension(
                reg.getId(), oldDeadline, req.newDeadline(), actor, role, req.reason(), req.orderReference()));
        recordAudit(reg.getId(), reg.getProvisionalVersionId(), "DEADLINE_EXTENDED", actor, role,
                before, toJson(reg), req.reason(), req.orderReference());
        return SeniorityRegisterResponse.from(reg);
    }

    @Transactional(readOnly = true)
    public SeniorityRegisterResponse get(Long id) { return SeniorityRegisterResponse.from(findRegister(id)); }

    @Transactional(readOnly = true)
    public List<SeniorityRegisterResponse> list() {
        return registers.findAll().stream().map(SeniorityRegisterResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<SeniorityVersionEntryResponse> getVersionEntries(Long registerId, String versionType) {
        SeniorityRegister reg = findRegister(registerId);
        java.util.UUID versionId = "FINAL".equalsIgnoreCase(versionType) ? reg.getFinalVersionId() : reg.getProvisionalVersionId();
        if (versionId == null) return List.of();
        return versionEntries.findByVersion_IdOrderBySeniorityRank(versionId)
                .stream().map(SeniorityVersionEntryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<SeniorityAuditResponse> getAudit(Long registerId) {
        findRegister(registerId);
        return audit.findByRegisterIdOrderByOccurredAtDesc(registerId).stream()
                .map(SeniorityAuditResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<SeniorityRepresentation> getRepresentations(Long registerId) {
        SeniorityRegister reg = findRegister(registerId);
        if (reg.getProvisionalVersionId() == null) return List.of();
        return representations.findByVersionId(reg.getProvisionalVersionId());
    }

    private SeniorityRegister findRegister(Long id) {
        return registers.findById(id).orElseThrow(() -> new MasterDataNotFoundException("SeniorityRegister", id));
    }

    private List<SeniorityVersionEntry> snapshotEntries(SeniorityRegisterVersion ver, List<SeniorityDraftEntry> draftEntries) {
        return draftEntries.stream().map(d -> new SeniorityVersionEntry(ver, d.getEmployee(), d.getSeniorityRank(),
                d.getAppointmentType().name(), d.getRegularAppointmentDate(),
                d.getSelectionOrderReference(), d.getSelectListReference(),
                d.getFeederSeniorityRank(), d.getEligibilityStatus(), d.getExclusionReason(),
                d.getRemarks(), "{\"source\":\"DRAFT_SNAPSHOT\"}")).toList();
    }

    private void validateOrderingCompleteness(List<SeniorityDraftEntry> entries) {
        List<String> diagnostics = new ArrayList<>();
        for (SeniorityDraftEntry e : entries) {
            if (e.getAppointmentType() == SeniorityAppointmentType.DIRECT_RECRUITMENT
                    && (e.getSelectionOrderReference() == null || e.getSelectionOrderReference().isBlank())) {
                diagnostics.add("UNRESOLVED_ORDERING:employee=" + e.getEmployee().getId() + ":missing selection_order_reference");
            }
            if (e.getAppointmentType() == SeniorityAppointmentType.PROMOTION
                    && (e.getSelectListReference() == null || e.getSelectListReference().isBlank())) {
                diagnostics.add("UNRESOLVED_ORDERING:employee=" + e.getEmployee().getId() + ":missing select_list_reference");
            }
        }
        if (!diagnostics.isEmpty())
            throw new IllegalStateException("Ordering not fully resolved: " + String.join("; ", diagnostics));
    }

    private void applyCorrectionJson(SeniorityVersionEntry fe, String correctedJson) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> corrected = json.readValue(correctedJson, Map.class);
            if (corrected.containsKey("seniority_rank")) fe.applyCorrection(
                    ((Number) corrected.get("seniority_rank")).intValue(),
                    fe.getRegularAppointmentDate(), fe.getSelectionOrderReference(),
                    fe.getSelectListReference(), fe.getEligibilityStatus(), fe.getExclusionReason());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid corrected entry JSON: " + e.getMessage());
        }
    }

    private String toJson(Object o) {
        try { return json.writeValueAsString(o); } catch (JsonProcessingException e) { return "{}"; }
    }

    private void recordAudit(Long registerId, java.util.UUID versionId, String action,
                              String actor, String role, String before, String after,
                              String remarks, String orderRef) {
        audit.save(new SeniorityRegisterAudit(registerId, versionId, action, actor, role, before, after, remarks, orderRef));
    }
}
