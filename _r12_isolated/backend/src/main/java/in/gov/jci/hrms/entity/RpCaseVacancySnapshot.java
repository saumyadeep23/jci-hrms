package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.Map;

/** Immutable evidence of a vacant active seat at a case's IST cut-off. */
@Entity
@Table(name = "rp_case_vacancy_snapshot", uniqueConstraints = @UniqueConstraint(columnNames = {"case_id", "post_id"}))
public class RpCaseVacancySnapshot {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "case_id", nullable = false) private RpCase caseRecord;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "post_id", nullable = false) private PostMaster post;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "sanctioned_group_id") private SanctionedScaleGroup group;
    @Enumerated(EnumType.STRING) @Column(name = "vacancy_status", nullable = false) private VacancyStatus vacancyStatus;
    @Column(name = "snapshot_at", nullable = false) private Instant snapshotAt;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "snapshot_json", columnDefinition = "jsonb", nullable = false) private Map<String, Object> snapshotJson;
    protected RpCaseVacancySnapshot() { }
    public RpCaseVacancySnapshot(RpCase c, PostMaster p, SanctionedScaleGroup g, Instant at, Map<String,Object> facts) {
        caseRecord = c; post = p; group = g; vacancyStatus = p.getVacancyStatus(); snapshotAt = at; snapshotJson = facts;
    }
    public Long getId() { return id; }
    public RpCase getCaseRecord() { return caseRecord; }
    public PostMaster getPost() { return post; }
    public SanctionedScaleGroup getGroup() { return group; }
    public Map<String, Object> getSnapshotJson() { return snapshotJson; }
}
