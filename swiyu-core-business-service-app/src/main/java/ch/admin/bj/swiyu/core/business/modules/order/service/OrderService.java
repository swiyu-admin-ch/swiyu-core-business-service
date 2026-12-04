package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;

    /**
     * Deletes all orders of the business partner. Its payments reference the orders, so they have to be
     * deleted first.
     */
    @Transactional
    public void hardDeleteByPartnerId(UUID businessPartnerId) {
        log.info("Hard deleting all orders of business partner '{}'", businessPartnerId);
        orderRepository.deleteByBusinessPartnerId(businessPartnerId);
    }
}
