package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.LeaveActionType;
import in.gov.jci.hrms.entity.LeaveApplication;
import in.gov.jci.hrms.entity.LeaveApplicationAction;
import in.gov.jci.hrms.entity.LeaveApplicationStatus;
import in.gov.jci.hrms.entity.LeaveType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeDocumentRepository;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.LeaveApplicationActionRepository;
import in.gov.jci.hrms.repository.LeaveApplicationRepository;
import in.gov.jci.hrms.repository.LeaveTypeRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Leave Conversion (Policy 14): leave of any kind taken earlier may be converted into leave of another kind on an application within 30 calendar days of joining duty
 * after the leave, at the discretion of the leave sanctioning authority. The request is routed to the ORIGINAL sanctioning authority read from the immutable route
 * snapshot of the original application (never recalculated); the target leave is revalidated for the original period exactly as a fresh application; the accounting is
 * compensating and immutable (reverse the original, debit the converted leave once); a changed pay consequence creates a Payroll adjustment requirement.
 */
@Service
public class LeaveConversionService {
    public static final int WINDOW_DAYS = 30;
    private static final ObjectMapper JSON = new ObjectMapper();

    public record View(Long id, Long originalApplicationId, String originalLeaveType, String targetLeaveTypeCode, String targetLeaveTypeName, String status, String reason, LocalDate startDate,
                       LocalDate endDate, LocalDate returnDate, LocalDate deadline, java.time.Instant requestedAt, String employeeCode, String employeeName, String assignedToName,
                       java.time.Instant decidedAt, String decisionRemarks, Long newApplicationId, boolean payrollAdjustmentPending) { }

    private final JdbcTemplate jdbc;
    private final LeaveApplicationRepository applications;
    private final LeaveApplicationService leaveService;
    private final LeaveApplicationActionRepository actions;
    private final LeaveTypeRepository leaveTypes;
    private final EmployeeRepository employees;
    private final EmployeeDocumentRepository documents;
    private final LeavePolicyService policy;

    public LeaveConversionService(JdbcTemplate jdbc, LeaveApplicationRepository applications, LeaveApplicationService leaveService, LeaveApplicationActionRepository actions,
                                  LeaveTypeRepository leaveTypes, EmployeeRepository employees, EmployeeDocumentRepository documents, LeavePolicyService policy) {
        this.jdbc = jdbc; this.applications = applications; this.leaveService = leaveService; this.actions = actions; this.leaveTypes = leaveTypes; this.employees = employees;
        this.documents = documents; this.policy = policy;
    }

    private Employee employee(Long id) { return employees.findById(id).orElseThrow(() -> new EmployeeNotFoundException(id)); }
    private static LocalDate today() { return LocalDate.now(LeavePolicyService.IST); }

    /** Return-from-leave date: the recorded actual resumption, else the day after the sanctioned leave ends. */
    static LocalDate returnDate(LeaveApplication a) { return a.getActualResumptionDate() != null ? a.getActualResumptionDate() : a.getEndDate().plusDays(1); }

