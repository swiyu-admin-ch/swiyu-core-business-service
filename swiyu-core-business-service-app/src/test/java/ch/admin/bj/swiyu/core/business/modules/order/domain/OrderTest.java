package ch.admin.bj.swiyu.core.business.modules.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderTest {

    @Test
    void unpaidOrderExpires() {
        var order = new Order(UUID.randomUUID(), UUID.randomUUID(), ProductType.TRUST_REGISTRATION, UUID.randomUUID());

        order.markAsExpired();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(order.getExpiredAt()).isNotNull();
    }

    @Test
    void settledOrderCannotExpire() {
        var order = new Order(UUID.randomUUID(), UUID.randomUUID(), ProductType.TRUST_REGISTRATION, UUID.randomUUID());
        order.settlePaid();

        assertThatThrownBy(order::markAsExpired)
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("SETTLED");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.SETTLED);
        assertThat(order.getExpiredAt()).isNull();
    }
}
