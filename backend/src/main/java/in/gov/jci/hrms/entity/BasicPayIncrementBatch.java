package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * One Annual Increment Batch run (Basic Pay Management module). The run itself and its
 * employee-wise items ({@link BasicPayIncrementBatchItem}) are written in the same
 * transaction as the regular_pay_fixations/employee_service_book rows they produce -
 * see BasicPayManagementService for why service_book_status/payroll_basic_status are
 * tracked columns rather than an async job queue.
 */
@Entity
@Table(name = "basic_pay_increment_batches")
public class BasicPayIncrementBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_number", nullable = false, length = 40)
    private String batchNumber;

    @Column(name = "increment_month", nullable = false)
    private int incrementMonth;

    @Column(name = "increment_year", nullable = false)
    private int incrementYear;

    @Column(name = "run_by_user_id")
    private Long runByUserId;

    @CreationTimestamp
    @Column(name = "run_at", nullable = false)
    private Instant runAt;

    @Column(name = "selected_count", nullable = false)
    private int selectedCount;

    @Column(name = "effected_count")
    private Integer effectedCount;

    @Column(name = "held_count")
    private Integer heldCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BasicPayBatchOperationStatus status = BasicPayBatchOperationStatus.PROCESSING;

    @Enumerated(EnumType.STRING)
    @Column(name = "service_book_status", nullable = false, length = 20)
    private BasicPayBatchOperationStatus serviceBookStatus = BasicPayBatchOperationStatus.WAITING;

    @Enumerated(EnumType.STRING)
    @Column(name = "payroll_basic_status", nullable = false, length = 20)
    private BasicPayBatchOperationStatus payrollBasicStatus = BasicPayBatchOperationStatus.WAITING;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_status", nullable = false, length = 20)
    private BasicPayBatchOperationStatus orderStatus = BasicPayBatchOperationStatus.WAITING;

    @Column(name = "order_reference", length = 100)
    private String orderReference;

    @Column(name = "order_generated_at")
    private Instant orderGeneratedAt;

    @Column(name = "error_detail")
    private String errorDetail;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected BasicPayIncrementBatch() {
    }

    /** batchNumber is a placeholder until {@link #renumber} assigns the final, id-derived business number after the first insert. */
    public BasicPayIncrementBatch(String batchNumber, int incrementMonth, int incrementYear, Long runByUserId, int selectedCount) {
        this.batchNumber = batchNumber;
        this.incrementMonth = incrementMonth;
        this.incrementYear = incrementYear;
        this.runByUserId = runByUserId;
        this.selectedCount = selectedCount;
    }

    /** Assigns the final, id-derived business batch number once the row has been inserted and its generated id is known. */
    public void renumber(String batchNumber) {
        this.batchNumber = batchNumber;
    }

    public Long getId() {
        return id;
    }

    public String getBatchNumber() {
        return batchNumber;
    }

    public int getIncrementMonth() {
        return incrementMonth;
    }

    public int getIncrementYear() {
        return incrementYear;
    }

    public Long getRunByUserId() {
        return runByUserId;
    }

    public Instant getRunAt() {
        return runAt;
    }

    public int getSelectedCount() {
        return selectedCount;
    }

    public Integer getEffectedCount() {
        return effectedCount;
    }

    public Integer getHeldCount() {
        return heldCount;
    }

    public BasicPayBatchOperationStatus getStatus() {
        return status;
    }

    public BasicPayBatchOperationStatus getServiceBookStatus() {
        return serviceBookStatus;
    }

    public BasicPayBatchOperationStatus getPayrollBasicStatus() {
        return payrollBasicStatus;
    }

    public BasicPayBatchOperationStatus getOrderStatus() {
        return orderStatus;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public Instant getOrderGeneratedAt() {
        return orderGeneratedAt;
    }

    public String getErrorDetail() {
        return errorDetail;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    /** Marks the two system-driven post-batch operations complete and the run itself successful. */
    public void complete(int effectedCount, int heldCount) {
        this.effectedCount = effectedCount;
        this.heldCount = heldCount;
        this.serviceBookStatus = BasicPayBatchOperationStatus.COMPLETED;
        this.payrollBasicStatus = BasicPayBatchOperationStatus.COMPLETED;
        this.status = BasicPayBatchOperationStatus.COMPLETED;
        this.completedAt = Instant.now();
    }

    public void fail(String errorDetail) {
        this.status = BasicPayBatchOperationStatus.FAILED;
        this.serviceBookStatus = BasicPayBatchOperationStatus.FAILED;
        this.payrollBasicStatus = BasicPayBatchOperationStatus.FAILED;
        this.errorDetail = errorDetail;
        this.completedAt = Instant.now();
    }

    /** Only callable once both post-batch operations completed - BasicPayManagementService enforces this before calling it. */
    public void generateOrder(String orderReference) {
        this.orderReference = orderReference;
        this.orderStatus = BasicPayBatchOperationStatus.COMPLETED;
        this.orderGeneratedAt = Instant.now();
    }
}
