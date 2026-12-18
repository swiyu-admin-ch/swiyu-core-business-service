package ch.admin.bj.swiyu.core.business.modules.payment.config;

import ch.admin.bj.swiyu.core.business.common.saferpay.client.SaferpayClientProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The allowed return origins and the Saferpay terminal id, customer id and base url are not validated
 * here: the application must be able to start without them as long as the payment feature is disabled.
 * {@link PaymentConfig} checks them at startup when the feature is enabled.
 */
@Validated
@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(
    List<String> allowedReturnOrigins,
    @Valid @NotNull SaferpayClientProperties saferpay,
    @NotEmpty List<@Valid Product> productCatalog
) {
    public PaymentProperties {
        allowedReturnOrigins = allowedReturnOrigins == null ? List.of() : allowedReturnOrigins;
    }

    /**
     * A product that can be paid.
     *
     * @param type        name of a ProductType, e.g. BASE_REGISTRATION. A String because config must not
     *                    reference domain types; PaymentProductCatalog checks it at startup.
     * @param description shown to the user on the Saferpay payment page
     * @param price       in Rappen (CHF minor units), e.g. 15000 = CHF 150.00. May be absent until set for this stage.
     */
    @Validated
    public record Product(@NotEmpty String type, @NotEmpty String description, @Min(1) Integer price) {}
}
