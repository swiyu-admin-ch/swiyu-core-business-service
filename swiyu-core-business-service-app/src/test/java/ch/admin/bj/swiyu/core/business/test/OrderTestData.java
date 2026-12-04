package ch.admin.bj.swiyu.core.business.test;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import java.util.UUID;
import lombok.experimental.UtilityClass;

@UtilityClass
public class OrderTestData {

    /** An open base registration order. Every payment needs one: payment.order_id is a foreign key. */
    public static Order baseRegistrationOrder(UUID businessPartnerId) {
        return new Order(UUID.randomUUID(), businessPartnerId, ProductType.BASE_REGISTRATION);
    }

    /**
     * Saves a new business partner with an open base registration order. For tests that need several PENDING
     * payments: only one is allowed per partner and product.
     */
    public static Order savedOrderOfNewPartner(TestRepositories repos) {
        var partnerId = UUID.randomUUID();
        repos.businessPartner.saveAndFlush(BusinessEntityTestData.businessPartnerOfTypeBusiness(partnerId));
        return repos.order.saveAndFlush(baseRegistrationOrder(partnerId));
    }
}
