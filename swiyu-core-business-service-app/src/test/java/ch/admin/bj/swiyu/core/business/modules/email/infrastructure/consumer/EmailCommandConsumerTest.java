package ch.admin.bj.swiyu.core.business.modules.email.infrastructure.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerException;
import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerExceptionInformation.Temporality;
import ch.admin.bj.swiyu.core.business.common.security.MessagingSecurityContext;
import ch.admin.bj.swiyu.core.business.modules.email.exceptions.MalformedEmailCommandException;
import ch.admin.bj.swiyu.core.business.modules.email.service.EmailCommandProcessor;
import ch.admin.bj.swiyu.messagetype.ti.TiSendEmailCommand;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class EmailCommandConsumerTest {

    private final EmailCommandProcessor processor = mock(EmailCommandProcessor.class);
    private final Acknowledgment ack = mock(Acknowledgment.class);
    private final TiSendEmailCommand command = mock(TiSendEmailCommand.class);
    private final EmailCommandConsumer consumer = new EmailCommandConsumer(
        processor,
        mock(MessagingSecurityContext.class)
    );

    @Test
    void processedCommandIsAcknowledged() {
        // WHEN
        consumer.receive(command, ack);

        // THEN
        verify(processor).process(command);
        verify(ack).acknowledge();
    }

    @Test
    void malformedCommandIsReportedAsPermanentWithCause() {
        // GIVEN
        var cause = new MalformedEmailCommandException("no payment ID");
        doThrow(cause).when(processor).process(command);

        // WHEN / THEN
        assertThatThrownBy(() -> consumer.receive(command, ack))
            .isInstanceOfSatisfying(MessageHandlerException.class, error -> {
                assertThat(error.getTemporality()).isEqualTo(Temporality.PERMANENT);
                assertThat(error.getErrorCode()).isEqualTo("EMAIL_COMMAND_MALFORMED");
            })
            .hasCause(cause);
        verify(ack, never()).acknowledge();
    }

    @Test
    void technicalErrorIsPropagatedForDefaultHandling() {
        // GIVEN
        var cause = new IllegalStateException("SMTP server unavailable");
        doThrow(cause).when(processor).process(command);

        // WHEN / THEN
        assertThatThrownBy(() -> consumer.receive(command, ack)).isSameAs(cause);
        verify(ack, never()).acknowledge();
    }
}
