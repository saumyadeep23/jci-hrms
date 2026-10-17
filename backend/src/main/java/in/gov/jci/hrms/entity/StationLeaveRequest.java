package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "station_leave_requests")
@SQLRestriction("deleted_at IS NULL")
@EntityListeners(in.gov.jci.hrms.audit.AuditableEntityListener.class)
public class StationLeaveRequest implements in.gov.jci.hrms.audit.Auditable {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_leave_application_id", unique = true)
    private LeaveApplication linkedLeaveApplication;

    @Column(name = "departure_at", nullable = false)
    private Instant departureAt;
    @Column(name = "return_at", nullable = false)
    private Instant returnAt;
    @Column(name = "outstation_address", nullable = false, length = 500)
    private String outstationAddress;
    @Column(name = "contact_details", nullable = false, length = 100)
    private String contactDetails;
    @Column(name = "purpose", nullable = false, length = 1000)
    private String purpose;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private StationLeaveStatus status = StationLeaveStatus.DRAFT;

    @Column(name = "deemed_granted", nullable = false)
    private boolean deemedGranted;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by_employee_id")
    private Employee decidedByEmployee;
    @Column(name = "decision_remarks", length = 1000)
    private String decisionRemarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reporting_authority_id")
    private Employee reportingAuthority;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "current_assigned_to")
    private Employee currentAssignedTo;

    @Column(name = "return_confirmed_at")
    private Instant returnConfirmedAt;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "return_confirmed_by_employee_id")
    private Employee returnConfirmedByEmployee;
    @Column(name = "return_confirmation_remarks", length = 1000)
    private String returnConfirmationRemarks;

    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected StationLeaveRequest() { }

    public StationLeaveRequest(Employee employee, Instant departureAt, Instant returnAt,
            String outstationAddress, String contactDetails, String purpose) {
        this.employee = employee;
        this.departureAt = departureAt;
        this.returnAt = returnAt;
        this.outstationAddress = outstationAddress;
        this.contactDetails = contactDetails;
        this.purpose = purpose;
    }

    public Long getId() { return id; }
    public Employee getEmployee() { return employee; }
    public LeaveApplication getLinkedLeaveApplication() { return linkedLeaveApplication; }
    public void setLinkedLeaveApplication(LeaveApplication value) { linkedLeaveApplication = value; }
    public Instant getDepartureAt() { return departureAt; }
    public Instant getReturnAt() { return returnAt; }
    public String getOutstationAddress() { return outstationAddress; }
    public String getContactDetails() { return contactDetails; }
    public String getPurpose() { return purpose; }
    public StationLeaveStatus getStatus() { return status; }
    public void setStatus(StationLeaveStatus value) { status = value; }
    public boolean isDeemedGranted() { return deemedGranted; }
    public void setDeemedGranted(boolean value) { deemedGranted = value; }
    public Employee getDecidedByEmployee() { return decidedByEmployee; }
    public void setDecidedByEmployee(Employee value) { decidedByEmployee = value; }
    public String getDecisionRemarks() { return decisionRemarks; }
    public void setDecisionRemarks(String value) { decisionRemarks = value; }
    public Employee getReportingAuthority() { return reportingAuthority; }
    public void setReportingAuthority(Employee value) { reportingAuthority = value; }
    public Employee getCurrentAssignedTo() { return currentAssignedTo; }
    public void setCurrentAssignedTo(Employee value) { currentAssignedTo = value; }
    public Instant getReturnConfirmedAt() { return returnConfirmedAt; }
    public void setReturnConfirmedAt(Instant value) { returnConfirmedAt = value; }
    public Employee getReturnConfirmedByEmployee() { return returnConfirmedByEmployee; }
    public void setReturnConfirmedByEmployee(Employee value) { returnConfirmedByEmployee = value; }
    public String getReturnConfirmationRemarks() { return returnConfirmationRemarks; }
    public void setReturnConfirmationRemarks(String value) { returnConfirmationRemarks = value; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    @Override public String auditEntityName() { return "StationLeaveRequest"; }
    @Override public Long auditEntityId() { return id; }
    @Override public java.util.Map<String, Object> auditSnapshot() {
        java.util.Map<String, Object> value = new java.util.LinkedHashMap<>();
        value.put("employeeId", employee != null ? employee.getId() : null);
        value.put("linkedLeaveApplicationId", linkedLeaveApplication != null ? linkedLeaveApplication.getId() : null);
        value.put("departureAt", departureAt); value.put("returnAt", returnAt);
        value.put("status", status); value.put("deemedGranted", deemedGranted);
        value.put("reportingAuthorityId", reportingAuthority != null ? reportingAuthority.getId() : null);
        value.put("currentAssignedToId", currentAssignedTo != null ? currentAssignedTo.getId() : null);
        value.put("decidedByEmployeeId", decidedByEmployee != null ? decidedByEmployee.getId() : null);
        value.put("returnConfirmedAt", returnConfirmedAt);
        value.put("returnConfirmedByEmployeeId", returnConfirmedByEmployee != null ? returnConfirmedByEmployee.getId() : null);
        return value;
    }
}
