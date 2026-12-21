package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.consumer;

import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerException;
import ch.admin.bit.jeap.messaging.avro.errorevent.MessageHandlerExceptionInformation.Temporality;
import ch.admin.bj.swiyu.core.business.common.security.MessagingSecurityContext;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.core.business.modules.order.service.PaymentSucceededEventProcessor;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PaymentSucceededEventConsumer {

    /** Error code under which the error handling service lists payments that could not settle their order. */
    static final String ERROR_CODE = "PAYMENT_NOT_DELIVERABLE";

    private final PaymentSucceededEventProcessor processor;
    private final MessagingSecurityContext messagingSecurityContext;

    @KafkaListener(topics = { TiPaymentSucceededEvent.TypeRef.DEFAULT_TOPIC })
    public void receive(TiPaymentSucceededEvent event, Acknowledgment ack) {
        messagingSecurityContext.setPreferredUser(event.getPublisher());
        try {
            processor.process(event);
        } catch (OrderNotSettleableException e) {
            throw MessageHandlerException.builder()
                .temporality(Temporality.PERMANENT)
                .cause(e)
                .message(e.getMessage())
                .errorCode(ERROR_CODE)
                .description(e.getMessage())
                .build();
        }
        ack.acknowledge();
    }
}
