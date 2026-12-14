package ch.admin.bj.swiyu.core.business.common.security;

import java.util.UUID;

/** Lets the guard in common query provisioning without depending on the management module. */
public interface BusinessPartnerProvisioningLookup {
    /** True only for an existing, provisioned partner; false for an unprovisioned or unknown partner. */
    boolean isProvisioned(UUID businessPartnerId);
}
