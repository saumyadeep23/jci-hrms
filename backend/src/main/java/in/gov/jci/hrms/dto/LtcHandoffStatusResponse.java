package in.gov.jci.hrms.dto;

import in.gov.jci.hrms.entity.LtcServiceBookHandoff;
import in.gov.jci.hrms.entity.LtcTadaHandoff;

import java.time.Instant;
import java.time.LocalDate;

public record LtcHandoffStatusResponse(
        ServiceBookHandoffView serviceBook,
        TadaHandoffView tada
) {
    public record ServiceBookHandoffView(
            Long id,
            Long sanctionId,
            String status,
            String sanctionReference,
            LocalDate eventDate,
            Long serviceBookEventId,
            String failureReason,
            Instant createdAt
    ) {
        public static ServiceBookHandoffView from(LtcServiceBookHandoff h) {
            return new ServiceBookHandoffView(
                    h.getId(),
                    h.getSanction().getId(),
                    h.getHandoffStatus().name(),
                    h.getLtcSanctionReference(),
                    h.getLtcEventDate(),
                    h.getServiceBookEvent() != null ? h.getServiceBookEvent().getId() : null,
                    h.getFailureReason(),
                    h.getCreatedAt()
            );
        }
    }

    public record TadaHandoffView(
            Long id,
            Long sanctionId,
            String status,
            String sanctionReference,
            String taEntitlementClass,
            Integer daEntitlementDays,
            String cancellationStatus,
            Instant acknowledgedAt,
            Instant createdAt
    ) {
        public static TadaHandoffView from(LtcTadaHandoff h) {
            return new TadaHandoffView(
                    h.getId(),
                    h.getSanction().getId(),
                    h.getHandoffStatus().name(),
                    h.getSanctionReference(),
                    h.getTaEntitlementClass(),
                    h.getDaEntitlementDays(),
                    h.getCancellationStatus(),
                    h.getAcknowledgedAt(),
                    h.getCreatedAt()
            );
        }
    }
}
