package ch.admin.bj.swiyu.core.business.modules.order.infrastructure.web;

import ch.admin.bj.swiyu.core.business.common.api.ApiErrorDto;
import ch.admin.bj.swiyu.core.business.common.api.ProductTypeDto;
import ch.admin.bj.swiyu.core.business.common.security.RequireActiveBusinessPartnerValidator;
import ch.admin.bj.swiyu.core.business.modules.order.api.InitiateOrderPaymentRequestDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.OrderFilterDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.PlaceOrderRequestDto;
import ch.admin.bj.swiyu.core.business.modules.order.api.ProductOfferDto;
import ch.admin.bj.swiyu.core.business.modules.order.exceptions.ProductNotAvailableException;
import ch.admin.bj.swiyu.core.business.modules.order.service.OrderService;
import ch.admin.bj.swiyu.core.business.modules.payment.api.PaymentDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springdoc.core.annotations.ParameterObject;
import org.springdoc.core.converters.models.PageableAsQueryParam;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@Tag(name = "Order", description = "Order API")
@RequestMapping("/api/v2/internal/order/business-partners/{businessPartnerId}")
class OrderInternalController {

    private static final String OPEN_ORDER_CONSTRAINT = "order_bp_product_open_key";
    private static final String TRUST_SUBMISSION_ORDER_CONSTRAINT = "order_submission_not_expired_key";

    private final OrderService orderService;
    private final RequireActiveBusinessPartnerValidator requireActiveBusinessPartnerValidator;

    @GetMapping("/product-offer")
    @PreAuthorize("hasRoleForPartner('order','read', #businessPartnerId.toString())")
    @Operation(summary = "Whether the business partner can order the product now and whether it has to be paid.")
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "trustOnboardingSubmissionId is missing for TRUST_REGISTRATION. Possible error codes: BUSINESS_DATA_INTEGRITY_VIOLATION.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Business partner or trust onboarding submission not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    public ProductOfferDto getProductOffer(
        @PathVariable UUID businessPartnerId,
        @RequestParam ProductTypeDto productType,
        @Parameter(description = "Required for TRUST_REGISTRATION.") @RequestParam(
            required = false
        ) UUID trustOnboardingSubmissionId
    ) {
        return orderService.getProductOffer(businessPartnerId, productType, trustOnboardingSubmissionId);
    }

    @PostMapping("/orders")
    @PreAuthorize("hasRoleForPartner('order','write', #businessPartnerId.toString())")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
        summary = "Place the order of a product.",
        description = "A free order is settled at once; a chargeable order waits for its payment (PAYMENT_REQUIRED)."
    )
    @ApiResponse(responseCode = "201", description = "Order placed.")
    @ApiResponse(
        responseCode = "400",
        description = "Invalid request. Possible error codes: DATA_INVALID, BUSINESS_DATA_INTEGRITY_VIOLATION.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Business partner or trust onboarding submission not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "409",
        description = "The product cannot be ordered now, or the submission version is stale. Possible error codes: PRODUCT_NOT_AVAILABLE, DATA_INVALID.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    public OrderDto placeOrder(@PathVariable UUID businessPartnerId, @Valid @RequestBody PlaceOrderRequestDto request) {
        // an unprovisioned partner may only order its base registration
        if (request.productType() != ProductTypeDto.BASE_REGISTRATION) {
            requireActiveBusinessPartnerValidator.validateIsActive(businessPartnerId);
        }
        try {
            return orderService.placeOrder(businessPartnerId, request);
        } catch (DataIntegrityViolationException e) {
            // The service transaction has rolled back; translate only duplicate-order constraints.
            if (
                e.getCause() instanceof ConstraintViolationException violation &&
                (OPEN_ORDER_CONSTRAINT.equals(violation.getConstraintName()) ||
                    TRUST_SUBMISSION_ORDER_CONSTRAINT.equals(violation.getConstraintName()))
            ) {
                throw new ProductNotAvailableException(
                    "An order for this product or trust submission already exists.",
                    e
                );
            }
            throw e;
        }
    }

    @PostMapping("/orders/{orderId}/payments")
    @PreAuthorize("hasRoleForPartner('order','write', #businessPartnerId.toString())")
    @Operation(summary = "Start or continue a payment for an order.")
    @ApiResponse(responseCode = "200", description = "Existing payment returned.")
    @ApiResponse(responseCode = "201", description = "New payment created.")
    @ApiResponse(responseCode = "400", description = "Invalid return URL or payment disabled.")
    @ApiResponse(responseCode = "403", description = "Not authorized or business partner not active.")
    @ApiResponse(responseCode = "404", description = "Order not found for the business partner.")
    @ApiResponse(responseCode = "409", description = "Order cannot be paid.")
    public ResponseEntity<PaymentDto> initiateOrderPayment(
        @PathVariable UUID businessPartnerId,
        @PathVariable UUID orderId,
        @Valid @RequestBody InitiateOrderPaymentRequestDto request
    ) {
        var order = orderService.getOrder(businessPartnerId, orderId);
        // The base registration is ordered and paid before the partner is active (provisioned); it activates it.
        if (order.productType() != ProductTypeDto.BASE_REGISTRATION) {
            requireActiveBusinessPartnerValidator.validateIsActive(businessPartnerId);
        }
        var initiation = orderService.initiateOrderPayment(businessPartnerId, orderId, request.returnUrl());
        return ResponseEntity.status(initiation.created() ? HttpStatus.CREATED : HttpStatus.OK).body(
            initiation.payment()
        );
    }

    @GetMapping("/orders/{orderId}")
    @PreAuthorize("hasRoleForPartner('order','read', #businessPartnerId.toString())")
    @Operation(summary = "Get an order of the business partner.")
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "404",
        description = "Order not found. Possible error codes: RESOURCE_NOT_FOUND.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    public OrderDto getOrder(@PathVariable UUID businessPartnerId, @PathVariable UUID orderId) {
        return orderService.getOrder(businessPartnerId, orderId);
    }

    @GetMapping("/orders")
    @PreAuthorize("hasRoleForPartner('order','read', #businessPartnerId.toString())")
    @Operation(summary = "Search the orders of the business partner, newest first by default.")
    @PageableAsQueryParam
    @ApiResponse(responseCode = "200", description = "Success")
    @ApiResponse(
        responseCode = "400",
        description = "Invalid filter or pagination. Possible error codes: DATA_INVALID.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    @ApiResponse(
        responseCode = "403",
        description = "Not authorized.",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = ApiErrorDto.class)
        )
    )
    public PagedModel<OrderDto> searchOrders(
        @PathVariable UUID businessPartnerId,
        @Valid @ParameterObject OrderFilterDto filter,
        @SortDefault(sort = "createdAt", direction = Sort.Direction.DESC) @Parameter(hidden = true) Pageable pageable
    ) {
        return new PagedModel<>(orderService.searchOrders(businessPartnerId, filter, pageable));
    }
}