    // ------------------------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public View request(Long callerEmployeeId, Long originalApplicationId, Long targetLeaveTypeId, String reason, Map<String, Object> categoryDetails, Map<String, Long> evidenceDocuments) {
        LeaveApplication original = applications.findForUpdate(originalApplicationId).orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_ORIGINAL_NOT_FOUND: no such leave application"));
        if (!original.getEmployee().getId().equals(callerEmployeeId)) throw new AccessDeniedException("Only the employee who took the leave may request its conversion");
        if (reason == null || reason.isBlank()) throw new BusinessRuleViolationException("REASON_REQUIRED: the reason for the conversion is required");
        if (original.getStatus() != LeaveApplicationStatus.APPROVED) throw new BusinessRuleViolationException("CONVERSION_NOT_ELIGIBLE: only a sanctioned leave can be converted (status " + original.getStatus() + ")");
        LocalDate ret = returnDate(original), today = today();
        if (today.isBefore(ret)) throw new BusinessRuleViolationException("CONVERSION_BEFORE_RETURN: a conversion can be requested only after joining duty following the leave (from " + ret + ")");
        if (today.isAfter(ret.plusDays(WINDOW_DAYS))) {
            throw new BusinessRuleViolationException("CONVERSION_WINDOW_EXPIRED: the application had to be made within " + WINDOW_DAYS + " calendar days of joining duty on " + ret + " (by " + ret.plusDays(WINDOW_DAYS) + ")");
        }
        LeaveType target = leaveTypes.findById(targetLeaveTypeId).orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_TARGET_NOT_FOUND: no such leave type"));
        if (target.getId().equals(original.getLeaveType().getId())) throw new BusinessRuleViolationException("CONVERSION_SAME_CATEGORY: the target must be a different kind of leave");
        if (!target.isActive()) throw new LeavePolicyService.PolicyViolation("LEAVE_TYPE_NOT_AVAILABLE", target.getName() + " is not available");
        Long routeStepId = jdbc.queryForList("SELECT id FROM leave_application_route_steps WHERE leave_application_id = ? AND step_type = 'SANCTIONING_AUTHORITY' ORDER BY sequence_no DESC LIMIT 1",
                Long.class, original.getId()).stream().findFirst().orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_ROUTE_SNAPSHOT_MISSING: the original sanction route is not on record; the conversion cannot be routed"));
        Long authority = jdbc.queryForObject("SELECT authority_employee_id FROM leave_application_route_steps WHERE id = ?", Long.class, routeStepId);

