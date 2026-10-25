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

/** One "Action required: Salary TDS preparation" recipient for one calculation attempt. Deduped both by recipient_user_id (UNIQUE(attempt_id, recipient_user_id)) and, at resolution time, by normalised email - two accounts sharing a mailbox still get exactly one row. Atomically claimed (PENDING -> CLAIMED) before an SMTP call, with capped exponential backoff via attemptCount/nextRetryAt. */
@Entity
@Table(name = "payroll_batch_calculation_attempt_recipients")
public class PayrollBatchCalculationAttemptRecipient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attempt_id", nullable = false)
    private PayrollBatchCalculationAttempt attempt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipient_user_id", nullable = false)
    private ApplicationUser recipient;

    @Column(name = "recipient_email_normalized", nullable = false, length = 255)
    private String recipientEmailNormalized;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollTdsNotificationRecipientStatus status = PayrollTdsNotificationRecipientStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "sent_at")
    private Instant sentAt;

    protected PayrollBatchCalculationAttemptRecipient() {
    }

    public PayrollBatchCalculationAttemptRecipient(PayrollBatchCalculationAttempt attempt, ApplicationUser recipient,
                                                     String recipientEmailNormalized) {
        this.attempt = attempt;
        this.recipient = recipient;
        this.recipientEmailNormalized = recipientEmailNormalized;
    }

    public Long getId() {
        return id;
    }

    public PayrollBatchCalculationAttempt getAttempt() {
        return attempt;
    }

    public ApplicationUser getRecipient() {
        return recipient;
    }

    public String getRecipientEmailNormalized() {
        return recipientEmailNormalized;
    }

    public PayrollTdsNotificationRecipientStatus getStatus() {
        return status;
    }

    public void setStatus(PayrollTdsNotificationRecipientStatus status) {
        this.status = status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(int attemptCount) {
        this.attemptCount = attemptCount;
    }

    public Instant getNextRetryAt() {
        return nextRetryAt;
    }

    public void setNextRetryAt(Instant nextRetryAt) {
        this.nextRetryAt = nextRetryAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }
}
