package ch.admin.bj.swiyu.core.business.common.security;

import ch.admin.bj.swiyu.core.business.common.exceptions.PartnerNotProvisionedException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The active-partner guard: refuses a write for a business partner that is not provisioned yet. Called by
 * {@link RequireActiveBusinessPartnerAspect} for {@link RequireActiveBusinessPartner} and directly by endpoints that
 * resolve the partner from a resource or token, or have product-specific exceptions. Runs after the role check.
 */
@Component
@RequiredArgsConstructor
public class RequireActiveBusinessPartnerValidator {

    private final BusinessPartnerProvisioningLookup provisioningLookup;

    /**
     * @throws PartnerNotProvisionedException if the partner is unprovisioned or unknown.
     */
    public void validateIsActive(UUID businessPartnerId) {
        if (!provisioningLookup.isProvisioned(businessPartnerId)) {
            throw new PartnerNotProvisionedException(
                "Business partner '%s' is not provisioned yet: it may only order and pay its base registration".formatted(
                    businessPartnerId
                )
            );
        }
    }
}
