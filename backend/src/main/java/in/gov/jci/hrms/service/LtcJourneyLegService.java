package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcJourneyLegRequest;
import in.gov.jci.hrms.dto.LtcJourneyLegResponse;
import in.gov.jci.hrms.dto.LtcLeaveValidation;
import in.gov.jci.hrms.dto.LtcTadaEntitlement;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcApplicationStatus;
import in.gov.jci.hrms.entity.LtcJourneyLeg;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.LtcApplicationRepository;
import in.gov.jci.hrms.repository.LtcJourneyLegRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Manages the 1:N journey-leg itinerary of an LTC application (§2 of the LTC correction spec).
 *
 * <p>Legs are mutable only while the parent application is DRAFT or RETURNED (the same window
 * the frozen single-leg workflow already allows edits in). Each leg is resolved against the
 * authoritative TA/DA module independently via {@link LtcIntegrationService#resolveEntitlement}
 * — no manual "check entitlement" action, and editing one leg never re-resolves another.
 *
 * <p>The legacy single-valued {@code journeyFrom}/{@code journeyTo}/{@code journeyStartDate}/
 * {@code journeyEndDate} fields on {@link LtcApplication} are kept in sync as a derived summary
 * (first leg's origin, last leg's destination, min/max date) so the frozen submit-validation and
 * reporting code paths that read them continue to work unchanged for multi-leg applications.
 * {@code journeyMode}/{@code travelCategory} are left alone when multiple legs use different
 * modes — they are not a reliable summary for a multi-modal trip and the per-leg data is
 * authoritative instead.
 */
@Service
public class LtcJourneyLegService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final LtcApplicationRepository applicationRepository;
    private final LtcJourneyLegRepository legRepository;
    private final LtcIntegrationService integrationService;

    private Clock clock = Clock.system(IST);

    public LtcJourneyLegService(
            LtcApplicationRepository applicationRepository,
            LtcJourneyLegRepository legRepository,
            LtcIntegrationService integrationService) {
        this.applicationRepository = applicationRepository;
        this.legRepository = legRepository;
        this.integrationService = integrationService;
    }

    public void setClock(Clock clock) { this.clock = clock; }

    @Transactional(readOnly = true)
    public List<LtcJourneyLegResponse> listLegs(Long applicationId) {
        return legRepository.findByApplication_IdOrderBySequenceNoAsc(applicationId)
                .stream().map(LtcJourneyLegResponse::from).toList();
    }

    @Transactional
    public List<LtcJourneyLegResponse> addLeg(Long applicationId, String employeeCode, LtcJourneyLegRequest req) {
        LtcApplication app = requireOwnedEditableApplication(applicationId, employeeCode);
        validateLegFields(req);

        List<LtcJourneyLeg> existing = legRepository.findByApplication_IdOrderBySequenceNoAsc(applicationId);
        if (!existing.isEmpty()) {
            LtcJourneyLeg last = existing.get(existing.size() - 1);
            if (req.journeyDate().isBefore(last.getJourneyDate())) {
                throw new BusinessRuleViolationException(
                        "Journey leg date " + req.journeyDate() + " is earlier than the previous leg's date "
                                + last.getJourneyDate() + " — legs must be in chronological order");
            }
        }
        validateAgainstLinkedLeave(app, req.journeyDate());

        int nextSeq = existing.isEmpty() ? 1 : existing.get(existing.size() - 1).getSequenceNo() + 1;

        LtcJourneyLeg leg = new LtcJourneyLeg();
        leg.setApplication(app);
        leg.setSequenceNo(nextSeq);
        applyFields(leg, req);
        resolveLeg(leg, app);
        legRepository.save(leg);

        syncApplicationJourneySummary(app);
        return listLegs(applicationId);
    }

    @Transactional
    public List<LtcJourneyLegResponse> updateLeg(
            Long applicationId, Long legId, String employeeCode, LtcJourneyLegRequest req) {
        LtcApplication app = requireOwnedEditableApplication(applicationId, employeeCode);
        LtcJourneyLeg leg = legRepository.findByIdAndApplication_Id(legId, applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Journey leg " + legId + " not found on application " + applicationId));
        validateLegFields(req);

        List<LtcJourneyLeg> all = legRepository.findByApplication_IdOrderBySequenceNoAsc(applicationId);
        int idx = indexOfLeg(all, legId);
        if (idx > 0 && req.journeyDate().isBefore(all.get(idx - 1).getJourneyDate())) {
            throw new BusinessRuleViolationException(
                    "Journey leg date " + req.journeyDate() + " is earlier than the preceding leg's date");
        }
        if (idx < all.size() - 1 && req.journeyDate().isAfter(all.get(idx + 1).getJourneyDate())) {
            throw new BusinessRuleViolationException(
                    "Journey leg date " + req.journeyDate() + " is later than the following leg's date");
        }
        validateAgainstLinkedLeave(app, req.journeyDate());

        applyFields(leg, req);
        resolveLeg(leg, app); // only this leg is re-resolved
        leg.setUpdatedAt(Instant.now(clock));
        legRepository.save(leg);

        syncApplicationJourneySummary(app);
        return listLegs(applicationId);
    }

    @Transactional
    public List<LtcJourneyLegResponse> removeLeg(Long applicationId, Long legId, String employeeCode) {
        LtcApplication app = requireOwnedEditableApplication(applicationId, employeeCode);
        LtcJourneyLeg leg = legRepository.findByIdAndApplication_Id(legId, applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException(
                        "Journey leg " + legId + " not found on application " + applicationId));
        legRepository.delete(leg);
        legRepository.flush();

        syncApplicationJourneySummary(app);
        return listLegs(applicationId);
    }

    /**
     * Explicit reorder: {@code orderedLegIds} must contain exactly the application's current leg
     * IDs, in the desired new order. Two-phase renumbering (negative, then final positive values)
     * avoids transient collisions with the (application_id, sequence_no) uniqueness constraint.
     * Rejected if the resulting date order would no longer be chronological.
     */
    @Transactional
    public List<LtcJourneyLegResponse> reorderLegs(
            Long applicationId, String employeeCode, List<Long> orderedLegIds) {
        LtcApplication app = requireOwnedEditableApplication(applicationId, employeeCode);
        List<LtcJourneyLeg> current = legRepository.findByApplication_IdOrderBySequenceNoAsc(applicationId);

        Set<Long> currentIds = current.stream().map(LtcJourneyLeg::getId).collect(java.util.stream.Collectors.toSet());
        Set<Long> requestedIds = Set.copyOf(orderedLegIds);
        if (!currentIds.equals(requestedIds) || orderedLegIds.size() != current.size()) {
            throw new BusinessRuleViolationException(
                    "Reorder must include exactly the application's current journey legs, each exactly once");
        }

        java.util.Map<Long, LtcJourneyLeg> byId = current.stream()
                .collect(java.util.stream.Collectors.toMap(LtcJourneyLeg::getId, l -> l));
        List<LtcJourneyLeg> newOrder = orderedLegIds.stream().map(byId::get).toList();

        for (int i = 1; i < newOrder.size(); i++) {
            if (newOrder.get(i).getJourneyDate().isBefore(newOrder.get(i - 1).getJourneyDate())) {
                throw new BusinessRuleViolationException(
                        "Requested order is not chronological: leg dated " + newOrder.get(i).getJourneyDate()
                                + " would follow a leg dated " + newOrder.get(i - 1).getJourneyDate());
            }
        }

        for (int i = 0; i < newOrder.size(); i++) {
            newOrder.get(i).setSequenceNo(-(i + 1));
        }
        legRepository.saveAll(newOrder);
        legRepository.flush();

        for (int i = 0; i < newOrder.size(); i++) {
            newOrder.get(i).setSequenceNo(i + 1);
        }
        legRepository.saveAll(newOrder);
        legRepository.flush();

        syncApplicationJourneySummary(app);
        return listLegs(applicationId);
    }

    // ---- Per-leg resolution --------------------------------------------------

    /**
     * Resolves one leg's TA/DA entitlement via the single authoritative LTC-4 facade. ROAD is
     * not special-cased here — {@link LtcIntegrationService#resolveEntitlement} resolves it
     * through the same authoritative TA/DA journey-entitlement table as AIR/RAIL/WATER.
     */
    void resolveLeg(LtcJourneyLeg leg, LtcApplication app) {
        LtcTadaEntitlement tada = integrationService.resolveEntitlement(
                app.getEmployee().getId(), leg.getJourneyMode(), leg.getTravelCategory(), leg.getJourneyDate());

        leg.setResolutionState(tada.configurationState());
        leg.setResolvedClassCode(tada.classCode());
        leg.setResolvedClassLabel(tada.classLabel());
        leg.setResolvedPolicyCode(tada.policyCode());
        leg.setResolvedPolicyVersion(tada.policyVersion());
        leg.setResolvedAt(Instant.now(clock));
    }

    /**
     * Re-resolves every leg of an application and returns the resulting responses, WITHOUT
     * checking application ownership/editability — used by the HR Workbench immediately before
     * sanction, where the actor is HR, not the applicant. Throws if any leg fails to resolve.
     */
    @Transactional
    public List<LtcJourneyLegResponse> revalidateAllLegsForSanction(Long applicationId) {
        LtcApplication app = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));
        List<LtcJourneyLeg> legs = legRepository.findByApplication_IdOrderBySequenceNoAsc(applicationId);

        for (LtcJourneyLeg leg : legs) {
            resolveLeg(leg, app);
            legRepository.save(leg);
            if (!leg.isResolved()) {
                throw new BusinessRuleViolationException(
                        "Journey leg " + leg.getSequenceNo() + " (" + leg.getFromPlace() + " → " + leg.getToPlace()
                                + ", " + leg.getJourneyMode() + "/" + leg.getTravelCategory() + ") TA/DA entitlement is "
                                + leg.getResolutionState() + " — sanction blocked.");
            }
        }
        return legs.stream().map(LtcJourneyLegResponse::from).toList();
    }

    // ---- Validation -----------------------------------------------------------

    private void validateLegFields(LtcJourneyLegRequest req) {
        if (req.fromPlace() == null || req.fromPlace().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg 'from' is required");
        }
        if (req.toPlace() == null || req.toPlace().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg 'to' is required");
        }
        if (req.journeyDate() == null) {
            throw new BusinessRuleViolationException("Journey leg date is required");
        }
        if (req.journeyMode() == null || req.journeyMode().isBlank()) {
            throw new BusinessRuleViolationException("Journey leg mode is required");
        }
        Set<String> validModes = Set.of("AIR", "RAIL", "ROAD", "WATER");
        if (!validModes.contains(req.journeyMode())) {
            throw new BusinessRuleViolationException("Journey mode must be one of AIR, RAIL, ROAD, WATER");
        }
        String category = req.travelCategory();
        if ("RAIL".equals(req.journeyMode())) {
            if (!Set.of("CONVENTIONAL", "CHAIR_CAR").contains(category)) {
                throw new BusinessRuleViolationException(
                        "Travel category for RAIL must be CONVENTIONAL or CHAIR_CAR");
            }
        } else if (category != null && !"STANDARD".equals(category)) {
            throw new BusinessRuleViolationException(
                    "Travel category for " + req.journeyMode() + " must be STANDARD");
        }
    }

    private void validateAgainstLinkedLeave(LtcApplication app, LocalDate legDate) {
        if (app.getAlmsLeaveApplicationId() == null) return;
        LtcLeaveValidation lv = integrationService.validateLeave(
                app.getEmployee().getId(), app.getAlmsLeaveApplicationId(), false);
        if (lv.startDate() == null || lv.endDate() == null) return;
        if (legDate.isBefore(lv.startDate()) || legDate.isAfter(lv.endDate())) {
            throw new BusinessRuleViolationException(
                    "Journey leg date " + legDate + " falls outside the linked ALMS leave period "
                            + lv.startDate() + " to " + lv.endDate());
        }
    }

    // ---- Helpers ----------------------------------------------------------------

    private void applyFields(LtcJourneyLeg leg, LtcJourneyLegRequest req) {
        leg.setFromPlace(req.fromPlace());
        leg.setToPlace(req.toPlace());
        leg.setJourneyDate(req.journeyDate());
        leg.setJourneyMode(req.journeyMode());
        leg.setTravelCategory(req.travelCategory());
    }

    private void syncApplicationJourneySummary(LtcApplication app) {
        List<LtcJourneyLeg> legs = legRepository.findByApplication_IdOrderBySequenceNoAsc(app.getId());
        if (legs.isEmpty()) return;

        LtcJourneyLeg first = legs.get(0);
        LtcJourneyLeg last = legs.get(legs.size() - 1);
        app.setJourneyFrom(first.getFromPlace());
        app.setJourneyTo(last.getToPlace());
        app.setJourneyStartDate(legs.stream().map(LtcJourneyLeg::getJourneyDate).min(Comparator.naturalOrder()).orElse(null));
        app.setJourneyEndDate(legs.stream().map(LtcJourneyLeg::getJourneyDate).max(Comparator.naturalOrder()).orElse(null));

        boolean singleMode = legs.stream().map(LtcJourneyLeg::getJourneyMode).distinct().count() == 1;
        boolean singleCategory = legs.stream().map(LtcJourneyLeg::getTravelCategory).distinct().count() == 1;
        if (legs.size() == 1 || (singleMode && singleCategory)) {
            app.setJourneyMode(first.getJourneyMode());
            app.setTravelCategory(first.getTravelCategory());
        } else {
            app.setJourneyMode("MULTI_MODAL");
            app.setTravelCategory(null);
        }
        applicationRepository.save(app);
    }

    private int indexOfLeg(List<LtcJourneyLeg> legs, Long legId) {
        for (int i = 0; i < legs.size(); i++) {
            if (legs.get(i).getId().equals(legId)) return i;
        }
        throw new BusinessRuleViolationException("Journey leg " + legId + " not found in sequence");
    }

    private LtcApplication requireOwnedEditableApplication(Long applicationId, String employeeCode) {
        LtcApplication app = applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessRuleViolationException("LTC application not found: " + applicationId));
        if (!app.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException(
                    "Application " + applicationId + " does not belong to employee " + employeeCode);
        }
        if (app.getStatus() != LtcApplicationStatus.DRAFT && app.getStatus() != LtcApplicationStatus.RETURNED) {
            throw new BusinessRuleViolationException(
                    "Journey legs cannot be edited while the application is " + app.getStatus());
        }
        return app;
    }
}
