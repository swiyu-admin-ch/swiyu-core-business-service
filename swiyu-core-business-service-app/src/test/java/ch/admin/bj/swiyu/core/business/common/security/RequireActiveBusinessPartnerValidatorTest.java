package ch.admin.bj.swiyu.core.business.common.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.exceptions.BusinessExceptionErrorCode;
import ch.admin.bj.swiyu.core.business.common.exceptions.PartnerNotProvisionedException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequireActiveBusinessPartnerValidatorTest {

    private static final UUID PARTNER_ID = UUID.randomUUID();

    private final BusinessPartnerProvisioningLookup lookup = mock(BusinessPartnerProvisioningLookup.class);
    private final RequireActiveBusinessPartnerValidator validator = new RequireActiveBusinessPartnerValidator(lookup);

    @Test
    void provisionedPartner_passes_explicitly() {
        when(lookup.isProvisioned(PARTNER_ID)).thenReturn(true);

        assertThatCode(() -> validator.validateIsActive(PARTNER_ID)).doesNotThrowAnyException();
    }

    @Test
    void unprovisionedPartner_isRefusedWithItsOwnErrorCode() {
        when(lookup.isProvisioned(PARTNER_ID)).thenReturn(false);

        assertThatThrownBy(() -> validator.validateIsActive(PARTNER_ID))
            .isInstanceOf(PartnerNotProvisionedException.class)
            .hasFieldOrPropertyWithValue("errorCode", BusinessExceptionErrorCode.PARTNER_NOT_PROVISIONED);
    }

    @Test
    void unknownPartner_isRefused() {
        var unknownPartnerId = UUID.randomUUID();
        assertThatThrownBy(() -> validator.validateIsActive(unknownPartnerId)).isInstanceOf(
            PartnerNotProvisionedException.class
        );
    }
}
