package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bit.jeap.messaging.idempotence.messagehandler.IdempotentMessageHandler;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.messagetype.ti.TiPaymentSucceededEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class PaymentSucceededEventProcessor {

    private final OrderService orderService;

    @Transactional
    @IdempotentMessageHandler
    public void process(TiPaymentSucceededEvent event) {
        if (event.getPayload() == null || event.getPayload().getPaymentId() == null) {
            throw new OrderNotSettleableException("PaymentSucceeded event has no payment ID.");
        }
        orderService.settleOrderPaid(event.getPayload().getPaymentId());
    }
}
