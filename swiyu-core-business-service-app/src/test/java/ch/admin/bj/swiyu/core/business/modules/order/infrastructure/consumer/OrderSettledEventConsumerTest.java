package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerException;
import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerExceptionInformation.Temporality;
import ch.admin.bj.swiyu.core.business.common.security.MessagingSecurityContext;
import ch.admin.bj.swiyu.core.business.modules.identifier.exceptions.DidLimitExceededException;
import ch.admin.bj.swiyu.core.business.modules.order.domain.event.TiOrderSettledEventBuilder;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderSettledEventProcessor;
import ch.admin.bj.swiyu.core.business.modules.trust.exceptions.SubmissionNotSubmittableException;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class OrderSettledEventConsumerTest {

    private final OrderSettledEventProcessor processor = mock(OrderSettledEventProcessor.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final TiOrderSettledEvent event = mock(TiOrderSettledEvent.class);
    private final OrderSettledEventConsumer consumer = new OrderSettledEventConsumer(
        processor,
        mock(MessagingSecurityContext.class)
    );

    @Test
    void provisionedOrder_isAcknowledged() {
        consumer.receive(event, ack);

        verify(processor).process(event);
        verify(ack).acknowledge();
    }

    @Test
    void didLimitExceeded_isReportedAsPermanent_withTheDomainErrorAsCause() {
        var orderId = UUID.randomUUID();
        var settledEvent = TiOrderSettledEventBuilder.create().orderId(orderId).build();
        var cause = new DidLimitExceededException("IDENTIFIER_ENTRY", 10);
        doThrow(cause).when(processor).process(settledEvent);

        assertThatThrownBy(() -> consumer.receive(settledEvent, ack))
            .isInstanceOfSatisfying(MessageHandlerException.class, e -> {
                assertThat(e.getTemporality()).isEqualTo(Temporality.PERMANENT);
                assertThat(e.getErrorCode()).isEqualTo("DID_LIMIT_EXCEEDED");
                assertThat(e.getMessage()).contains(orderId.toString(), "Resolve the business error before retrying");
                assertThat(e.getDescription()).isEqualTo(cause.getMessage());
            })
            .hasCause(cause);
        verify(ack, never()).acknowledge();
    }

    @Test
    void submissionNotSubmittable_isReportedAsPermanent() {
        doThrow(new SubmissionNotSubmittableException("timed out")).when(processor).process(event);

        assertThatThrownBy(() -> consumer.receive(event, ack)).isInstanceOfSatisfying(
            MessageHandlerException.class,
            e -> {
                assertThat(e.getTemporality()).isEqualTo(Temporality.PERMANENT);
                assertThat(e.getErrorCode()).isEqualTo("SUBMISSION_NOT_SUBMITTABLE");
            }
        );
    }

    @Test
    void technicalError_keepsTheDefaultHandling() {
        var cause = new IllegalStateException("database down");
        doThrow(cause).when(processor).process(event);

        assertThatThrownBy(() -> consumer.receive(event, ack)).isSameAs(cause);
        verify(ack, never()).acknowledge();
    }
}
