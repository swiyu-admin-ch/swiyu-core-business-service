package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.consumer;

import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerException;
import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerExceptionInformation.Temporality;
import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessException;
import ch.admin.bj.swiyu.core.business.common.security.MessagingSecurityContext;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderSettledEventProcessor;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Provisions settled orders in the background. A domain error needs a person (e.g. the DID limit was reached after
 * ordering), so it is reported as PERMANENT: the error handling service keeps the message instead of retrying it,
 * and it can be sent again once the cause is fixed. Other errors keep the default handling.
 */
@Component
@RequiredArgsConstructor
public class OrderSettledEventConsumer {

    private final OrderSettledEventProcessor processor;
    private final MessagingSecurityContext messagingSecurityContext;

    @KafkaListener(topics = { TiOrderSettledEvent.TypeRef.DEFAULT_TOPIC })
    public void receive(TiOrderSettledEvent event, Acknowledgment ack) {
        messagingSecurityContext.setPreferredUser(event.getPublisher());
        try {
            processor.process(event);
        } catch (BusinessException e) {
            var payload = event.getPayload();
            var orderId = payload == null ? null : payload.getOrderId();
            var message = "Cannot provision settled order %s. Resolve the business error before retrying: %s".formatted(
                orderId,
                e.getMessage()
            );
            throw MessageHandlerException.builder()
                .temporality(Temporality.PERMANENT)
                .cause(e)
                .message(message)
                .errorCode(e.getErrorCode().name())
                .description(e.getMessage())
                .build();
        }
        ack.acknowledge();
    }
}
