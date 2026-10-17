package in.gov.jci.hrms.dto;

import java.time.Instant;

/** One entry in the read-only LTC audit timeline for a specific application. */
public class LtcAuditEntry {

    /** Ordering timestamp for chronological display. */
    private Instant eventAt;

    /** Source system: APPLICATION_ACTION, SANCTION, WITHDRAWAL, SERVICE_BOOK_HANDOFF, TADA_HANDOFF. */
    private String source;

    /** Action or event type (e.g., SUBMIT, SANCTION, WITHDRAW_REQUEST, DONE, FAILED). */
    private String eventType;

    /** Employee code of the actor (null for system events). */
    private String actorEmployeeCode;

    /** Human-readable description of what happened. */
    private String description;

    /** Supplementary details (remarks, reason, failure message, etc.). */
    private String details;

    /** Reference ID from the source table (action_id, sanction_id, withdrawal_id, handoff_id). */
    private Long sourceId;

    public LtcAuditEntry() {}

    public LtcAuditEntry(Instant eventAt, String source, String eventType,
                         String actorEmployeeCode, String description, String details, Long sourceId) {
        this.eventAt = eventAt;
        this.source = source;
        this.eventType = eventType;
        this.actorEmployeeCode = actorEmployeeCode;
        this.description = description;
        this.details = details;
        this.sourceId = sourceId;
    }

    public Instant getEventAt() { return eventAt; }
    public void setEventAt(Instant eventAt) { this.eventAt = eventAt; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }

    public String getActorEmployeeCode() { return actorEmployeeCode; }
    public void setActorEmployeeCode(String actorEmployeeCode) { this.actorEmployeeCode = actorEmployeeCode; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }

    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
}
