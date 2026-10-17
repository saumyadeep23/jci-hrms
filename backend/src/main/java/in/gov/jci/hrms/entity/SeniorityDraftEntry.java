package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "seniority_draft_entries")
public class SeniorityDraftEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "register_id", nullable = false) private SeniorityRegister register;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Column(name = "seniority_rank", nullable = false) private int seniorityRank;
    @Enumerated(EnumType.STRING) @Column(name = "appointment_type", nullable = false, length = 30) private SeniorityAppointmentType appointmentType;
    @Column(name = "regular_appointment_date", nullable = false) private LocalDate regularAppointmentDate;
    @Column(name = "selection_order_reference", length = 300) private String selectionOrderReference;
    @Column(name = "select_list_reference", length = 300) private String selectListReference;
    @Column(name = "feeder_seniority_rank") private Integer feederSeniorityRank;
    @Column(name = "eligibility_status", nullable = false, length = 20) private String eligibilityStatus = "ELIGIBLE";
    @Column(name = "exclusion_reason", length = 200) private String exclusionReason;
    @Column(name = "remarks", columnDefinition = "TEXT") private String remarks;
    @Column(name = "created_by", nullable = false, length = 100) private String createdBy;
    @Column(name = "updated_by", length = 100) private String updatedBy;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected SeniorityDraftEntry() {}

    public SeniorityDraftEntry(SeniorityRegister register, Employee employee, int seniorityRank,
                                SeniorityAppointmentType appointmentType, LocalDate regularAppointmentDate,
                                String selectionOrderReference, String selectListReference,
                                Integer feederSeniorityRank, String actor) {
        this.register = register; this.employee = employee; this.seniorityRank = seniorityRank;
        this.appointmentType = appointmentType; this.regularAppointmentDate = regularAppointmentDate;
        this.selectionOrderReference = selectionOrderReference; this.selectListReference = selectListReference;
        this.feederSeniorityRank = feederSeniorityRank; this.createdBy = actor;
        if (appointmentType == SeniorityAppointmentType.DIRECT_RECRUITMENT && (selectionOrderReference == null || selectionOrderReference.isBlank()))
            throw new IllegalArgumentException("selection_order_reference is required for DIRECT_RECRUITMENT");
        if (appointmentType == SeniorityAppointmentType.PROMOTION && (selectListReference == null || selectListReference.isBlank()))
            throw new IllegalArgumentException("select_list_reference is required for PROMOTION");
    }

    public void exclude(String reason, String actor) { eligibilityStatus = "EXCLUDED"; exclusionReason = reason; updatedBy = actor; }
    public void update(int rank, LocalDate date, String selRef, String slRef, Integer feederRank, String remarks, String actor) {
        this.seniorityRank = rank; this.regularAppointmentDate = date;
        this.selectionOrderReference = selRef; this.selectListReference = slRef;
        this.feederSeniorityRank = feederRank; this.remarks = remarks; this.updatedBy = actor;
    }

    public Long getId() { return id; }
    public SeniorityRegister getRegister() { return register; }
    public Employee getEmployee() { return employee; }
    public int getSeniorityRank() { return seniorityRank; }
    public SeniorityAppointmentType getAppointmentType() { return appointmentType; }
    public LocalDate getRegularAppointmentDate() { return regularAppointmentDate; }
    public String getSelectionOrderReference() { return selectionOrderReference; }
    public String getSelectListReference() { return selectListReference; }
    public Integer getFeederSeniorityRank() { return feederSeniorityRank; }
    public String getEligibilityStatus() { return eligibilityStatus; }
    public String getExclusionReason() { return exclusionReason; }
    public String getRemarks() { return remarks; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
