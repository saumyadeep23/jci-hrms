package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "seniority_version_entries")
public class SeniorityVersionEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "version_id", nullable = false) private SeniorityRegisterVersion version;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Column(name = "seniority_rank", nullable = false) private int seniorityRank;
    @Column(name = "appointment_type", nullable = false, length = 30) private String appointmentType;
    @Column(name = "regular_appointment_date", nullable = false) private LocalDate regularAppointmentDate;
    @Column(name = "selection_order_reference", length = 300) private String selectionOrderReference;
    @Column(name = "select_list_reference", length = 300) private String selectListReference;
    @Column(name = "feeder_seniority_rank") private Integer feederSeniorityRank;
    @Column(name = "eligibility_status", nullable = false, length = 20) private String eligibilityStatus = "ELIGIBLE";
    @Column(name = "exclusion_reason", length = 200) private String exclusionReason;
    @Column(name = "remarks", columnDefinition = "TEXT") private String remarks;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "snapshot_json", nullable = false, columnDefinition = "jsonb") private String snapshotJson = "{}";
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected SeniorityVersionEntry() {}

    public SeniorityVersionEntry(SeniorityRegisterVersion version, Employee employee, int rank,
                                  String appointmentType, LocalDate regularAppointmentDate,
                                  String selectionOrderRef, String selectListRef, Integer feederRank,
                                  String eligibilityStatus, String exclusionReason, String remarks, String snapshotJson) {
        this.version = version; this.employee = employee; this.seniorityRank = rank;
        this.appointmentType = appointmentType; this.regularAppointmentDate = regularAppointmentDate;
        this.selectionOrderReference = selectionOrderRef; this.selectListReference = selectListRef;
        this.feederSeniorityRank = feederRank; this.eligibilityStatus = eligibilityStatus;
        this.exclusionReason = exclusionReason; this.remarks = remarks;
        if (snapshotJson != null) this.snapshotJson = snapshotJson;
    }

    public Long getId() { return id; }
    public SeniorityRegisterVersion getVersion() { return version; }
    public Employee getEmployee() { return employee; }
    public int getSeniorityRank() { return seniorityRank; }
    public String getAppointmentType() { return appointmentType; }
    public LocalDate getRegularAppointmentDate() { return regularAppointmentDate; }
    public String getSelectionOrderReference() { return selectionOrderReference; }
    public String getSelectListReference() { return selectListReference; }
    public Integer getFeederSeniorityRank() { return feederSeniorityRank; }
    public String getEligibilityStatus() { return eligibilityStatus; }
    public String getExclusionReason() { return exclusionReason; }
    public String getRemarks() { return remarks; }
    public Instant getCreatedAt() { return createdAt; }
    // For corrected final entries: update eligibility/rank/dates from representation decision
    public void applyCorrection(int newRank, LocalDate newDate, String newSelRef, String newSlRef, String newEligibility, String newExclusionReason) {
        this.seniorityRank = newRank; this.regularAppointmentDate = newDate;
        this.selectionOrderReference = newSelRef; this.selectListReference = newSlRef;
        this.eligibilityStatus = newEligibility; this.exclusionReason = newExclusionReason;
    }
}
