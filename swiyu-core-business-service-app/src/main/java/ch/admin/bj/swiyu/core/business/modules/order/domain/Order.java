package ch.admin.bj.swiyu.core.business.modules.order.domain;

import ch.admin.bj.swiyu.core.business.common.domain.AuditMetadata;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import com.google.common.annotations.VisibleForTesting;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * What a business partner ordered and whether it is settled. A payment is one attempt to pay for an
 * order; an order can have several. The lifecycle is PAYMENT_REQUIRED, then SETTLED (paid or free) or
 * EXPIRED. provisionedAt records that all effects of a settled order are done.
 */
@Entity
@Table(name = "\"order\"") // reserved word in SQL
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Order {

    @Embedded
    @Valid
    private final AuditMetadata auditMetadata = new AuditMetadata();

    @Id
    private UUID id;

    @Version
    private Long version;

    @NotNull
    private UUID businessPartnerId;

    @NotNull
    @Enumerated(EnumType.STRING)
    private ProductType productType;

    @NotNull
    @Enumerated(EnumType.STRING)
    private OrderStatus status;

    /** Only set on a free order. */
    @Enumerated(EnumType.STRING)
    private PaymentNotRequiredReason paymentNotRequiredReason;

    /** The trust onboarding submission a TRUST_REGISTRATION order pays for. */
    private UUID trustOnboardingSubmissionId;

    /** True once the order is settled by a successful payment; false for a free order. */
    private boolean paid;

    private Instant expiredAt;

    private Instant provisionedAt;

    protected Order() {
        // JPA
    }

    public Order(UUID id, UUID businessPartnerId, ProductType productType) {
        this.id = id;
        this.businessPartnerId = businessPartnerId;
        this.productType = productType;
        this.status = OrderStatus.PAYMENT_REQUIRED;
        this.paid = false;
    }

    /** Settles the order as paid, e.g. for demo data with a succeeded payment. */
    @VisibleForTesting
    public void settlePaid() {
        this.status = OrderStatus.SETTLED;
        this.paid = true;
    }
}
