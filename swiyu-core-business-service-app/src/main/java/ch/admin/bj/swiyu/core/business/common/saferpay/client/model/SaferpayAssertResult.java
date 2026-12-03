package ch.admin.bj.swiyu.core.business.common.saferpay.client.model;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record SaferpayAssertResult(@NotNull SaferpayTransaction transaction, SaferpayLiability liability) {
    public String getPaymentMethod() {
        return transaction.getPaymentMethod();
    }

    public String getTransactionId() {
        return transaction.transactionId();
    }

    public String getCardHolderName() {
        return transaction.getCardHolderName();
    }

    public record SaferpayLiability(boolean liabilityShift) {}

    public record SaferpayBrand(String paymentMethod) {}

    public record SaferpayAmount(long value, String currencyCode) {}

    public record SaferpayPaymentMeans(SaferpayBrand brand, String cardHolderName) {}

    public record SaferpayTransaction(
        @NotNull String transactionId,
        String status,
        String type,
        SaferpayAmount amount,
        String currencyCode,
        Instant date,
        String orderId,
        String acquirerName,
        SaferpayPaymentMeans paymentMeans
    ) {
        public String getPaymentMethod() {
            return paymentMeans != null && paymentMeans.brand() != null
                ? paymentMeans.brand().paymentMethod()
                : "UNKNOWN";
        }

        public String getCardHolderName() {
            return paymentMeans != null ? paymentMeans.cardHolderName() : null;
        }

        public boolean isPending() {
            return SaferpayTransactionStatus.PENDING.equals(status);
        }

        public boolean isAuthorized() {
            return SaferpayTransactionStatus.AUTHORIZED.equals(status);
        }

        public boolean isCaptured() {
            return SaferpayTransactionStatus.CAPTURED.equals(status);
        }
    }

    public boolean hasLiabilityShift() {
        return liability() != null && liability().liabilityShift();
    }
}
