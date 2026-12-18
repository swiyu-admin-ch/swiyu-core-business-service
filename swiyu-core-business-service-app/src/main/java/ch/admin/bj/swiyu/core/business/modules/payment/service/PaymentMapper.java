package ch.admin.bj.swiyu.core.business.modules.payment.service;

import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.payment.api.AmountDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentInitializationResponseDto;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentStatusDto;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Amount;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.Payment;
import ch.admin.bj.swiyu.core.business.modules.payment.domain.PaymentStatus;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Instant;
import lombok.experimental.UtilityClass;

@UtilityClass
public class PaymentMapper {

    public static PaymentInitializationResponseDto toResponseDto(Payment payment) {
        return PaymentInitializationResponseDto.builder()
            .paymentId(payment.getId())
            .businessPartnerId(payment.getBusinessPartnerId())
            .redirectUrl(toUrl(payment.getSaferpayRedirectUrl()))
            .build();
    }

    public static PaymentDto toPaymentDto(Payment payment) {
        return new PaymentDto(
            payment.getId(),
            payment.getBusinessPartnerId(),
            payment.getOrderId(),
            payment.getReferenceId(),
            toPaymentStatusDto(payment.getStatus()),
            toProductTypeDto(payment.getProduct()),
            payment.getReturnUrl(),
            payment.getStatus() == PaymentStatus.PENDING &&
                payment.getSaferpayExpiration() != null &&
                payment.getSaferpayExpiration().isAfter(Instant.now())
                ? payment.getSaferpayRedirectUrl()
                : null,
            payment.getPayedAt(),
            toAmountDto(payment.getAmount()),
            payment.getAuditMetadata().getCreatedAt(),
            payment.getAuditMetadata().getLastModifiedAt()
        );
    }

    public static PaymentStatus toPaymentStatus(PaymentStatusDto dto) {
        return switch (dto) {
            case PENDING -> PaymentStatus.PENDING;
            case FAILED -> PaymentStatus.FAILED;
            case SUCCEEDED -> PaymentStatus.SUCCEEDED;
        };
    }

    public static PaymentStatusDto toPaymentStatusDto(PaymentStatus status) {
        return switch (status) {
            case PENDING -> PaymentStatusDto.PENDING;
            case FAILED -> PaymentStatusDto.FAILED;
            case SUCCEEDED -> PaymentStatusDto.SUCCEEDED;
        };
    }

    private static AmountDto toAmountDto(Amount amount) {
        return new AmountDto(amount.getValue(), amount.getCurrency());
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

    private static URL toUrl(String url) {
        try {
            return URI.create(url).toURL();
        } catch (MalformedURLException | IllegalArgumentException e) {
            throw new IllegalStateException("Saferpay returned an invalid redirect URL: " + url, e);
        }
    }

    private record AuditPaymentDto(
        java.util.UUID id,
        java.util.UUID businessPartnerId,
        String referenceId,
        PaymentStatus status,
        ProductType product,
        Amount amount,
        String returnUrl,
        String saferpayToken,
        Instant saferpayExpiration,
        String saferpayRedirectUrl,
        String saferpayTransactionId,
        Instant payedAt,
        String holdername,
        String paymentMethod,
        Boolean liabilityShift
    ) {}
}
