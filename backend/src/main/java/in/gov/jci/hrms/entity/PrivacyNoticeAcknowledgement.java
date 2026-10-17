package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** One server-issued, single-use upload authority following a displayed privacy notice. */
@Entity
@Table(name = "privacy_notice_acknowledgements")
public class PrivacyNoticeAcknowledgement {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "notice_id") private PrivacyNotice notice;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "actor_employee_id") private Employee actor;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "subject_employee_id") private Employee subject;
    @Column(name = "correlation_id", nullable = false, unique = true) private UUID correlationId;
    @Column(nullable = false, length = 20) private String source;
    @Column(name = "displayed_at", nullable = false) private Instant displayedAt;
    @Column(name = "acknowledged_at", nullable = false) private Instant acknowledgedAt;
    @Column(name = "consumed_at") private Instant consumedAt;
    protected PrivacyNoticeAcknowledgement() { }
    public PrivacyNoticeAcknowledgement(PrivacyNotice notice, Employee actor, Employee subject, UUID correlationId, String source, Instant now) { this.notice=notice; this.actor=actor; this.subject=subject; this.correlationId=correlationId; this.source=source; this.displayedAt=now; this.acknowledgedAt=now; }
    public boolean matches(Long actorId, Long subjectId, String requestedSource, Instant now) { return consumedAt==null && actor.getId().equals(actorId) && subject.getId().equals(subjectId) && source.equals(requestedSource) && notice.isActive() && !notice.getEffectiveFrom().isAfter(now) && (notice.getEffectiveTo()==null || notice.getEffectiveTo().isAfter(now)); }
    public void consume(Instant now) { if (consumedAt != null) throw new IllegalStateException("already consumed"); consumedAt=now; }
    public UUID getCorrelationId() { return correlationId; } public PrivacyNotice getNotice() { return notice; }
}
