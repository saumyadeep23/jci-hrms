package in.gov.jci.hrms.service;
import in.gov.jci.hrms.entity.PostMovementEvent;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.PostMovementEventConsumptionRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records completion of the POST-09 payroll/leave reconciliation consumer exactly once per EFFECTIVE event. */
@Service
@Transactional(readOnly = true)
public class Post09MovementEventProcessor {
    public static final String CONSUMER_CODE = "POST_09_PAYROLL_LEAVE";
    private final PostMovementEventRepository events;
    private final PostMovementEventConsumptionRepository consumptions;
    public Post09MovementEventProcessor(PostMovementEventRepository events, PostMovementEventConsumptionRepository consumptions) { this.events = events; this.consumptions = consumptions; }
    @Transactional
    public PostMovementEventConsumption process(Long eventId) {
        PostMovementEvent event = events.findById(eventId).orElseThrow(() -> new MasterDataNotFoundException("PostMovementEvent", eventId));
        if (!"EFFECTIVE".equals(event.getEventType())) throw new BusinessRuleViolationException("POST-09 consumes only EFFECTIVE movement events");
        PostMovementEventConsumption consumption = consumptions.findByMovementEvent_IdAndConsumerCode(eventId, CONSUMER_CODE)
                .orElseGet(() -> consumptions.save(new PostMovementEventConsumption(event, CONSUMER_CODE)));
        if ("PROCESSED".equals(consumption.getStatus())) return consumption;
        // Incumbency is already committed by POST-07. This durable acknowledgement makes replay safe
        // while existing payroll_movement_inputs remains the sole payroll day-split source.
        consumption.markProcessed();
        return consumptions.saveAndFlush(consumption);
    }
}
