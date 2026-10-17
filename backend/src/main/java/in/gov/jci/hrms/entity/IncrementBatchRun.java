package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity @Table(name = "increment_batch_runs")
public class IncrementBatchRun {
 @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
 @Column(name="order_number",nullable=false) private String orderNumber;
 @Column(name="order_date",nullable=false) private LocalDate orderDate;
 @Column(name="selected_count",nullable=false) private int selectedCount;
 @Column(nullable=false) private String status;
 @Column(name="processed_count") private Integer processedCount;
 @Column(name="skipped_count") private Integer skippedCount;
 @Column(name="error_detail") private String errorDetail;
 @Column(name="started_at",nullable=false) private Instant startedAt=Instant.now();
 @Column(name="completed_at") private Instant completedAt;
 protected IncrementBatchRun() {}
 public IncrementBatchRun(String orderNumber, LocalDate orderDate, int selectedCount) { this.orderNumber=orderNumber; this.orderDate=orderDate; this.selectedCount=selectedCount; this.status="STARTED"; }
 public Long getId(){return id;}
 public void complete(int processed,int skipped){status="COMPLETED";processedCount=processed;skippedCount=skipped;completedAt=Instant.now();}
 public void fail(Exception e){status="FAILED";errorDetail=e.getClass().getSimpleName()+": "+e.getMessage();completedAt=Instant.now();}
}
