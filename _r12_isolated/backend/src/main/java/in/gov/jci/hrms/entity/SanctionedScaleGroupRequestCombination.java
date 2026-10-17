package in.gov.jci.hrms.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * One permitted (designation, grade-scale) combination proposed within a sanctioned-strength request.
 */
@Entity
@Table(name = "sanctioned_scale_group_request_combinations")
public class SanctionedScaleGroupRequestCombination {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private SanctionedScaleGroupRequest request;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "designation_id", nullable = false)
    private Designation designation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grade_scale_id", nullable = false)
    private GradeScaleMaster gradeScale;

    protected SanctionedScaleGroupRequestCombination() {}

    public SanctionedScaleGroupRequestCombination(SanctionedScaleGroupRequest request,
                                                    Designation designation,
                                                    GradeScaleMaster gradeScale) {
        this.request = request;
        this.designation = designation;
        this.gradeScale = gradeScale;
    }

    public Long getId() { return id; }
    public SanctionedScaleGroupRequest getRequest() { return request; }
    public Designation getDesignation() { return designation; }
    public GradeScaleMaster getGradeScale() { return gradeScale; }
}
