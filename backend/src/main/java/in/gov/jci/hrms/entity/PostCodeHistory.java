package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Permanent ledger of every business or legacy code ever associated with a post.
 * One BUSINESS row per post may be is_current=true at any moment; closing the
 * prior current row is part of the approval transaction that sets a new code.
 */
@Entity
@Table(name = "post_code_history")
public class PostCodeHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private PostMaster post;

    @Column(name = "code_type", nullable = false, length = 20)
    private String codeType;

    @Column(name = "code_value", nullable = false, length = 50)
    private String codeValue;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    /** Legacy ledger date retained by established POST-01 databases. */
    @Column(name = "valid_from")
    private LocalDate validFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "is_current", nullable = false)
    private boolean current;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PostCodeHistory() {
    }

    public PostCodeHistory(PostMaster post, String codeType, String codeValue,
                           LocalDate effectiveFrom, boolean current) {
        this.post = post;
        this.codeType = codeType;
        this.codeValue = codeValue;
        this.effectiveFrom = effectiveFrom;
        this.validFrom = effectiveFrom;
        this.current = current;
    }

    public Long getId() { return id; }
    public PostMaster getPost() { return post; }
    public String getCodeType() { return codeType; }
    public String getCodeValue() { return codeValue; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveTo() { return effectiveTo; }
    public void setEffectiveTo(LocalDate effectiveTo) { this.effectiveTo = effectiveTo; }
    public boolean isCurrent() { return current; }
    public void setCurrent(boolean current) { this.current = current; }
    public Instant getCreatedAt() { return createdAt; }
}
