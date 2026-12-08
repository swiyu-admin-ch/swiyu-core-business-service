package ch.admin.bj.swiyu.core.business.modules.order.domain;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import com.querydsl.core.types.dsl.BooleanExpression;
import lombok.experimental.UtilityClass;

/** Conditions on orders that are used in more than one query, so they are defined once. */
@UtilityClass
public class OrderPredicates {

    /**
     * An open order: PAYMENT_REQUIRED, or SETTLED and not yet provisioned. A settled TRUST_REGISTRATION order is never
     * open, as defined in the feature specification: it stays with its submission, which is reviewed instead.
     */
    public static BooleanExpression isOpen() {
        var order = QOrder.order;
        return order.status
            .eq(OrderStatus.PAYMENT_REQUIRED)
            .or(
                order.status
                    .eq(OrderStatus.SETTLED)
                    .and(order.provisionedAt.isNull())
                    .and(order.productType.ne(ProductType.TRUST_REGISTRATION))
            );
    }
}
