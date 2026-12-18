package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.EmployeeTadaEntitlementResponse;
import in.gov.jci.hrms.dto.TadaJourneyEntitlementResponse;
import in.gov.jci.hrms.dto.TadaPolicySummaryResponse;
import in.gov.jci.hrms.dto.TadaPolicyRuleCatalogResponse;
import in.gov.jci.hrms.entity.Designation;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.GradeScaleMaster;
import in.gov.jci.hrms.entity.TadaDaDurationSlab;
import in.gov.jci.hrms.entity.TadaLocalTourEntitlement;
import in.gov.jci.hrms.entity.TadaOutstationEntitlement;
import in.gov.jci.hrms.entity.TadaPolicy;
import in.gov.jci.hrms.entity.TadaRoadEntitlement;
import in.gov.jci.hrms.exception.EmployeeNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.TadaJourneyEntitlementRepository;
import in.gov.jci.hrms.repository.TadaPolicyRepository;
import in.gov.jci.hrms.repository.TadaDaDurationSlabRepository;
import in.gov.jci.hrms.repository.TadaLocalTourEntitlementRepository;
import in.gov.jci.hrms.repository.TadaOutstationEntitlementRepository;
import in.gov.jci.hrms.repository.TadaRoadEntitlementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolves an individual employee's own applicable TA/DA entitlement, exclusively from the five
 * authoritative policy tables (tada_journey_entitlement, tada_road_entitlement,
 * tada_local_tour_entitlement, tada_outstation_entitlement, tada_da_duration_slab) - never from
 * tada_rate_master, which is blank and not an authoritative policy source. Shared by the employee
 * self-service view (EssTadaEntitlementController) and the HR "preview what this employee would
 * see" lookup in the governance console - both read only the currently PUBLISHED/ACTIVE data,
 * never a draft or unpublished change request.
 *
 * <p>Designation is resolved and returned only as profile display information; the actual policy
 * key is the employee's Pay Scale (via Designation -&gt; GradeScaleMaster) and, for outstation
 * entitlement, their posting office's city class. DA duration rules carry no Pay Scale key at
 * all (policy-wide) and are therefore resolved independently of whether a Pay Scale is on record.
 */
@Service
@Transactional(readOnly = true)
public class TadaEntitlementResolutionService {

    private final EmployeeRepository employeeRepository;
    private in.gov.jci.hrms.repository.GradeScaleMasterRepository externalEntitlementScales;
    @org.springframework.beans.factory.annotation.Autowired
    public void setExternalEntitlementScales(in.gov.jci.hrms.repository.GradeScaleMasterRepository scales) { this.externalEntitlementScales=scales; }
    private final TadaPolicyRepository policyRepository;
    private final TadaJourneyEntitlementRepository journeyEntitlementRepository;
    private final TadaDaDurationSlabRepository durationSlabRepository;
    private final TadaLocalTourEntitlementRepository localTourRepository;
    private final TadaOutstationEntitlementRepository outstationRepository;
    private final TadaRoadEntitlementRepository roadRepository;

    public TadaEntitlementResolutionService(
            EmployeeRepository employeeRepository,
            TadaPolicyRepository policyRepository,
            TadaJourneyEntitlementRepository journeyEntitlementRepository,
            TadaDaDurationSlabRepository durationSlabRepository,
            TadaLocalTourEntitlementRepository localTourRepository,
            TadaOutstationEntitlementRepository outstationRepository,
            TadaRoadEntitlementRepository roadRepository) {
        this.employeeRepository = employeeRepository;
        this.policyRepository = policyRepository;
        this.journeyEntitlementRepository = journeyEntitlementRepository;
        this.durationSlabRepository = durationSlabRepository;
        this.localTourRepository = localTourRepository;
        this.outstationRepository = outstationRepository;
        this.roadRepository = roadRepository;
    }

    public EmployeeTadaEntitlementResponse resolveForEmployee(Long employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new EmployeeNotFoundException(employeeId));

