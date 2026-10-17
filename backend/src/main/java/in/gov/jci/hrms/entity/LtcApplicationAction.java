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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Immutable audit record of a single LTC workflow action.
 * INSERT-only: no updates after creation.
 */
@Entity
@Table(name = "ltc_application_actions")
public class LtcApplicationAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private LtcApplication application;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 30)
    private LtcApplicationActionType actionType;

    @Column(name = "actor_employee_id", nullable = false)
    private Long actorEmployeeId;

    @Column(name = "actor_employee_code", nullable = false, length = 20)
    private String actorEmployeeCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", nullable = false, length = 20)
    private LtcApplicationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private LtcApplicationStatus toStatus;

    @Column(name = "action_reason")
    private String actionReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "supplementary_data", columnDefinition = "JSONB")
    private String supplementaryData;

    @Column(name = "acted_at", nullable = false, updatable = false)
    private Instant actedAt = Instant.now();

    public LtcApplicationAction() {}

    // ---- Getters ----

    public Long getId() { return id; }

    public LtcApplication getApplication() { return application; }
    public void setApplication(LtcApplication application) { this.application = application; }

    public LtcApplicationActionType getActionType() { return actionType; }
    public void setActionType(LtcApplicationActionType actionType) { this.actionType = actionType; }

    public Long getActorEmployeeId() { return actorEmployeeId; }
    public void setActorEmployeeId(Long actorEmployeeId) { this.actorEmployeeId = actorEmployeeId; }

    public String getActorEmployeeCode() { return actorEmployeeCode; }
    public void setActorEmployeeCode(String actorEmployeeCode) { this.actorEmployeeCode = actorEmployeeCode; }

    public LtcApplicationStatus getFromStatus() { return fromStatus; }
    public void setFromStatus(LtcApplicationStatus fromStatus) { this.fromStatus = fromStatus; }

    public LtcApplicationStatus getToStatus() { return toStatus; }
    public void setToStatus(LtcApplicationStatus toStatus) { this.toStatus = toStatus; }

    public String getActionReason() { return actionReason; }
    public void setActionReason(String actionReason) { this.actionReason = actionReason; }

    public String getSupplementaryData() { return supplementaryData; }
    public void setSupplementaryData(String supplementaryData) { this.supplementaryData = supplementaryData; }

    public Instant getActedAt() { return actedAt; }
}
