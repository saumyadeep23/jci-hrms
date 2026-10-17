package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.PostMovementEvent;
import in.gov.jci.hrms.entity.PostMovementEventConsumption;
import in.gov.jci.hrms.exception.BusinessRuleViolationException;
import in.gov.jci.hrms.repository.PostMovementEventConsumptionRepository;
import in.gov.jci.hrms.repository.PostMovementEventRepository;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class Post09MovementEventProcessorTest {
    private final PostMovementEventRepository events = mock(PostMovementEventRepository.class);
    private final PostMovementEventConsumptionRepository consumptions = mock(PostMovementEventConsumptionRepository.class);
    private final Post09MovementEventProcessor processor = new Post09MovementEventProcessor(events, consumptions);

    @Test void processesEffectiveEventOnceWithStableConsumerKey() {
        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getId()).thenReturn(44L); when(event.getEventType()).thenReturn("EFFECTIVE");
        when(events.findById(44L)).thenReturn(Optional.of(event));
        when(consumptions.findByMovementEvent_IdAndConsumerCode(44L, Post09MovementEventProcessor.CONSUMER_CODE)).thenReturn(Optional.empty());
        when(consumptions.save(any())).thenAnswer(i -> i.getArgument(0));
        when(consumptions.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        PostMovementEventConsumption result = processor.process(44L);
        assertThat(result.getStatus()).isEqualTo("PROCESSED");
        assertThat(result.getIdempotencyKey()).isEqualTo("POST_09_PAYROLL_LEAVE:event:44");
    }

    @Test void replayOfProcessedEventDoesNotWriteAgain() {
        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getId()).thenReturn(44L); when(event.getEventType()).thenReturn("EFFECTIVE");
        PostMovementEventConsumption done = new PostMovementEventConsumption(event, Post09MovementEventProcessor.CONSUMER_CODE); done.markProcessed();
        when(events.findById(44L)).thenReturn(Optional.of(event));
        when(consumptions.findByMovementEvent_IdAndConsumerCode(44L, Post09MovementEventProcessor.CONSUMER_CODE)).thenReturn(Optional.of(done));
        assertThat(processor.process(44L)).isSameAs(done);
        verify(consumptions, never()).saveAndFlush(any());
    }

    @Test void rejectsNonEffectiveEvent() {
        PostMovementEvent event = mock(PostMovementEvent.class);
        when(event.getEventType()).thenReturn("SUBMITTED"); when(events.findById(44L)).thenReturn(Optional.of(event));
        assertThatThrownBy(() -> processor.process(44L)).isInstanceOf(BusinessRuleViolationException.class);
    }
}
