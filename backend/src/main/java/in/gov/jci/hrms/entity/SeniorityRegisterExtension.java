package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "seniority_register_extensions")
public class SeniorityRegisterExtension {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "register_id", nullable = false) private Long registerId;
    @Column(name = "old_deadline", nullable = false) private Instant oldDeadline;
    @Column(name = "new_deadline", nullable = false) private Instant newDeadline;
    @Column(name = "authorized_by", nullable = false, length = 100) private String authorizedBy;
    @Column(name = "authorized_by_role", nullable = false, length = 80) private String authorizedByRole;
    @Column(name = "authorized_at", nullable = false) private Instant authorizedAt = Instant.now();
    @Column(name = "reason", nullable = false, columnDefinition = "TEXT") private String reason;
    @Column(name = "order_reference", length = 300) private String orderReference;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt = Instant.now();

    protected SeniorityRegisterExtension() {}

    public SeniorityRegisterExtension(Long registerId, Instant oldDeadline, Instant newDeadline,
                                       String actor, String role, String reason, String orderReference) {
        this.registerId = registerId; this.oldDeadline = oldDeadline; this.newDeadline = newDeadline;
        this.authorizedBy = actor; this.authorizedByRole = role;
        this.reason = reason; this.orderReference = orderReference;
    }

    public Long getId() { return id; }
    public Long getRegisterId() { return registerId; }
    public Instant getOldDeadline() { return oldDeadline; }
    public Instant getNewDeadline() { return newDeadline; }
    public String getAuthorizedBy() { return authorizedBy; }
    public String getAuthorizedByRole() { return authorizedByRole; }
    public Instant getAuthorizedAt() { return authorizedAt; }
    public String getReason() { return reason; }
}