        Designation designation = employee.getDesignation();
        GradeScaleMaster gradeScale = designation != null ? designation.getGradeScale() : null;
        if(employee.isExternalOfficer()) gradeScale=externalEntitlementScales==null?null:externalEntitlementScales.findByScaleCode(employee.getExternalTadaScaleCode()).orElse(null);
        String cityClass = employee.getRegionalOffice() != null ? employee.getRegionalOffice().getCityClass().name() : null;

        List<String> notes = new ArrayList<>();
        if (gradeScale == null) {
            notes.add("No Pay Scale is recorded for this employee; Pay-Scale-keyed TA/DA entitlement "
                    + "(Journey, Road, Local Tour, Outstation) cannot be resolved.");
        }

        LocalDate today = LocalDate.now();
        List<TadaPolicy> policies = policyRepository.findActiveTourPoliciesAsOf(today);

        TadaPolicySummaryResponse policyResponse = null;
        List<TadaJourneyEntitlementResponse> journeyEntitlements = List.of();
        List<TadaPolicyRuleCatalogResponse.RoadRule> roadEntitlements = List.of();
        List<TadaPolicyRuleCatalogResponse.LocalTourRule> localTourEntitlements = List.of();
        List<TadaPolicyRuleCatalogResponse.OutstationRule> outstationEntitlements = List.of();
        List<TadaPolicyRuleCatalogResponse.DurationRule> durationRules = List.of();

        if (policies.isEmpty()) {
            notes.add("No active TA/DA policy is currently effective.");
        } else if (policies.size() > 1) {
            notes.add("Multiple active TA/DA policies are effective today - entitlement cannot be shown unambiguously.");
        } else {
            TadaPolicy policy = policies.get(0);
            policyResponse = TadaPolicySummaryResponse.from(policy);

            // DA duration rules carry no Pay Scale key (policy-wide) - resolvable regardless of
            // whether this employee has a Pay Scale on record.
            durationRules = durationSlabRepository.findByPolicy_IdAndActiveTrue(policy.getId())
                    .stream().map(TadaEntitlementResolutionService::toDurationRule).toList();
            if (durationRules.isEmpty()) {
                notes.add("No DA duration rules are configured under policy " + policy.getPolicyCode() + ".");
            }

            if (gradeScale != null) {
                journeyEntitlements = journeyEntitlementRepository
                        .findByPolicy_IdAndGradeScale_IdAndActiveAndApplicableForTour(policy.getId(), gradeScale.getId(), true, true)
                        .stream().map(TadaJourneyEntitlementResponse::from).toList();
                if (journeyEntitlements.isEmpty()) {
                    notes.add("No journey entitlement rows are configured for Pay Scale " + gradeScale.getScaleCode()
                            + " under policy " + policy.getPolicyCode() + ".");
                }

                roadEntitlements = roadRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(policy.getId(), gradeScale.getId())
                        .stream().map(TadaEntitlementResolutionService::toRoadRule).toList();
                if (roadEntitlements.isEmpty()) {
                    notes.add("No road journey entitlement rows are configured for Pay Scale " + gradeScale.getScaleCode()
                            + " under policy " + policy.getPolicyCode() + ".");
                }

                localTourEntitlements = localTourRepository.findByPolicy_IdAndGradeScale_IdAndActiveTrue(policy.getId(), gradeScale.getId())
                        .stream().map(TadaEntitlementResolutionService::toLocalTourRule).toList();
                if (localTourEntitlements.isEmpty()) {
                    notes.add("No local tour entitlement rows are configured for Pay Scale " + gradeScale.getScaleCode()
                            + " under policy " + policy.getPolicyCode() + ".");
                }

                if (cityClass == null) {
                    notes.add("No posting office city class is recorded for this employee; outstation entitlement cannot be resolved.");
                } else {
                    String category = "X".equals(cityClass) ? "X_CITY" : "OTHERS";
                    outstationEntitlements = outstationRepository
                            .findByPolicy_IdAndGradeScale_IdAndCityCategoryAndActiveTrue(policy.getId(), gradeScale.getId(), category)
                            .stream().map(TadaEntitlementResolutionService::toOutstationRule).toList();
                    if (outstationEntitlements.isEmpty()) {
                        notes.add("No outstation entitlement rows are configured for Pay Scale " + gradeScale.getScaleCode()
                                + " / city category " + category + " under policy " + policy.getPolicyCode() + ".");
                    }
                }
            }
        }

