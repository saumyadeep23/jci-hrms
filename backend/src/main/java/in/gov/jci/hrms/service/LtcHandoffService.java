package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.LtcHandoffStatusResponse;
import in.gov.jci.hrms.entity.CareerEventType;
import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.LtcApplication;
import in.gov.jci.hrms.entity.LtcHandoffStatus;
import in.gov.jci.hrms.entity.LtcSanctionLedger;
import in.gov.jci.hrms.entity.LtcServiceBookHandoff;
import in.gov.jci.hrms.entity.LtcTadaHandoff;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.LtcServiceBookHandoffRepository;
import in.gov.jci.hrms.repository.LtcTadaHandoffRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * LTC-8 Post-Sanction Handoff service.
 *
 * <p>Idempotent: calling createHandoffs for the same sanction twice is safe.
 * Both the Service Book entry and TA/DA handoff record use idempotency keys to
 * guard against duplicate creation.
 *
 * <p>Service Book entry is created inline (same transaction) and marked DONE immediately.
 * TA/DA handoff starts as PENDING; TA/DA module acknowledges later.
 */
@Service
public class LtcHandoffService {

    private final LtcServiceBookHandoffRepository serviceBookHandoffRepo;
    private final LtcTadaHandoffRepository tadaHandoffRepo;
    private final EmployeeServiceBookRepository serviceBookRepo;

    public LtcHandoffService(
            LtcServiceBookHandoffRepository serviceBookHandoffRepo,
            LtcTadaHandoffRepository tadaHandoffRepo,
            EmployeeServiceBookRepository serviceBookRepo) {
        this.serviceBookHandoffRepo = serviceBookHandoffRepo;
        this.tadaHandoffRepo = tadaHandoffRepo;
        this.serviceBookRepo = serviceBookRepo;
    }

    /**
     * Creates both Service Book and TA/DA handoffs for a newly sanctioned application.
     * Called within the sanction transaction — idempotent on retry.
     */
    @Transactional
    public void createHandoffs(LtcApplication application, LtcSanctionLedger sanction) {
        createServiceBookHandoff(application, sanction);
        createTadaHandoff(application, sanction);
    }

    // ---- Service Book handoff -----------------------------------------------

    private void createServiceBookHandoff(LtcApplication application, LtcSanctionLedger sanction) {
        String idempotencyKey = "LTC-SBH-SANCTION-" + sanction.getId();
        if (serviceBookHandoffRepo.findByIdempotencyKey(idempotencyKey).isPresent()) {
            return; // idempotent
        }

        LtcServiceBookHandoff handoff = new LtcServiceBookHandoff();
        handoff.setSanction(sanction);
        handoff.setApplication(application);
        handoff.setEmployee(application.getEmployee());
        handoff.setEmployeeCode(application.getEmployeeCode());
        handoff.setIdempotencyKey(idempotencyKey);
        handoff.setLtcSanctionReference(sanction.getSanctionReference());
        handoff.setLtcType(sanction.getEntitlementType());
        handoff.setBlockStartYear(sanction.getBlockStartYear());
        handoff.setBlockEndYear(sanction.getBlockEndYear());
        handoff.setSubBlockStartYear(sanction.getSubBlockStartYear());
        handoff.setSubBlockEndYear(sanction.getSubBlockEndYear());
        handoff.setCarryForward(sanction.isCarryForward());

        // Event date: journey start date if available, else sanction date
        LocalDate eventDate = sanction.getJourneyStartDate() != null
                ? sanction.getJourneyStartDate()
                : sanction.getSanctionedAt().atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate();
        handoff.setLtcEventDate(eventDate);
        handoff.setLastAttemptedAt(Instant.now());

        // Create the service book entry
        try {
            Employee employee = application.getEmployee();
            EmployeeServiceBook sbEvent = new EmployeeServiceBook(
                    employee, eventDate, CareerEventType.LTC_SANCTIONED.name());
            sbEvent.setOrderNumber(sanction.getSanctionReference());
            sbEvent.setOrderDate(eventDate);
            sbEvent.setRemarks(buildSanctionRemarks(sanction));
            sbEvent.setMigrated(false);
            EmployeeServiceBook saved = serviceBookRepo.save(sbEvent);

            handoff.setServiceBookEvent(saved);
            handoff.setHandoffStatus(LtcHandoffStatus.DONE);
        } catch (Exception e) {
            handoff.setHandoffStatus(LtcHandoffStatus.FAILED);
            handoff.setFailureReason(e.getMessage());
        }

        serviceBookHandoffRepo.save(handoff);
    }

    // ---- TA/DA handoff -------------------------------------------------------

