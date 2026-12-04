package ch.admin.bj.swiyu.core.business.test;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import java.util.UUID;
import lombok.experimental.UtilityClass;

@UtilityClass
public class PaymentTestData {

    /** A PENDING base registration payment of the order. */
    public static Payment pendingPayment(UUID businessPartnerId, UUID orderId, String referenceId) {
        return new Payment(
            UUID.randomUUID(),
            businessPartnerId,
            orderId,
            referenceId,
            ProductType.BASE_REGISTRATION,
            Amount.chf(15_000),
            "https://portal.example.local/callback"
        );
    }
}
