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
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.core.business.modules.order.service.PaymentSucceededEventProcessor;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class PaymentSucceededEventConsumerTest {

    private final PaymentSucceededEventProcessor processor = mock(PaymentSucceededEventProcessor.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final TiPaymentSucceededEvent event = mock(TiPaymentSucceededEvent.class);
    private final PaymentSucceededEventConsumer consumer = new PaymentSucceededEventConsumer(
        processor,
        mock(MessagingSecurityContext.class)
    );

    @Test
    void processedPaymentIsAcknowledged() {
        // WHEN
        consumer.receive(event, ack);

        // THEN
        verify(processor).process(event);
        verify(ack).acknowledge();
    }

    @Test
    void refusedPaymentIsReportedAsPermanentWithCause() {
        // GIVEN
        var cause = new OrderNotSettleableException("order expired");
        doThrow(cause).when(processor).process(event);

        // WHEN / THEN
        assertThatThrownBy(() -> consumer.receive(event, ack))
            .isInstanceOfSatisfying(MessageHandlerException.class, error -> {
                assertThat(error.getTemporality()).isEqualTo(Temporality.PERMANENT);
                assertThat(error.getErrorCode()).isEqualTo("PAYMENT_NOT_DELIVERABLE");
            })
            .hasCause(cause);
        verify(ack, never()).acknowledge();
    }

    @Test
    void technicalErrorIsPropagatedForDefaultHandling() {
        // GIVEN
        var cause = new IllegalStateException("database unavailable");
        doThrow(cause).when(processor).process(event);

        // WHEN / THEN
        assertThatThrownBy(() -> consumer.receive(event, ack)).isSameAs(cause);
        verify(ack, never()).acknowledge();
    }
}
