package ch.admin.bj.swiyu.core.business.modules.order.domain;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.querydsl.ListQuerydslPredicateExecutor;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, UUID>, ListQuerydslPredicateExecutor<Order> {
    boolean existsByBusinessPartnerId(UUID businessPartnerId);

    /** The open orders of a partner and product, newest first. See {@link OrderPredicates#isOpen()}. */
    default List<Order> findOpenOrders(UUID businessPartnerId, ProductType productType) {
        var order = QOrder.order;
        return findAll(
            order.businessPartnerId
                .eq(businessPartnerId)
                .and(order.productType.eq(productType))
                .and(OrderPredicates.isOpen()),
            Sort.by(Sort.Direction.DESC, "auditMetadata.createdAt")
        );
    }

    /** The order of a trust submission that has not expired; a submission has at most one. */
    Optional<Order> findFirstByTrustOnboardingSubmissionIdAndStatusNot(
        UUID trustOnboardingSubmissionId,
        OrderStatus status
    );

    /**
     * Serializes placing orders of one partner and product until the transaction ends. Needed because a free order
     * is SETTLED at once, which the unique index on PAYMENT_REQUIRED does not cover.
     */
    @Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(:key, 0))", nativeQuery = true)
    int lockForPlacingOrder(@Param("key") String key);

    void deleteByBusinessPartnerId(UUID businessPartnerId);
}
