package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.PostGradeScaleOption;
import in.gov.jci.hrms.dto.PostMasterDataOption;
import in.gov.jci.hrms.dto.SanctionedStrengthDesignationOption;
import in.gov.jci.hrms.entity.DepartmentalPurchaseCentre;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.repository.DepartmentRepository;
import in.gov.jci.hrms.repository.DepartmentalPurchaseCentreRepository;
import in.gov.jci.hrms.repository.DesignationRepository;
import in.gov.jci.hrms.repository.GradeScaleMasterRepository;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * AG-01: the master-data choices a Post Management maker needs to submit a post request (department, designation,
 * grade, regional office, DPC), served under Post Management permission instead of the master-data administration
 * roles. Read-only, minimal fields, and never a write path - the master-data controllers stay HR_ADMIN-only.
 *
 * <p>Regional offices, DPCs and grade scales are offered only while active. Departments and designations have no
 * separate active flag (soft-deleted rows are already excluded by their entity restriction).
 */
@Service
@Transactional(readOnly = true)
public class PostManagementMasterLookupService {

    private final DepartmentRepository departmentRepository;
    private final DesignationRepository designationRepository;
    private final GradeScaleMasterRepository gradeScaleMasterRepository;
    private final RegionalOfficeRepository regionalOfficeRepository;
    private final DepartmentalPurchaseCentreRepository dpcRepository;

    public PostManagementMasterLookupService(DepartmentRepository departmentRepository,
                                             DesignationRepository designationRepository,
                                             GradeScaleMasterRepository gradeScaleMasterRepository,
                                             RegionalOfficeRepository regionalOfficeRepository,
                                             DepartmentalPurchaseCentreRepository dpcRepository) {
        this.departmentRepository = departmentRepository;
        this.designationRepository = designationRepository;
        this.gradeScaleMasterRepository = gradeScaleMasterRepository;
        this.regionalOfficeRepository = regionalOfficeRepository;
        this.dpcRepository = dpcRepository;
    }

    public List<PostMasterDataOption> departments() {
        return departmentRepository.findAll(Sort.by("name")).stream()
                .map(d -> new PostMasterDataOption(d.getId(), d.getName()))
                .toList();
    }

    public List<PostMasterDataOption> designations() {
        return designationRepository.findAll(Sort.by("title")).stream()
                .map(d -> new PostMasterDataOption(d.getId(), d.getTitle()))
                .toList();
    }

    /** Includes the owning grade scale and department so a sanctioned-strength request cannot offer unrelated designations. */
    public List<SanctionedStrengthDesignationOption> sanctionedStrengthDesignations() {
        return designationRepository.findAll(Sort.by("title")).stream()
                .map(d -> new SanctionedStrengthDesignationOption(
                        d.getId(), d.getTitle(),
                        d.getGradeScale() != null ? d.getGradeScale().getId() : null,
                        d.getDepartment() != null ? d.getDepartment().getId() : null))
                .toList();
    }

    public List<PostGradeScaleOption> gradeScales() {
        return gradeScaleMasterRepository.findAllByOrderByHierarchyLevelAsc().stream()
                .filter(g -> g.isActive())
                .map(g -> new PostGradeScaleOption(g.getScaleCode(), g.getScaleCode() + " — " + g.idaScaleLabel()))
                .toList();
    }

    public List<PostMasterDataOption> regionalOffices() {
        return regionalOfficeRepository.findAll(Sort.by("name")).stream()
                .filter(RegionalOffice::isActive)
                .map(o -> new PostMasterDataOption(o.getId(), o.getName()))
                .toList();
    }

    public List<PostMasterDataOption> dpcs() {
        return dpcRepository.findAll(Sort.by("name")).stream()
                .filter(DepartmentalPurchaseCentre::isActive)
                .map(d -> new PostMasterDataOption(d.getId(), d.getName()))
                .toList();
    }
}
