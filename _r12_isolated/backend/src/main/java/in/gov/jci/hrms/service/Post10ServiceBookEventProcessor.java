package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.Employee;
import in.gov.jci.hrms.entity.EmployeeServiceBook;
import in.gov.jci.hrms.entity.PostMaster;
import in.gov.jci.hrms.entity.PostMovementEvent;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import in.gov.jci.hrms.entity.PostMovementType;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.exception.MasterDataNotFoundException;
import in.gov.jci.hrms.repository.EmployeeRepository;
import in.gov.jci.hrms.repository.EmployeeServiceBookRepository;
import in.gov.jci.hrms.repository.PostMasterRepository;
import in.gov.jci.hrms.repository.PostMovementEventConsumptionRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * POST-10 e-Service Book consumer: when a POST-07 movement becomes EFFECTIVE, writes one
 * {@link EmployeeServiceBook} entry capturing the appointment/transfer/release/charge event
 * with post code, title, location, effective date and order reference, as required by P7 §4.5.
 *
 * <p>Uses the V148 {@code post_movement_event_consumptions} ledger for idempotency: a replayed
 * call for an already-PROCESSED event returns the existing consumption row without creating a
 * duplicate service-book entry.
 *
 * <p>Pay data is deliberately omitted — that is the POST-09 (payroll/leave) consumer's domain.
 * The incumbency fact (who holds the post) is not duplicated here per the "do not duplicate the
 * incumbency ledger" principle in §4.5.
 *
 * <p>Post details are resolved via {@link PostMasterRepository#findByIdWithAssociations(Long)}
 * using the event's pre-stored {@code sourcePostId}/{@code destPostId} columns rather than
 * navigating the lazy {@code request.sourcePost} association chain.
 */
@Service
@Transactional(readOnly = true)
public class Post10ServiceBookEventProcessor {

    public static final String CONSUMER_CODE = "POST_10_SERVICE_BOOK";

    private final PostMovementEventRepository events;
    private final PostMovementEventConsumptionRepository consumptions;
    private final EmployeeRepository employeeRepository;
    private final EmployeeServiceBookRepository serviceBookRepository;
    private final PostMasterRepository postMasterRepository;

    public Post10ServiceBookEventProcessor(PostMovementEventRepository events,
                                            PostMovementEventConsumptionRepository consumptions,
                                            EmployeeRepository employeeRepository,
                                            EmployeeServiceBookRepository serviceBookRepository,
                                            PostMasterRepository postMasterRepository) {
        this.events = events;
        this.consumptions = consumptions;
        this.employeeRepository = employeeRepository;
        this.serviceBookRepository = serviceBookRepository;
        this.postMasterRepository = postMasterRepository;
    }

    @Transactional
    public PostMovementEventConsumption process(Long eventId) {
        PostMovementEvent event = events.findById(eventId)
                .orElseThrow(() -> new MasterDataNotFoundException("PostMovementEvent", eventId));
        if (!"EFFECTIVE".equals(event.getEventType())) {
            throw new BusinessRuleViolationException(
                    "POST-10 consumes only EFFECTIVE movement events; got: " + event.getEventType());
        }

        PostMovementEventConsumption consumption = consumptions
                .findByMovementEvent_IdAndConsumerCode(eventId, CONSUMER_CODE)
                .orElseGet(() -> consumptions.save(new PostMovementEventConsumption(event, CONSUMER_CODE)));

        if ("PROCESSED".equals(consumption.getStatus())) {
            return consumption;
        }

        writeServiceBookEntry(event);

        consumption.markProcessed();
        return consumptions.saveAndFlush(consumption);
    }

    private void writeServiceBookEntry(PostMovementEvent event) {
        PostMovementType movementType = event.getRequest().getMovementType();
        Employee employee = employeeRepository.findById(event.getEmployeeId())
                .orElseThrow(() -> new MasterDataNotFoundException("Employee", event.getEmployeeId()));

        Long relevantPostId = resolveRelevantPostId(movementType, event);
        PostMaster relevantPost = relevantPostId != null
                ? postMasterRepository.findByIdWithAssociations(relevantPostId).orElse(null)
                : null;

        String eventType = mapEventType(movementType);
        EmployeeServiceBook entry = new EmployeeServiceBook(employee, event.getEffectiveDate(), eventType);
        entry.setOrderNumber(event.getRequest().getOrderReference());
        entry.setOrderDate(event.getRequest().getOrderDate());
        entry.setMigrated(false);

        if (relevantPost != null) {
            entry.setDepartment(relevantPost.getDepartment());
            entry.setDesignation(relevantPost.getDesignation());
            entry.setRegionalOffice(relevantPost.getRegionalOffice());
            entry.setEventDescription(buildPostDescription(relevantPost));
        }

        serviceBookRepository.save(entry);
    }

    /** For RELEASE the relevant location context is the source (vacated) post; for all other types it is the destination. */
    private Long resolveRelevantPostId(PostMovementType movementType, PostMovementEvent event) {
        return movementType == PostMovementType.RELEASE ? event.getSourcePostId() : event.getDestPostId();
    }

    private String mapEventType(PostMovementType type) {
        return switch (type) {
            case JOINING_POSTING  -> "POST_APPOINTMENT";
            case TRANSFER         -> "POST_TRANSFER";
            case PROMOTION        -> "POST_PROMOTION";
            case RELEASE          -> "POST_RELEASE";
            case ADDITIONAL_CHARGE -> "POST_ADDITIONAL_CHARGE";
            case ACTING           -> "POST_ACTING";
            case LOOK_AFTER       -> "POST_LOOK_AFTER";
        };
    }

    private String buildPostDescription(PostMaster post) {
        String code = post.getBusinessPostCode() != null ? post.getBusinessPostCode() : post.getPostCode();
        return code + " — " + post.getTitle();
    }
}
