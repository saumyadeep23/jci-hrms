package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.LateCondonationEvent;
import in.gov.jci.hrms.repository.LateCondonationEventRepository;
import org.springframework.stereotype.Component;

/** Append-only audit trail of the monthly late-attendance condonation workflow. */
@Component
public class LateCondonationAudit {
    private final LateCondonationEventRepository events;

    public LateCondonationAudit(LateCondonationEventRepository events) { this.events = events; }

    public void record(Long cycleId, Long batchId, Long recordId, String type, Long actor, Object oldState, Object newState, String detail) {
        events.save(new LateCondonationEvent(cycleId, batchId, recordId, type, actor, oldState == null ? null : oldState.toString(), newState == null ? null : newState.toString(), detail));
    }
}
