package in.gov.jci.hrms.security;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.OfficeType;
import in.gov.jci.hrms.entity.RegionalOffice;
import in.gov.jci.hrms.repository.RegionalOfficeRepository;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * Single source of truth for "what office is this employee currently posted to, and what does that
 * office resolve to in the HO/RO/subordinate-office hierarchy" (V270). Shared by {@link RbacSecurity}
 * (every scope check) and {@code UserRoleAssignmentService} (assignment-time HO/REGION fitness
 * guard), so the two never silently diverge on what counts as a valid posting or a resolvable region.
 *
 * <p>Posting resolution: {@link Employee#getRegionalOffice()} directly, falling back to the
 * employee's {@link Employee#getDepartmentalPurchaseCentre()}'s own regional office when
 * {@code regionalOffice} is null - mirroring two independent, pre-existing precedents in this
 * codebase ({@code PayrollRegionalSummaryReportService.officeFor()} and
 * {@code ShiftResolutionService.resolveOfficeCategory()}), not inventing a new rule. An employee
 * with neither posting resolves to {@code null} (unresolvable - OFFICE/REGION/HO fail closed for
 * them; only ALL_JCI/SELF still work).
 *
 * <p>Region resolution: an RO row (OfficeType.REGIONAL_OFFICE) IS "the region" for grouping
 * purposes. A SUBORDINATE_OFFICE's region is its {@code parentRoId} row. HEAD_OFFICE and WAREHOUSE
 * have no region (confirmed: WAREHOUSE postings are real - Employee.regionalOffice can point to a
 * WAREHOUSE row per ShiftResolutionService/EmployeeResponse.resolveOfficeType - but neither
 * document nor code gives WAREHOUSE a parent region, so REGION/HO fail closed for a WAREHOUSE
 * posting; OFFICE still works since it only compares office-to-office, indifferent to type).
 */
@Component
public class OfficeHierarchyResolver {

    private final RegionalOfficeRepository regionalOfficeRepository;

    public OfficeHierarchyResolver(RegionalOfficeRepository regionalOfficeRepository) {
        this.regionalOfficeRepository = regionalOfficeRepository;
    }

    /** The employee's current place of posting, or null if unresolvable (no RO and no DPC posting). */
    public RegionalOffice postingOfficeOf(Employee employee) {
        if (employee == null) {
            return null;
        }
        if (employee.getRegionalOffice() != null) {
            return employee.getRegionalOffice();
        }
        return employee.getDepartmentalPurchaseCentre() == null ? null
                : employee.getDepartmentalPurchaseCentre().getRegionalOffice();
    }

    public boolean isHeadOffice(RegionalOffice office) {
        return office != null && office.getOfficeType() == OfficeType.HEAD_OFFICE;
    }

    /** True iff office has a resolvable region group: it IS a REGIONAL_OFFICE, or a SUBORDINATE_OFFICE
     * whose parentRoId resolves to one. False for null/HEAD_OFFICE/WAREHOUSE, and false (defensively,
     * not trusting the V270 trigger alone) for a SUBORDINATE_OFFICE with a missing/non-RO parent. */
    public boolean isRegionEligible(RegionalOffice office) {
        if (office == null) {
            return false;
        }
        return switch (office.getOfficeType()) {
            case REGIONAL_OFFICE -> true;
            case SUBORDINATE_OFFICE -> regionRootOf(office) != null;
            case HEAD_OFFICE, WAREHOUSE -> false;
        };
    }

    /** The RO + every SUBORDINATE_OFFICE sharing its parentRoId, for a region-eligible office.
     * Empty set if !isRegionEligible(office). */
    public Set<Long> regionGroupOfficeIds(RegionalOffice office) {
        if (!isRegionEligible(office)) {
            return Set.of();
        }
        RegionalOffice regionRoot = office.getOfficeType() == OfficeType.REGIONAL_OFFICE
                ? office : regionRootOf(office);
        if (regionRoot == null) {
            return Set.of();
        }
        Set<Long> ids = new HashSet<>();
        ids.add(regionRoot.getId());
        regionalOfficeRepository.findByParentRoId(regionRoot.getId()).forEach(sub -> ids.add(sub.getId()));
        return ids;
    }

    private RegionalOffice regionRootOf(RegionalOffice subordinateOffice) {
        if (subordinateOffice.getParentRoId() == null) {
            return null;
        }
        return regionalOfficeRepository.findById(subordinateOffice.getParentRoId())
                .filter(parent -> parent.getOfficeType() == OfficeType.REGIONAL_OFFICE)
                .orElse(null);
    }
}
