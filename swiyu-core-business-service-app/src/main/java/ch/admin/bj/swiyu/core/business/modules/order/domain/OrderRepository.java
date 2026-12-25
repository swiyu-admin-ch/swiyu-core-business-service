package ch.admin.bj.swiyu.core.business.modules.order.domain;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.querydsl.ListQuerydslPredicateExecutor;

public interface OrderRepository extends JpaRepository<Order, UUID>, ListQuerydslPredicateExecutor<Order> {
    boolean existsByBusinessPartnerId(UUID businessPartnerId);

    boolean existsByBusinessPartnerIdAndStatus(UUID businessPartnerId, OrderStatus status);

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

    void deleteByBusinessPartnerId(UUID businessPartnerId);
}
