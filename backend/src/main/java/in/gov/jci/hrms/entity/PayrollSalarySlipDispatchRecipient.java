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

/** One recipient row of a PayrollSalarySlipDispatchJob (V243) - tracks per-employee send status/error/retry for the Reports & Distribution tab's progress UI. */
@Entity
@Table(name = "payroll_salary_slip_dispatch_recipients")
public class PayrollSalarySlipDispatchRecipient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "job_id", nullable = false)
    private PayrollSalarySlipDispatchJob job;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "email_address", length = 255)
    private String emailAddress;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PayrollSalarySlipRecipientStatus status = PayrollSalarySlipRecipientStatus.PENDING;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "attachment_name", length = 255)
    private String attachmentName;

    protected PayrollSalarySlipDispatchRecipient() {
    }

    public PayrollSalarySlipDispatchRecipient(PayrollSalarySlipDispatchJob job, Employee employee, String emailAddress) {
        this.job = job;
        this.employee = employee;
        this.emailAddress = emailAddress;
    }

    public Long getId() {
        return id;
    }

    public PayrollSalarySlipDispatchJob getJob() {
        return job;
    }

    public Employee getEmployee() {
        return employee;
    }

    public String getEmailAddress() {
        return emailAddress;
    }

    public PayrollSalarySlipRecipientStatus getStatus() {
        return status;
    }

    public void setStatus(PayrollSalarySlipRecipientStatus status) {
        this.status = status;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public void setAttemptCount(int attemptCount) {
        this.attemptCount = attemptCount;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }

    public String getAttachmentName() {
        return attachmentName;
    }

    public void setAttachmentName(String attachmentName) {
        this.attachmentName = attachmentName;
    }
}
