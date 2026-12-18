package ch.admin.bj.swiyu.core.business.modules.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bj.swiyu.core.business.common.domain.ProductType;
import ch.admin.bj.swiyu.core.business.modules.payment.config.PaymentProperties;
import ch.admin.bj.swiyu.core.business.modules.payment.exceptions.PaymentDisabledException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class PaymentProductCatalogTest {

    @Test
    void priceAndDescription_comeFromTheConfiguredProduct() {
        var catalog = catalog(new PaymentProperties.Product("BASE_REGISTRATION", "swiyu Base Registry", 15_000));

        assertThat(catalog.priceFor(ProductType.BASE_REGISTRATION)).isEqualTo(15_000);
        assertThat(catalog.descriptionFor(ProductType.BASE_REGISTRATION)).isEqualTo("swiyu Base Registry");
    }

    @Test
    void unconfiguredPrice_bindsWithoutDefaultAndRejectsPayment() {
        var binder = new Binder(
            new MapConfigurationPropertySource(
                Map.of("product.type", "ADDITIONAL_DID", "product.description", "DID slot", "product.price", "")
            )
        );
        var product = binder.bind("product", Bindable.of(PaymentProperties.Product.class)).get();

        assertThat(product.price()).isNull();
        var catalog = catalog(product);
        assertThatThrownBy(() -> catalog.priceFor(ProductType.ADDITIONAL_DID)).isInstanceOf(
            PaymentDisabledException.class
        );
    }

    @Test
    void unknownProductType_failsAtStartup() {
        var unknownProduct = new PaymentProperties.Product("UNKNOWN", "Unknown", 100);

        assertThatThrownBy(() -> catalog(unknownProduct))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("UNKNOWN");
    }

    private static PaymentProductCatalog catalog(PaymentProperties.Product product) {
        return new PaymentProductCatalog(new PaymentProperties(List.of(), null, List.of(product)));
    }
}
