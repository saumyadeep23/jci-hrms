package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "office_attendance_concessions")
public class OfficeAttendanceConcession {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @Column(name = "attendance_date", nullable = false) private LocalDate attendanceDate;
 @Enumerated(EnumType.STRING) @Column(nullable = false) private OfficeAttendanceConcessionStatus status = OfficeAttendanceConcessionStatus.DRAFT;
 @Column(name = "full_day_relaxation", nullable = false) private boolean fullDayRelaxation;
 @Column(name = "revised_start_time") private LocalTime revisedStartTime;
 @Column(name = "revised_end_time") private LocalTime revisedEndTime;
 @Column(name = "late_grace_minutes", nullable = false) private int lateGraceMinutes;
 @Column(name = "early_departure_grace_minutes", nullable = false) private int earlyDepartureGraceMinutes;
 @Column(name = "evidence_reference", length = 300) private String evidenceReference;
 @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "supersedes_concession_id") private OfficeAttendanceConcession supersedes;
 @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "created_by_employee_id") private Employee createdBy;
 @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
 @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "approved_by_employee_id") private Employee approvedBy;
 @Column(name = "approved_at") private Instant approvedAt;
 protected OfficeAttendanceConcession() { }
 public OfficeAttendanceConcession(LocalDate date, boolean fullDay, LocalTime start, LocalTime end, int late, int early, String evidence, Employee creator, OfficeAttendanceConcession supersedes) { attendanceDate=date; fullDayRelaxation=fullDay; revisedStartTime=start; revisedEndTime=end; lateGraceMinutes=late; earlyDepartureGraceMinutes=early; evidenceReference=evidence; createdBy=creator; this.supersedes=supersedes; }
 public Long getId(){return id;} public LocalDate getAttendanceDate(){return attendanceDate;} public OfficeAttendanceConcessionStatus getStatus(){return status;} public boolean isFullDayRelaxation(){return fullDayRelaxation;} public LocalTime getRevisedStartTime(){return revisedStartTime;} public LocalTime getRevisedEndTime(){return revisedEndTime;} public int getLateGraceMinutes(){return lateGraceMinutes;} public int getEarlyDepartureGraceMinutes(){return earlyDepartureGraceMinutes;} public String getEvidenceReference(){return evidenceReference;} public OfficeAttendanceConcession getSupersedes(){return supersedes;} public Employee getCreatedBy(){return createdBy;} public Instant getCreatedAt(){return createdAt;} public Employee getApprovedBy(){return approvedBy;} public Instant getApprovedAt(){return approvedAt;}
 public void approve(Employee employee){ status=OfficeAttendanceConcessionStatus.APPROVED; approvedBy=employee; approvedAt=Instant.now(); }
}
