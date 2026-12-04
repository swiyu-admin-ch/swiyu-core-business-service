package ch.admin.bj.swiyu.core.business.modules.order.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    boolean existsByBusinessPartnerId(UUID businessPartnerId);

    void deleteByBusinessPartnerId(UUID businessPartnerId);
}
