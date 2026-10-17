package in.gov.jci.hrms.entity;
import jakarta.persistence.*;
/** Ranked candidate row of an R&P panel; it does not allocate a seat. */
@Entity @Table(name="rp_case_panel_entries") public class RpPanelEntry {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="panel_id",nullable=false) private RpPanelResult panel;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="employee_id",nullable=false) private Employee employee;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="target_post_id") private PostMaster targetPost;
 @Column(name="rank_no",nullable=false) private int rankNo; @Column(name="recommendation_status",nullable=false) private String recommendationStatus="RECOMMENDED";
 protected RpPanelEntry(){}
 public RpPanelEntry(RpPanelResult p, Employee e, PostMaster targetPost, int rank, boolean reserve){panel=p;employee=e;this.targetPost=targetPost;rankNo=rank;recommendationStatus=reserve?"RESERVE":"RECOMMENDED";}
 public Long getId(){return id;} public RpPanelResult getPanel(){return panel;} public Long getEmployeeId(){return employee.getId();} public PostMaster getTargetPost(){return targetPost;} public int getRankNo(){return rankNo;} public String getRecommendationStatus(){return recommendationStatus;}
}
