package ch.admin.bj.swiyu.core.business.common.saferpay.client;

import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayAssertCommand;
import ch.admin.bj.swiyu.core.business.common.saferpay.client.model.SaferpayInitializePaymentCommand;
import org.junit.jupiter.api.Test;

class MockSaferpayClientTest {

    private final MockSaferpayClient client = new MockSaferpayClient();

    @Test
    void assertPayment_reportsTheAmountThePaymentWasInitializedWith() {
        // GIVEN a payment initialized with CHF 150.00
        var initialized = client.initialize(
            new SaferpayInitializePaymentCommand("P-1", 15_000, "CHF", "swiyu Base Registry", "https://return")
        );

        // WHEN
        var result = client.assertPayment(new SaferpayAssertCommand(initialized.token()));

        // THEN
        assertThat(result.transaction().amount().value()).isEqualTo(15_000);
        assertThat(result.transaction().amount().currencyCode()).isEqualTo("CHF");
    }

    @Test
    void assertPayment_ofAnUnknownToken_reportsTheFallbackAmount() {
        // GIVEN a token the mock never initialized, e.g. after a restart

        // WHEN
        var result = client.assertPayment(new SaferpayAssertCommand("mock-token-unknown"));

        // THEN
        assertThat(result.transaction().amount().value()).isEqualTo(MockSaferpayClient.UNKNOWN_AMOUNT);
    }
}
