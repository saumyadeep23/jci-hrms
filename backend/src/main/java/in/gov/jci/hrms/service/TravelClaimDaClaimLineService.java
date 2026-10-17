package in.gov.jci.hrms.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.jci.hrms.dto.TravelClaimDaClaimLineResponse;
import in.gov.jci.hrms.dto.TravelClaimDayWiseDaCalculation;
import in.gov.jci.hrms.entity.TravelClaim;
import in.gov.jci.hrms.entity.TravelClaimAction;
import in.gov.jci.hrms.entity.TravelClaimActionType;
import in.gov.jci.hrms.entity.TravelClaimCalculationSnapshot;
import in.gov.jci.hrms.entity.TravelClaimDaClaimLine;
import in.gov.jci.hrms.entity.TravelClaimStatus;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.TravelClaimActionRepository;
import in.gov.jci.hrms.repository.TravelClaimCalculationSnapshotRepository;
import in.gov.jci.hrms.repository.TravelClaimDaClaimLineRepository;
import in.gov.jci.hrms.repository.TravelClaimRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * TA3: the employee-claimed DA register (one row per claim per tour date) - the counterpart to
 * TA2's purely system-computed {@code day_wise_da_detail}, which never captures what the employee
 * actually claims. A tour date can only be claimed if it appears as a RESOLVED OUTSTATION day in the
 * claim's latest calculation snapshot; this service never invents or recomputes TA2 eligibility.
 */
@Service
public class TravelClaimDaClaimLineService {

    private final TravelClaimRepository claimRepository;
    private final TravelClaimDaClaimLineRepository lineRepository;
    private final TravelClaimCalculationSnapshotRepository snapshotRepository;
    private final TravelClaimActionRepository actionRepository;
    private final ObjectMapper objectMapper;

    public TravelClaimDaClaimLineService(
            TravelClaimRepository claimRepository,
            TravelClaimDaClaimLineRepository lineRepository,
            TravelClaimCalculationSnapshotRepository snapshotRepository,
            TravelClaimActionRepository actionRepository,
            ObjectMapper objectMapper) {
        this.claimRepository = claimRepository;
        this.lineRepository = lineRepository;
        this.snapshotRepository = snapshotRepository;
        this.actionRepository = actionRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<TravelClaimDaClaimLineResponse> list(Long claimId, String employeeCode) {
        requireOwnedClaim(claimId, employeeCode);
        return lineRepository.findByClaim_IdOrderByTourDateAsc(claimId)
                .stream().map(TravelClaimDaClaimLineResponse::from).toList();
    }

    @Transactional
    public TravelClaimDaClaimLineResponse set(Long claimId, String employeeCode, LocalDate tourDate, java.math.BigDecimal claimedAmount) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        if (tourDate == null) {
            throw new BusinessRuleViolationException("tourDate is required");
        }
        if (claimedAmount == null || claimedAmount.signum() < 0) {
            throw new BusinessRuleViolationException("claimedAmount must be zero or positive");
        }

        Optional<TravelClaimCalculationSnapshot> latest = snapshotRepository
                .findByClaim_IdOrderBySnapshotVersionDesc(claimId).stream().findFirst();
        TravelClaimCalculationSnapshot snapshot = latest.orElseThrow(() -> new BusinessRuleViolationException(
                "A policy calculation must be run before claiming a DA amount for " + tourDate));
        boolean eligible = parseDayWiseDa(snapshot).stream().anyMatch(d ->
                d.date().equals(tourDate) && "OUTSTATION".equals(d.tourNature()) && "RESOLVED".equals(d.state()));
        if (!eligible) {
            throw new BusinessRuleViolationException(
                    tourDate + " is not a resolved OUTSTATION DA-eligible tour date in the latest policy calculation");
        }

        TravelClaimDaClaimLine line = lineRepository.findByClaim_IdAndTourDate(claimId, tourDate).orElseGet(() -> {
            TravelClaimDaClaimLine l = new TravelClaimDaClaimLine();
            l.setClaim(claim);
            l.setTourDate(tourDate);
            return l;
        });
        line.setClaimedAmount(claimedAmount);
        line.setCalculationSnapshotId(snapshot.getId());
        line.setUpdatedAt(java.time.Instant.now());
        line = lineRepository.save(line);

        recordAction(claim, TravelClaimActionType.DA_CLAIM_LINE_SET, "Set DA claim for " + tourDate + " = " + claimedAmount);
        return TravelClaimDaClaimLineResponse.from(line);
    }

    @Transactional
    public void remove(Long claimId, Long lineId, String employeeCode) {
        TravelClaim claim = requireOwnedEditableClaim(claimId, employeeCode);
        TravelClaimDaClaimLine line = lineRepository.findByIdAndClaim_Id(lineId, claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("DA claim line " + lineId + " not found on claim " + claimId));
        LocalDate date = line.getTourDate();
        lineRepository.delete(line);
        lineRepository.flush();
        recordAction(claim, TravelClaimActionType.DA_CLAIM_LINE_REMOVE, "Removed DA claim for " + date);
    }

    private List<TravelClaimDayWiseDaCalculation> parseDayWiseDa(TravelClaimCalculationSnapshot snapshot) {
        if (snapshot.getDayWiseDaDetail() == null) {
            return List.of();
        }
        try {
            List<TravelClaimDayWiseDaCalculation> parsed = objectMapper.readValue(
                    snapshot.getDayWiseDaDetail(), new TypeReference<List<TravelClaimDayWiseDaCalculation>>() {});
            return parsed == null ? List.of() : parsed;
        } catch (Exception e) {
            return List.of();
        }
    }

    private void recordAction(TravelClaim claim, TravelClaimActionType actionType, String detail) {
        TravelClaimAction action = new TravelClaimAction();
        action.setClaim(claim);
        action.setActionType(actionType);
        action.setActorEmployeeId(claim.getEmployee().getId());
        action.setActorEmployeeCode(claim.getEmployeeCode());
        action.setFromStatus(claim.getStatus());
        action.setToStatus(claim.getStatus());
        action.setActionReason(detail);
        actionRepository.save(action);
    }

    private void requireOwnedClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findById(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeCode);
        }
    }

    private TravelClaim requireOwnedEditableClaim(Long claimId, String employeeCode) {
        TravelClaim claim = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new BusinessRuleViolationException("Travel claim not found: " + claimId));
        if (!claim.getEmployeeCode().equals(employeeCode)) {
            throw new BusinessRuleViolationException("Claim " + claimId + " does not belong to employee " + employeeCode);
        }
        if (claim.getStatus() != TravelClaimStatus.DRAFT && claim.getStatus() != TravelClaimStatus.RETURNED_FOR_CORRECTION) {
            throw new BusinessRuleViolationException("DA claim lines cannot be edited while the claim is " + claim.getStatus());
        }
        return claim;
    }
}