        // the target must have been admissible for the original period (raises the stable business reason code otherwise)
        LeavePolicyService.Outcome outcome = leaveService.validateConversionTarget(original, target, categoryDetails);
        if (outcome.rule() != null) {
            var provided = evidenceDocuments == null ? Map.<String, Long>of() : evidenceDocuments;
            for (String phase : List.of("SUBMISSION", "SANCTION")) {
                for (var req : policy.requiredEvidence(outcome.rule().id(), categoryDetails == null ? Map.of() : categoryDetails, phase)) {
                    if (!provided.containsKey(req.evidenceType())) throw new LeavePolicyService.PolicyViolation("EVIDENCE_REQUIRED", req.description() + " [" + req.evidenceType() + "]");
                }
            }
        }
        if (evidenceDocuments != null) {
            for (Long documentId : evidenceDocuments.values()) {
                var doc = documents.findById(documentId).orElseThrow(() -> new BusinessRuleViolationException("DOCUMENT_NOT_FOUND: document " + documentId + " does not exist"));
                if (!doc.getEmployee().getId().equals(callerEmployeeId)) throw new AccessDeniedException("The document does not belong to the applicant");
            }
        }
        Long id;
        try {
            id = jdbc.queryForObject("INSERT INTO leave_conversion_requests (original_application_id, employee_id, target_leave_type_id, reason, category_details, evidence, return_date, requested_by, assigned_to_employee_id, route_step_id) "
                    + "VALUES (?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?) RETURNING id", Long.class, original.getId(), original.getEmployee().getId(), target.getId(), reason.trim(),
                    categoryDetails == null ? null : JSON.writeValueAsString(categoryDetails), evidenceDocuments == null ? null : JSON.writeValueAsString(evidenceDocuments),
                    java.sql.Date.valueOf(ret), callerEmployeeId, authority, routeStepId);
        } catch (org.springframework.dao.DuplicateKeyException dup) {
            throw new BusinessRuleViolationException("CONVERSION_ALREADY_REQUESTED: a conversion request already exists for this leave");
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new BusinessRuleViolationException("INVALID_DETAILS: the category details could not be read");
        }
        actions.save(new LeaveApplicationAction(original, employee(callerEmployeeId), LeaveActionType.CONVERSION_REQUESTED, null, "Conversion to " + target.getCode() + " requested: " + reason.trim()));
        return view(id);
    }

    /** Approval by the ORIGINAL sanctioning authority (the assignee recorded from the original route snapshot); serialised so a duplicate / concurrent approval is impossible. */
    @Transactional
    public View approve(Long conversionId, Long approverEmployeeId, String remarks) {
        Map<String, Object> c = lockPending(conversionId, approverEmployeeId);
        Long originalId = ((Number) c.get("original_application_id")).longValue();
        Employee approver = employee(approverEmployeeId);
        Map<String, Object> details = readMap(c.get("category_details"));
        Map<String, Long> evidence = readLongMap(c.get("evidence"));
        LeaveApplicationService.ConversionOutcome outcome = leaveService.convertSanctioned(originalId, ((Number) c.get("target_leave_type_id")).longValue(), details,
                (String) c.get("reason"), approver, evidence);
        LeaveApplication converted = outcome.converted();
        jdbc.update("UPDATE leave_conversion_requests SET status = 'APPROVED', decided_by = ?, decided_at = now(), decision_remarks = ?, new_application_id = ?, original_reversal_ledger_entry_id = ?, "
                + "new_debit_ledger_entry_id = ?, accounting_note = ? WHERE id = ? AND status = 'PENDING'", approverEmployeeId, remarks, converted.getId(), outcome.reversalLedgerEntryId(), outcome.newDebitLedgerEntryId(), outcome.accountingNote(), conversionId);
        LeaveApplication original = applications.findById(originalId).orElseThrow();
        String from = original.getPayConsequence(), to = converted.getPayConsequence();
        if (from == null ? to != null : !from.equals(to)) {
            jdbc.update("INSERT INTO leave_payroll_adjustment_requirements (conversion_id, employee_id, from_application_id, to_application_id, start_date, end_date, days, from_pay_consequence, to_pay_consequence) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    conversionId, original.getEmployee().getId(), originalId, converted.getId(), java.sql.Date.valueOf(original.getStartDate()), java.sql.Date.valueOf(original.getEndDate()), converted.getTotalDays(), from, to);
        }
        return view(conversionId);
    }

    @Transactional
    public View reject(Long conversionId, Long approverEmployeeId, String remarks) {
        if (remarks == null || remarks.isBlank()) throw new BusinessRuleViolationException("REMARKS_REQUIRED: remarks are mandatory when a conversion is rejected");
        Map<String, Object> c = lockPending(conversionId, approverEmployeeId);
        jdbc.update("UPDATE leave_conversion_requests SET status = 'REJECTED', decided_by = ?, decided_at = now(), decision_remarks = ? WHERE id = ?", approverEmployeeId, remarks.trim(), conversionId);
        LeaveApplication original = applications.findById(((Number) c.get("original_application_id")).longValue()).orElseThrow();
        actions.save(new LeaveApplicationAction(original, employee(approverEmployeeId), LeaveActionType.CONVERSION_REJECTED, null, remarks.trim()));
        return view(conversionId);
    }

    @Transactional
    public View cancel(Long conversionId, Long callerEmployeeId) {
        Map<String, Object> c = jdbc.queryForList("SELECT * FROM leave_conversion_requests WHERE id = ? FOR UPDATE", conversionId).stream().findFirst()
                .orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_NOT_FOUND: no such conversion request"));
        if (((Number) c.get("requested_by")).longValue() != callerEmployeeId) throw new AccessDeniedException("Only the requester may withdraw the conversion request");
        if (!"PENDING".equals(c.get("status"))) throw new BusinessRuleViolationException("CONVERSION_NOT_PENDING: the request is already " + c.get("status"));
        jdbc.update("UPDATE leave_conversion_requests SET status = 'CANCELLED', decided_by = ?, decided_at = now() WHERE id = ?", callerEmployeeId, conversionId);
        LeaveApplication original = applications.findById(((Number) c.get("original_application_id")).longValue()).orElseThrow();
        actions.save(new LeaveApplicationAction(original, employee(callerEmployeeId), LeaveActionType.CONVERSION_CANCELLED, null, "Conversion request withdrawn"));
        return view(conversionId);
    }

    private Map<String, Object> lockPending(Long conversionId, Long approverEmployeeId) {
        Map<String, Object> c = jdbc.queryForList("SELECT * FROM leave_conversion_requests WHERE id = ? FOR UPDATE", conversionId).stream().findFirst()
                .orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_NOT_FOUND: no such conversion request"));
        if (((Number) c.get("assigned_to_employee_id")).longValue() != approverEmployeeId) throw new AccessDeniedException("Only the original sanctioning authority may decide this conversion");
        if (((Number) c.get("employee_id")).longValue() == approverEmployeeId) throw new AccessDeniedException("SELF_DECISION_FORBIDDEN: the applicant cannot decide their own conversion");
        if (!"PENDING".equals(c.get("status"))) throw new BusinessRuleViolationException("CONVERSION_NOT_PENDING: the request is already " + c.get("status"));
        return c;
    }

    // ---- reads ------------------------------------------------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<View> mine(Long employeeId) { return query("c.employee_id = ?", employeeId); }

    @Transactional(readOnly = true)
    public List<View> awaiting(Long approverEmployeeId) { return query("c.assigned_to_employee_id = ? AND c.status = 'PENDING'", approverEmployeeId); }

    /** Readable by the applicant and by the assigned authority only. */
    @Transactional(readOnly = true)
    public View get(Long conversionId, Long callerEmployeeId) {
        View v = view(conversionId);
        Map<String, Object> c = jdbc.queryForMap("SELECT employee_id, assigned_to_employee_id FROM leave_conversion_requests WHERE id = ?", conversionId);
        long a = ((Number) c.get("employee_id")).longValue(), b = ((Number) c.get("assigned_to_employee_id")).longValue();
        if (callerEmployeeId == null || (callerEmployeeId != a && callerEmployeeId != b)) throw new AccessDeniedException("Not your conversion request");
        return v;
    }

    private View view(Long id) { return query("c.id = ?", id).stream().findFirst().orElseThrow(() -> new BusinessRuleViolationException("CONVERSION_NOT_FOUND: no such conversion request")); }

    private List<View> query(String where, Object arg) {
        return jdbc.query("SELECT c.id, c.original_application_id, ot.code AS original_code, tt.code AS target_code, tt.name AS target_name, c.status, c.reason, a.start_date, a.end_date, c.return_date, c.requested_at, "
                + "e.employee_code, e.first_name || ' ' || e.last_name AS employee_name, au.first_name || ' ' || au.last_name AS assigned_name, c.decided_at, c.decision_remarks, c.new_application_id, "
                + "EXISTS (SELECT 1 FROM leave_payroll_adjustment_requirements p WHERE p.conversion_id = c.id AND p.status = 'PAYROLL_INTEGRATION_PENDING') AS payroll_pending "
                + "FROM leave_conversion_requests c JOIN leave_applications a ON a.id = c.original_application_id JOIN leave_types ot ON ot.id = a.leave_type_id JOIN leave_types tt ON tt.id = c.target_leave_type_id "
                + "JOIN employees e ON e.id = c.employee_id JOIN employees au ON au.id = c.assigned_to_employee_id WHERE " + where + " ORDER BY c.id DESC",
                (rs, n) -> new View(rs.getLong("id"), rs.getLong("original_application_id"), rs.getString("original_code"), rs.getString("target_code"), rs.getString("target_name"), rs.getString("status"),
                        rs.getString("reason"), rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(), rs.getDate("return_date").toLocalDate(),
                        rs.getDate("return_date").toLocalDate().plusDays(WINDOW_DAYS), rs.getTimestamp("requested_at").toInstant(), rs.getString("employee_code"), rs.getString("employee_name"),
                        rs.getString("assigned_name"), rs.getTimestamp("decided_at") == null ? null : rs.getTimestamp("decided_at").toInstant(), rs.getString("decision_remarks"),
                        rs.getObject("new_application_id") == null ? null : rs.getLong("new_application_id"), rs.getBoolean("payroll_pending")), arg);
    }

    private static Map<String, Object> readMap(Object json) {
        try { return json == null ? null : JSON.readValue(String.valueOf(json), new TypeReference<Map<String, Object>>() { }); } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static Map<String, Long> readLongMap(Object json) {
        try { return json == null ? null : JSON.readValue(String.valueOf(json), new TypeReference<Map<String, Long>>() { }); } catch (Exception e) { throw new IllegalStateException(e); }
    }

}
