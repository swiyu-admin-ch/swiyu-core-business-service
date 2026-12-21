package ch.admin.bj.swiyu.core.business.modules.order.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import ch.admin.bj.swiyu.core.business.modules.order.domain.publisher.OrderEventPublisher;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.OrderNotSettleableException;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentStatusDto;
import ch.admin.bj.swiyu.core.business.modules.payment.service.PaymentService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Settlement cases that the database constraints make unreachable in an integration test. */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    OrderEventPublisher orderEventPublisher;

    @Mock
    PaymentService paymentService;

    @InjectMocks
    OrderService orderService;

    @Test
    void settleOrderPaid_paymentOfUnknownOrder_isRefused() {
        // GIVEN a succeeded payment that references an order that does not exist
        var paymentId = UUID.randomUUID();
        var orderId = UUID.randomUUID();
        when(paymentService.getPayment(paymentId)).thenReturn(
            new PaymentDto(
                paymentId,
                UUID.randomUUID(),
                orderId,
                "P-73960003",
                PaymentStatusDto.SUCCEEDED,
                ProductTypeDto.ADDITIONAL_DID,
                "https://portal.example.local/callback",
                null,
                Instant.now(),
                null,
                Instant.now(),
                Instant.now()
            )
        );
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertThatThrownBy(() -> orderService.settleOrderPaid(paymentId))
            .isInstanceOf(OrderNotSettleableException.class)
            .hasMessageContaining("references unknown order");
        verify(orderEventPublisher, never()).publishOrderSettledEvent(any());
    }
}
