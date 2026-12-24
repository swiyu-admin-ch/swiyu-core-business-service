package ch.admin.bj.swiyu.core.business.modules.dataimport.domain;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lombok.experimental.UtilityClass;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Demo payments. Kept apart from DemoData because DemoData has to stay in sync with TMS, which knows no payments.
 */
@UtilityClass
public class DemoPaymentData {

    /** Used when no allowed return origin is configured, i.e. while the payment feature is disabled. */
    public static final String FALLBACK_RETURN_ORIGIN = "http://localhost:8200";

    public static final List<DemoPayment> PAYMENTS = List.of(
        // every demo order was paid, some after a failed first attempt
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f01"),
            DemoOrderData.TRUST_ONBOARDING_RE_VERIFICATION,
            "P-DE000001",
            DemoPayment.DemoPaymentStatus.FAILED,
            null
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f02"),
            DemoOrderData.TRUST_ONBOARDING_RE_VERIFICATION,
            "P-DE000002",
            DemoPayment.DemoPaymentStatus.SUCCEEDED,
            Instant.now().minus(3, ChronoUnit.DAYS)
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f03"),
            DemoOrderData.VERIFIED_NO_PROTECTED_VERIFICATION,
            "P-DE000003",
            DemoPayment.DemoPaymentStatus.SUCCEEDED,
            Instant.now().minus(30, ChronoUnit.DAYS)
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f04"),
            DemoOrderData.WANTS_TO_BE_TRUSTED,
            "P-DE000004",
            DemoPayment.DemoPaymentStatus.FAILED,
            null
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f06"),
            DemoOrderData.WANTS_TO_BE_TRUSTED,
            "P-DE000006",
            DemoPayment.DemoPaymentStatus.SUCCEEDED,
            Instant.now().minus(10, ChronoUnit.DAYS)
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f05"),
            DemoOrderData.BASE_ONBOARDING_ONLY,
            "P-DE000005",
            DemoPayment.DemoPaymentStatus.FAILED,
            null
        ),
        new DemoPayment(
            UUID.fromString("5d0c6a1e-3f7b-4c2a-9e8d-1b2c3d4e5f07"),
            DemoOrderData.BASE_ONBOARDING_ONLY,
            "P-DE000007",
            DemoPayment.DemoPaymentStatus.SUCCEEDED,
            Instant.now().minus(5, ChronoUnit.DAYS)
        )
    );

    public static String returnUrl(String returnOrigin, UUID paymentId) {
        return UriComponentsBuilder.fromUriString(returnOrigin)
            .pathSegment("ui", "payment", paymentId.toString())
            .build()
            .toUriString();
    }

    /** All demo payments are for product BASE_REGISTRATION. */
    public record DemoPayment(
        @NotNull UUID id,
        @NotNull DemoOrderData.DemoOrder order,
        @NotNull String referenceId,
        @NotNull DemoPaymentStatus status,
        Instant payedAt
    ) {
        public UUID businessPartnerId() {
            return order.businessPartnerId();
        }

        public enum DemoPaymentStatus {
            FAILED,
            SUCCEEDED,
        }
    }
}