        return new EmployeeTadaEntitlementResponse(
                employee.getId(),
                designation != null ? designation.getId() : null,
                designation != null ? designation.getTitle() : null,
                gradeScale != null ? gradeScale.getId() : null,
                gradeScale != null ? gradeScale.getScaleCode() : null,
                cityClass,
                policyResponse,
                journeyEntitlements,
                roadEntitlements,
                localTourEntitlements,
                outstationEntitlements,
                durationRules,
                notes);
    }

    public TadaPolicyRuleCatalogResponse catalogForPolicy(Long policyId) {
        TadaPolicy policy = policyRepository.findById(policyId).orElseThrow(() -> new IllegalArgumentException("TA/DA policy not found: " + policyId));
        return new TadaPolicyRuleCatalogResponse(policy.getId(), policy.getPolicyCode(), policy.getPolicyName(),
                String.valueOf(policy.getEffectiveFrom()), policy.getEffectiveTo() == null ? null : String.valueOf(policy.getEffectiveTo()),
                durationSlabRepository.findByPolicy_Id(policyId).stream().map(TadaEntitlementResolutionService::toDurationRule).toList(),
                localTourRepository.findByPolicy_Id(policyId).stream().map(TadaEntitlementResolutionService::toLocalTourRule).toList(),
                outstationRepository.findByPolicy_Id(policyId).stream().map(TadaEntitlementResolutionService::toOutstationRule).toList(),
                roadRepository.findByPolicy_Id(policyId).stream().map(TadaEntitlementResolutionService::toRoadRule).toList(),
                journeyEntitlementRepository.findByPolicy_Id(policyId).stream().map(TadaJourneyEntitlementResponse::from).toList());
    }

    // ---- Row -> DTO mappers, shared between employee resolution and the HR policy catalog ----

    private static TadaPolicyRuleCatalogResponse.DurationRule toDurationRule(TadaDaDurationSlab r) {
        return new TadaPolicyRuleCatalogResponse.DurationRule(r.getId(), r.getApplicableTo(), r.getMinMinutes(), r.isMinInclusive(),
                r.getMaxMinutes(), r.isMaxInclusive(), r.getRatePercent(), r.getSourceCondition(), r.isActive(), r.getCreatedAt());
    }

    private static TadaPolicyRuleCatalogResponse.LocalTourRule toLocalTourRule(TadaLocalTourEntitlement r) {
        return new TadaPolicyRuleCatalogResponse.LocalTourRule(r.getId(), r.getGradeScale().getId(), r.getGradeScale().getScaleCode(),
                r.getMinimumDistanceKm(), r.getRateBasis(), r.getDailyRate(), r.getConditions(), r.isActive(), r.getCreatedAt());
    }

    private static TadaPolicyRuleCatalogResponse.OutstationRule toOutstationRule(TadaOutstationEntitlement r) {
        return new TadaPolicyRuleCatalogResponse.OutstationRule(r.getId(), r.getGradeScale().getId(), r.getGradeScale().getScaleCode(),
                r.getCityCategory(), r.getRoomRentBasis(), r.getRoomRentAmount(), r.getDaBasis(), r.getDaAmount(),
                r.getConditions(), r.isActive(), r.getCreatedAt());
    }

    private static TadaPolicyRuleCatalogResponse.RoadRule toRoadRule(TadaRoadEntitlement r) {
        return new TadaPolicyRuleCatalogResponse.RoadRule(r.getId(), r.getGradeScale().getId(), r.getGradeScale().getScaleCode(),
                r.getVehicleType(), r.isAdmissible(), r.getFareBasis(), r.getRatePerKm(), r.getMaxAmount(),
                r.getConditions(), r.isActive(), r.getCreatedAt());
    }
}
