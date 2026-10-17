package in.gov.jci.hrms.entity;

import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Approved sanctioned scale group — the HR-policy concept of an organisation's
 * approved (sanctioned) seat count for a cadre/scope spanning one or more grade scales.
 *
 * <p>Individual PostMaster seats are NOT linked here until Release 5.  This entity
 * only records the approved capacity and grade-scale membership.  No authoritative
 * vacancy count is computed in this release.
 */
@Entity
@Table(name = "sanctioned_scale_groups")
@SQLRestriction("deleted_at IS NULL")
public class SanctionedScaleGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_code", nullable = false, unique = true, length = 30)
    private String groupCode;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(name = "cadre", nullable = false, length = 20)
    private Cadre cadre;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ro_id")
    private RegionalOffice regionalOffice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dpc_id")
    private DepartmentalPurchaseCentre dpc;

    @Column(name = "sanctioned_number", nullable = false)
    private int sanctionedNumber;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "source_reference", nullable = false, length = 200)
    private String sourceReference;

    @Column(name = "remarks", columnDefinition = "TEXT")
    private String remarks;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private SanctionedGroupStatus status = SanctionedGroupStatus.ACTIVE;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<SanctionedScaleGroupGradeScale> gradeScales = new ArrayList<>();

    @OneToMany(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<SanctionedScaleGroupAllowedCombination> allowedCombinations = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected SanctionedScaleGroup() {}

    public SanctionedScaleGroup(String groupCode, String title, Cadre cadre,
                                  Department department, RegionalOffice regionalOffice,
                                  DepartmentalPurchaseCentre dpc,
                                  int sanctionedNumber, LocalDate effectiveFrom,
                                  String sourceReference, String remarks) {
        this.groupCode = groupCode;
        this.title = title;
        this.cadre = cadre;
        this.department = department;
        this.regionalOffice = regionalOffice;
        this.dpc = dpc;
        this.sanctionedNumber = sanctionedNumber;
        this.effectiveFrom = effectiveFrom;
        this.sourceReference = sourceReference;
        this.remarks = remarks;
    }

    public Long getId() { return id; }
    public String getGroupCode() { return groupCode; }
    public String getTitle() { return title; }
    public Cadre getCadre() { return cadre; }
    public Department getDepartment() { return department; }
    public RegionalOffice getRegionalOffice() { return regionalOffice; }
    public DepartmentalPurchaseCentre getDpc() { return dpc; }
    public int getSanctionedNumber() { return sanctionedNumber; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public String getSourceReference() { return sourceReference; }
    public String getRemarks() { return remarks; }
    public SanctionedGroupStatus getStatus() { return status; }
    public Long getVersion() { return version; }
    public List<SanctionedScaleGroupGradeScale> getGradeScales() { return gradeScales; }
    public List<SanctionedScaleGroupAllowedCombination> getAllowedCombinations() { return allowedCombinations; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setTitle(String title) { this.title = title; }
    public void setSanctionedNumber(int sanctionedNumber) { this.sanctionedNumber = sanctionedNumber; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
    public void setSourceReference(String sourceReference) { this.sourceReference = sourceReference; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
    public void setStatus(SanctionedGroupStatus status) { this.status = status; }
    public void setDepartment(Department department) { this.department = department; }
    public void setRegionalOffice(RegionalOffice regionalOffice) { this.regionalOffice = regionalOffice; }
    public void setDpc(DepartmentalPurchaseCentre dpc) { this.dpc = dpc; }
}
