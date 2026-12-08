package ch.admin.bj.swiyu.core.business.modules.order.domain.publisher;

import static net.logstash.logback.argument.StructuredArguments.kv;

import ch.admin.bit.jeap.messaging.transactionaloutbox.outbox.TransactionalOutbox;
import ch.admin.bj.swiyu.core.business.modules.order.domain.event.TiOrderSettledEventBuilder;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import ch.admin.bj.swiyu.messagetype.ti.common.BeanReferenceMessageKey;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@AllArgsConstructor
@Slf4j
public class OrderEventPublisher {

    private final TransactionalOutbox outbox;

    /**
     * Announces a settled order, so its provisioning starts. An order is settled once, so its id is the idempotence id
     * and a redelivery is recognized.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishOrderSettledEvent(@NonNull UUID orderId) {
        var event = TiOrderSettledEventBuilder.create().idempotenceId(orderId.toString()).orderId(orderId).build();
        var topicName = TiOrderSettledEvent.TypeRef.DEFAULT_TOPIC;
        var key = BeanReferenceMessageKey.newBuilder()
            .setNamespace(TiOrderSettledEvent.TypeRef.SYSTEM_NAME)
            .setName(topicName)
            .setId(orderId.toString())
            .build();
        log.info("Publishing to topic {}", kv("topic", topicName));
        outbox.sendMessage(event, key, topicName);
    }
}
