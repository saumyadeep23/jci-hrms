package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/** Immutable approved sanctioned-count interval; requests remain the audit trail. */
@Entity
@Table(name = "sanctioned_scale_group_as_of")
public class SanctionedScaleGroupAsOf {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "group_id", nullable = false)
    private SanctionedScaleGroup group;
    @Column(name = "effective_start_date", nullable = false)
    private LocalDate effectiveStartDate;
    @Column(name = "effective_end_date")
    private LocalDate effectiveEndDate;
    @Column(name = "sanctioned_count", nullable = false)
    private int sanctionedCount;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "source_request_id", nullable = false)
    private SanctionedScaleGroupRequest sourceRequest;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    protected SanctionedScaleGroupAsOf() { }
    public SanctionedScaleGroupAsOf(SanctionedScaleGroup group, LocalDate start, int count, SanctionedScaleGroupRequest request) {
        this.group = group; this.effectiveStartDate = start; this.sanctionedCount = count; this.sourceRequest = request;
    }
    public Long getId() { return id; }
    public SanctionedScaleGroup getGroup() { return group; }
    public LocalDate getEffectiveStartDate() { return effectiveStartDate; }
    public LocalDate getEffectiveEndDate() { return effectiveEndDate; }
    public int getSanctionedCount() { return sanctionedCount; }
    public SanctionedScaleGroupRequest getSourceRequest() { return sourceRequest; }
    public void setEffectiveEndDate(LocalDate date) { this.effectiveEndDate = date; }
}