    private void createTadaHandoff(LtcApplication application, LtcSanctionLedger sanction) {
        String idempotencyKey = "LTC-TADA-SANCTION-" + sanction.getId();
        if (tadaHandoffRepo.findByIdempotencyKey(idempotencyKey).isPresent()) {
            return; // idempotent
        }

        LtcTadaHandoff handoff = new LtcTadaHandoff();
        handoff.setSanction(sanction);
        handoff.setApplication(application);
        handoff.setEmployeeCode(application.getEmployeeCode());
        handoff.setIdempotencyKey(idempotencyKey);
        handoff.setSanctionReference(sanction.getSanctionReference());
        handoff.setTaEntitlementClass(sanction.getTaEntitlementClass());
        handoff.setDaEntitlementDays(sanction.getDaEntitlementDays());
        handoff.setJourneyStartDate(sanction.getJourneyStartDate());
        handoff.setJourneyEndDate(sanction.getJourneyEndDate());
        handoff.setJourneyFrom(sanction.getJourneyFrom());
        handoff.setJourneyTo(sanction.getJourneyTo());
        handoff.setTravellersSnapshot(sanction.getTravellersSnapshot());
        handoff.setAlmsLeaveType(sanction.getAlmsLeaveType());
        handoff.setAlmsLeaveDays(sanction.getAlmsLeaveDays());
        handoff.setEntitlementType(sanction.getEntitlementType());
        handoff.setBlockStartYear(sanction.getBlockStartYear());
        handoff.setBlockEndYear(sanction.getBlockEndYear());
        handoff.setFreshRecruit("FRESH_RECRUIT".equals(sanction.getRegime()));
        handoff.setHandoffStatus(LtcHandoffStatus.PENDING);

        tadaHandoffRepo.save(handoff);
    }

    // ---- Cancellation propagation -------------------------------------------

    /**
     * Marks the TA/DA handoff for this application as CANCELLATION_REQUESTED.
     * If the handoff is already ACKNOWLEDGED (claims exist), returns false — withdrawal must be blocked.
     * If no handoff exists, returns true (nothing to cancel).
     */
    @Transactional
    public boolean requestCancellation(Long applicationId) {
        Optional<LtcTadaHandoff> opt = tadaHandoffRepo.findByApplication_Id(applicationId);
        if (opt.isEmpty()) return true;

        LtcTadaHandoff handoff = opt.get();
        if (handoff.getHandoffStatus() == LtcHandoffStatus.ACKNOWLEDGED) {
            return false; // TA/DA claims already exist — unsafe reversal
        }
        handoff.setCancellationStatus("CANCELLATION_REQUESTED");
        tadaHandoffRepo.save(handoff);
        return true;
    }

    // ---- Read ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public LtcHandoffStatusResponse getHandoffStatus(Long applicationId) {
        LtcHandoffStatusResponse.ServiceBookHandoffView sbView = serviceBookHandoffRepo
                .findByApplication_Id(applicationId)
                .map(LtcHandoffStatusResponse.ServiceBookHandoffView::from)
                .orElse(null);

        LtcHandoffStatusResponse.TadaHandoffView tadaView = tadaHandoffRepo
                .findByApplication_Id(applicationId)
                .map(LtcHandoffStatusResponse.TadaHandoffView::from)
                .orElse(null);

        return new LtcHandoffStatusResponse(sbView, tadaView);
    }

    /**
     * Checks whether TA/DA has acknowledged the handoff (meaning claims exist).
     * Returns true when the handoff is ACKNOWLEDGED — withdrawal must be blocked.
     */
    @Transactional(readOnly = true)
    public boolean isTadaAcknowledged(Long applicationId) {
        return tadaHandoffRepo.findByApplication_Id(applicationId)
                .map(h -> h.getHandoffStatus() == LtcHandoffStatus.ACKNOWLEDGED)
                .orElse(false);
    }

    // ---- Helper -------------------------------------------------------------

    private String buildSanctionRemarks(LtcSanctionLedger sanction) {
        StringBuilder sb = new StringBuilder("LTC sanctioned: ")
                .append(sanction.getEntitlementType());
        if (sanction.getBlockStartYear() != null) {
            sb.append(" block ").append(sanction.getBlockStartYear())
              .append("-").append(sanction.getBlockEndYear());
        }
        if (sanction.isCarryForward()) {
            sb.append(" (carry-forward)");
        }
        if (sanction.getJourneyFrom() != null) {
            sb.append("; journey: ").append(sanction.getJourneyFrom())
              .append(" to ").append(sanction.getJourneyTo());
        }
        return sb.toString();
    }
}
