package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "sanctioned_scale_group_allowed_combinations")
public class SanctionedScaleGroupAllowedCombination {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private SanctionedScaleGroup group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "designation_id", nullable = false)
    private Designation designation;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grade_scale_id", nullable = false)
    private GradeScaleMaster gradeScale;

    protected SanctionedScaleGroupAllowedCombination() {}

    public SanctionedScaleGroupAllowedCombination(SanctionedScaleGroup group,
                                                    Designation designation,
                                                    GradeScaleMaster gradeScale) {
        this.group = group;
        this.designation = designation;
        this.gradeScale = gradeScale;
    }

    public Long getId() { return id; }
    public SanctionedScaleGroup getGroup() { return group; }
    public Designation getDesignation() { return designation; }
    public GradeScaleMaster getGradeScale() { return gradeScale; }
}
