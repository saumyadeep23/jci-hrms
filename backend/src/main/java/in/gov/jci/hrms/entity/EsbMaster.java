package in.gov.jci.hrms.entity;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "esb_master")
public class EsbMaster {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "employee_id", nullable = false) private Employee employee;
    @Column(name = "service_book_number", nullable = false, unique = true, length = 40) private String serviceBookNumber;
    @Column(name = "numeric_sequence", nullable = false, unique = true) private Long numericSequence;
    @Column(name = "joining_year", nullable = false) private Integer joiningYear;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_by", nullable = false, length = 150) private String createdBy;
    @JsonFormat(pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_by", length = 150) private String updatedBy;
    @JsonFormat(pattern = "dd-MM-yyyy HH:mm:ss", timezone = "Asia/Kolkata") @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    protected EsbMaster() { }
    public EsbMaster(Employee employee, String number, long sequence, Integer joiningYear, String createdBy) { this.employee=employee; serviceBookNumber=number; numericSequence=sequence; this.joiningYear=joiningYear; this.createdBy=createdBy; createdAt=Instant.now(); updatedAt=createdAt; }
    public Long getId(){return id;} public Employee getEmployee(){return employee;} public String getServiceBookNumber(){return serviceBookNumber;} public Long getNumericSequence(){return numericSequence;} public Integer getJoiningYear(){return joiningYear;} public boolean isActive(){return active;} public Instant getCreatedAt(){return createdAt;} public Instant getUpdatedAt(){return updatedAt;}
}
