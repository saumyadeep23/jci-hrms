package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
import java.time.LocalDate;
@Entity @Table(name="retention_policies") public class RetentionPolicy {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false,unique=true) private String code; @Column(nullable=false) private String name;
 @Enumerated(EnumType.STRING) @Column(name="retention_mode",nullable=false) private RetentionMode retentionMode;
 private Integer retentionPeriod; @Enumerated(EnumType.STRING) private RetentionUnit retentionUnit; @Enumerated(EnumType.STRING) private RetentionBasis retentionBasis;
 @Column(nullable=false) private boolean active=true; private LocalDate effectiveFrom; private LocalDate effectiveTo; private String description; @Version private Long version;
 protected RetentionPolicy(){} public RetentionPolicy(String code,String name,RetentionMode mode,Integer period,RetentionUnit unit,RetentionBasis basis,LocalDate from,String description){this.code=code;this.name=name;this.retentionMode=mode;this.retentionPeriod=period;this.retentionUnit=unit;this.retentionBasis=basis;this.effectiveFrom=from;this.description=description;}
 public Long getId(){return id;} public String getCode(){return code;} public String getName(){return name;} public RetentionMode getRetentionMode(){return retentionMode;} public Integer getRetentionPeriod(){return retentionPeriod;} public RetentionUnit getRetentionUnit(){return retentionUnit;} public RetentionBasis getRetentionBasis(){return retentionBasis;} public boolean isActive(){return active;} public LocalDate getEffectiveFrom(){return effectiveFrom;} public LocalDate getEffectiveTo(){return effectiveTo;} public String getDescription(){return description;} public Long getVersion(){return version;} public void setActive(boolean v){active=v;}
 public void configure(String name,RetentionMode mode,Integer period,RetentionUnit unit,RetentionBasis basis,LocalDate from,LocalDate to,String description){this.name=name;retentionMode=mode;retentionPeriod=period;retentionUnit=unit;retentionBasis=basis;effectiveFrom=from;effectiveTo=to;this.description=description;}
}
