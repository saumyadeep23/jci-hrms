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
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One employee's row within a {@link BasicPayIncrementBatch} - backs the batch history drill-down. */
@Entity
@Table(name = "basic_pay_increment_batch_items")
public class BasicPayIncrementBatchItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false)
    private BasicPayIncrementBatch batch;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(name = "increment_type", nullable = false, length = 10)
    private BasicPayIncrementType incrementType;

    @Column(name = "attendance_reference", length = 200)
    private String attendanceReference;

    @Column(name = "increment_due_date", nullable = false)
    private LocalDate incrementDueDate;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "current_basic_pay", nullable = false, precision = 12, scale = 2)
    private BigDecimal currentBasicPay;

    @Column(name = "increment_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal incrementAmount;

    @Column(name = "new_basic_pay", nullable = false, precision = 12, scale = 2)
    private BigDecimal newBasicPay;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "EFFECTED";

    @Column(name = "remarks", length = 500)
    private String remarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "regular_pay_fixation_id")
    private RegularPayFixation regularPayFixation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_book_entry_id")
    private EmployeeServiceBook serviceBookEntry;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected BasicPayIncrementBatchItem() {
    }

    public BasicPayIncrementBatchItem(BasicPayIncrementBatch batch, Employee employee, BasicPayIncrementType incrementType,
                                       String attendanceReference, LocalDate incrementDueDate, LocalDate effectiveDate,
                                       BigDecimal currentBasicPay, BigDecimal incrementAmount, BigDecimal newBasicPay) {
        this.batch = batch;
        this.employee = employee;
        this.incrementType = incrementType;
        this.attendanceReference = attendanceReference;
        this.incrementDueDate = incrementDueDate;
        this.effectiveDate = effectiveDate;
        this.currentBasicPay = currentBasicPay;
        this.incrementAmount = incrementAmount;
        this.newBasicPay = newBasicPay;
    }

    public Long getId() {
        return id;
    }

    public BasicPayIncrementBatch getBatch() {
        return batch;
    }

    public Employee getEmployee() {
        return employee;
    }

    public BasicPayIncrementType getIncrementType() {
        return incrementType;
    }

    public String getAttendanceReference() {
        return attendanceReference;
    }

    public LocalDate getIncrementDueDate() {
        return incrementDueDate;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public BigDecimal getCurrentBasicPay() {
        return currentBasicPay;
    }

    public BigDecimal getIncrementAmount() {
        return incrementAmount;
    }

    public BigDecimal getNewBasicPay() {
        return newBasicPay;
    }

    public String getStatus() {
        return status;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }

    public RegularPayFixation getRegularPayFixation() {
        return regularPayFixation;
    }

    public void setRegularPayFixation(RegularPayFixation regularPayFixation) {
        this.regularPayFixation = regularPayFixation;
    }

    public EmployeeServiceBook getServiceBookEntry() {
        return serviceBookEntry;
    }

    public void setServiceBookEntry(EmployeeServiceBook serviceBookEntry) {
        this.serviceBookEntry = serviceBookEntry;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
