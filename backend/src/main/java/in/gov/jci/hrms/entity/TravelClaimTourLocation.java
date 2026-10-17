package in.gov.jci.hrms.entity;

import jakarta.persistence.*;
import java.time.*;

@Entity @Table(name = "travel_claim_tour_locations")
public class TravelClaimTourLocation {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="claim_id",nullable=false) private TravelClaim claim;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="city_id",nullable=false) private CityCategory city;
 @Column(name="sequence_no",nullable=false) private Integer sequenceNo;
 @Column(name="arrival_date_time",nullable=false) private LocalDateTime arrivalDateTime;
 @Column(nullable=false) private boolean active=true;
 @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt=Instant.now();
 @Column(name="updated_at",nullable=false) private Instant updatedAt=Instant.now();
 @Version @Column(nullable=false) private Long version=0L;
 public Long getId(){return id;} public TravelClaim getClaim(){return claim;} public void setClaim(TravelClaim v){claim=v;}
 public CityCategory getCity(){return city;} public void setCity(CityCategory v){city=v;} public Integer getSequenceNo(){return sequenceNo;} public void setSequenceNo(Integer v){sequenceNo=v;}
 public LocalDateTime getArrivalDateTime(){return arrivalDateTime;} public void setArrivalDateTime(LocalDateTime v){arrivalDateTime=v;} public boolean isActive(){return active;} public void setActive(boolean v){active=v;} public void setUpdatedAt(Instant v){updatedAt=v;}
}
