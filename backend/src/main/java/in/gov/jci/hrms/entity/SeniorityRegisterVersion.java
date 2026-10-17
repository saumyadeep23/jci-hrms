package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "seniority_register_versions")
public class SeniorityRegisterVersion {
    @Id @GeneratedValue(strategy = GenerationType.UUID) private UUID id;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "register_id", nullable = false) private SeniorityRegister register;
    @Column(name = "version_type", nullable = false, length = 20) private String versionType;
    @Column(name = "version_number", nullable = false) private int versionNumber;
    @Column(name = "order_reference", length = 300) private String orderReference;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "predecessor_id") private SeniorityRegisterVersion predecessor;
    @Column(name = "published_by", nullable = false, length = 100) private String publishedBy;
    @Column(name = "published_by_role", nullable = false, length = 80) private String publishedByRole;
    @Column(name = "published_at", nullable = false) private Instant publishedAt = Instant.now();
    @Column(name = "snapshot_hash", length = 128) private String snapshotHash;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected SeniorityRegisterVersion() {}

    public SeniorityRegisterVersion(SeniorityRegister register, String versionType, int versionNumber,
                                    String publishedBy, String publishedByRole, String orderReference,
                                    SeniorityRegisterVersion predecessor) {
        this.register = register; this.versionType = versionType; this.versionNumber = versionNumber;
        this.publishedBy = publishedBy; this.publishedByRole = publishedByRole;
        this.orderReference = orderReference; this.predecessor = predecessor;
    }

    public UUID getId() { return id; }
    public SeniorityRegister getRegister() { return register; }
    public String getVersionType() { return versionType; }
    public int getVersionNumber() { return versionNumber; }
    public String getOrderReference() { return orderReference; }
    public SeniorityRegisterVersion getPredecessor() { return predecessor; }
    public String getPublishedBy() { return publishedBy; }
    public String getPublishedByRole() { return publishedByRole; }
    public Instant getPublishedAt() { return publishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setSnapshotHash(String h) { this.snapshotHash = h; }
}
