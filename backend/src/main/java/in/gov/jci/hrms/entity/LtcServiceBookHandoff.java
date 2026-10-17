package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;

/**
 * LTC-8 Service Book handoff tracking.
 *
 * <p>One row per sanctioned LTC application. Created in the same transaction as the sanction.
 * The service book event is created immediately (DONE), making this an idempotency guard
 * against duplicate entries on retry.
 */
@Entity
@Table(name = "ltc_service_book_handoff")
public class LtcServiceBookHandoff {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sanction_id", nullable = false, unique = true)
    private LtcSanctionLedger sanction;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private LtcApplication application;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "employee_code", nullable = false, length = 20)
    private String employeeCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_book_event_id")
    private EmployeeServiceBook serviceBookEvent;

    @Enumerated(EnumType.STRING)
    @Column(name = "handoff_status", nullable = false, length = 20)
    private LtcHandoffStatus handoffStatus = LtcHandoffStatus.PENDING;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "ltc_event_date", nullable = false)
    private LocalDate ltcEventDate;

    @Column(name = "ltc_sanction_reference", nullable = false, length = 60)
    private String ltcSanctionReference;

    @Column(name = "ltc_type", nullable = false, length = 30)
    private String ltcType;

    @Column(name = "block_start_year")
    private Integer blockStartYear;

    @Column(name = "block_end_year")
    private Integer blockEndYear;

    @Column(name = "sub_block_start_year")
    private Integer subBlockStartYear;

    @Column(name = "sub_block_end_year")
    private Integer subBlockEndYear;

    @Column(name = "is_carry_forward", nullable = false)
    private boolean carryForward = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "last_attempted_at")
    private Instant lastAttemptedAt;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 120)
    private String idempotencyKey;

    public LtcServiceBookHandoff() {}

    public Long getId() { return id; }

    public LtcSanctionLedger getSanction() { return sanction; }
    public void setSanction(LtcSanctionLedger sanction) { this.sanction = sanction; }

    public LtcApplication getApplication() { return application; }
    public void setApplication(LtcApplication application) { this.application = application; }

    public Employee getEmployee() { return employee; }
    public void setEmployee(Employee employee) { this.employee = employee; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public EmployeeServiceBook getServiceBookEvent() { return serviceBookEvent; }
    public void setServiceBookEvent(EmployeeServiceBook serviceBookEvent) {
        this.serviceBookEvent = serviceBookEvent;
    }

    public LtcHandoffStatus getHandoffStatus() { return handoffStatus; }
    public void setHandoffStatus(LtcHandoffStatus handoffStatus) { this.handoffStatus = handoffStatus; }

    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }

    public LocalDate getLtcEventDate() { return ltcEventDate; }
    public void setLtcEventDate(LocalDate ltcEventDate) { this.ltcEventDate = ltcEventDate; }

    public String getLtcSanctionReference() { return ltcSanctionReference; }
    public void setLtcSanctionReference(String ltcSanctionReference) {
        this.ltcSanctionReference = ltcSanctionReference;
    }

    public String getLtcType() { return ltcType; }
    public void setLtcType(String ltcType) { this.ltcType = ltcType; }

    public Integer getBlockStartYear() { return blockStartYear; }
    public void setBlockStartYear(Integer blockStartYear) { this.blockStartYear = blockStartYear; }

    public Integer getBlockEndYear() { return blockEndYear; }
    public void setBlockEndYear(Integer blockEndYear) { this.blockEndYear = blockEndYear; }

    public Integer getSubBlockStartYear() { return subBlockStartYear; }
    public void setSubBlockStartYear(Integer subBlockStartYear) { this.subBlockStartYear = subBlockStartYear; }

    public Integer getSubBlockEndYear() { return subBlockEndYear; }
    public void setSubBlockEndYear(Integer subBlockEndYear) { this.subBlockEndYear = subBlockEndYear; }

    public boolean isCarryForward() { return carryForward; }
    public void setCarryForward(boolean carryForward) { this.carryForward = carryForward; }

    public Instant getCreatedAt() { return createdAt; }

    public Instant getLastAttemptedAt() { return lastAttemptedAt; }
    public void setLastAttemptedAt(Instant lastAttemptedAt) { this.lastAttemptedAt = lastAttemptedAt; }

    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
}
