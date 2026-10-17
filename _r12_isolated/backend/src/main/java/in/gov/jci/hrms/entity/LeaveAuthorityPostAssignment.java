package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/** Effective-dated mapping from a semantic leave authority to a sanctioned PIMS post. */
@Entity
@Table(name = "leave_authority_post_assignments")
public class LeaveAuthorityPostAssignment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "authority_role_id", nullable = false)
    private FunctionalRoleMaster authorityRole;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "office_id")
    private RegionalOffice office;
    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;
    @Column(name = "effective_to")
    private LocalDate effectiveTo;
    @Column(name = "is_active", nullable = false)
    private boolean active;
    @Column(name = "source_reference", nullable = false)
    private String sourceReference;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LeaveAuthorityPostAssignment() { }
    public Long getId() { return id; }
    public FunctionalRoleMaster getAuthorityRole() { return authorityRole; }
    public PostMaster getPost() { return post; }
    public RegionalOffice getOffice() { return office; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public boolean isActive() { return active; }
    public String getSourceReference() { return sourceReference; }
}
