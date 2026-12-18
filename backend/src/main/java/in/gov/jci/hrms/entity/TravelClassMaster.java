package in.gov.jci.hrms.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "travel_class_master")
public class TravelClassMaster {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "journey_mode") private String journeyMode;
    @Column(name = "travel_category") private String travelCategory;
    @Column(name = "class_code") private String classCode;
    @Column(name = "class_label") private String classLabel;
    @Column(name = "eligibility_rank") private Integer eligibilityRank;
    @Column(name = "display_order") private Integer displayOrder;
    @Column(name = "active") private boolean active;
    public Long getId() { return id; }
    public String getJourneyMode() { return journeyMode; }
    public String getTravelCategory() { return travelCategory; }
    public String getClassCode() { return classCode; }
    public String getClassLabel() { return classLabel; }
    public Integer getEligibilityRank() { return eligibilityRank; }
    public Integer getDisplayOrder() { return displayOrder; }
}
