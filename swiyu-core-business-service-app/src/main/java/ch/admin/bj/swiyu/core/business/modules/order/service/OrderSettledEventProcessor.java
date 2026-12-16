package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bit.jeap.messaging.idempotence.messagehandler.IdempotentMessageHandler;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provisions the order of a TiOrderSettledEvent. The idempotence record is written in the same transaction, so a
 * failed provisioning is rolled back with it and the message can be sent again.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderSettledEventProcessor {

    private final OrderService orderService;

    @Transactional
    @IdempotentMessageHandler
    public void process(TiOrderSettledEvent event) {
        if (event.getPayload() == null) {
            var eventId = event.getIdentity() != null ? event.getIdentity().getEventId() : null;
            log.error("Received TiOrderSettledEvent with eventId {} which has no payload", eventId);
            return;
        }
        var orderId = UUID.fromString(event.getPayload().getOrderId().toString());
        log.info("Processing TiOrderSettledEvent for order '{}'", orderId);
        orderService.provisionOrder(orderId);
    }
}
