package ch.admin.bj.swiyu.core.business.modules.order.service;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderStatusDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.PaymentNotRequiredReasonDto;
import ch.admin.bj.swiyu.core.business.modules.order.domain.Order;
import ch.admin.bj.swiyu.core.business.modules.order.domain.OrderStatus;
import ch.admin.bj.swiyu.core.business.modules.order.domain.PaymentNotRequiredReason;
import lombok.experimental.UtilityClass;

@UtilityClass
public class OrderMapper {

    public static OrderDto toOrderDto(Order order) {
        return new OrderDto(
            order.getId(),
            order.getBusinessPartnerId(),
            toProductTypeDto(order.getProductType()),
            toOrderStatusDto(order.getStatus()),
            toPaymentNotRequiredReasonDto(order.getPaymentNotRequiredReason()),
            order.getTrustOnboardingSubmissionId(),
            order.isPaid(),
            order.getExpiredAt(),
            order.getProvisionedAt(),
            order.getAuditMetadata().getCreatedAt(),
            order.getAuditMetadata().getLastModifiedAt()
        );
    }

    public static ProductType toProductType(ProductTypeDto dto) {
        return switch (dto) {
            case BASE_REGISTRATION -> ProductType.BASE_REGISTRATION;
            case ADDITIONAL_DID -> ProductType.ADDITIONAL_DID;
            case TRUST_REGISTRATION -> ProductType.TRUST_REGISTRATION;
        };
    }

    public static ProductTypeDto toProductTypeDto(ProductType type) {
        return switch (type) {
            case BASE_REGISTRATION -> ProductTypeDto.BASE_REGISTRATION;
            case ADDITIONAL_DID -> ProductTypeDto.ADDITIONAL_DID;
            case TRUST_REGISTRATION -> ProductTypeDto.TRUST_REGISTRATION;
        };
    }

    public static OrderStatus toOrderStatus(OrderStatusDto dto) {
        return switch (dto) {
            case PAYMENT_REQUIRED -> OrderStatus.PAYMENT_REQUIRED;
            case SETTLED -> OrderStatus.SETTLED;
            case EXPIRED -> OrderStatus.EXPIRED;
        };
    }

    public static OrderStatusDto toOrderStatusDto(OrderStatus status) {
        return switch (status) {
            case PAYMENT_REQUIRED -> OrderStatusDto.PAYMENT_REQUIRED;
            case SETTLED -> OrderStatusDto.SETTLED;
            case EXPIRED -> OrderStatusDto.EXPIRED;
        };
    }

    public static PaymentNotRequiredReason toPaymentNotRequiredReason(PaymentNotRequiredReasonDto dto) {
        return switch (dto) {
            case GOVERNMENTAL -> PaymentNotRequiredReason.GOVERNMENTAL;
            case PAYMENT_DISABLED -> PaymentNotRequiredReason.PAYMENT_DISABLED;
            case RENEWAL -> PaymentNotRequiredReason.RENEWAL;
        };
    }

    /** Null when the order has to be paid. */
    public static PaymentNotRequiredReasonDto toPaymentNotRequiredReasonDto(PaymentNotRequiredReason reason) {
        if (reason == null) {
            return null;
        }
        return switch (reason) {
            case GOVERNMENTAL -> PaymentNotRequiredReasonDto.GOVERNMENTAL;
            case PAYMENT_DISABLED -> PaymentNotRequiredReasonDto.PAYMENT_DISABLED;
            case RENEWAL -> PaymentNotRequiredReasonDto.RENEWAL;
        };
    }
}
