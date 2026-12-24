package ch.admin.bj.swiyu.core.business.modules.dataimport.domain;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import lombok.experimental.UtilityClass;

/**
 * Demo orders, one base registration order for each demo business partner with demo payments. All demo partners are
 * already provisioned, so each order is settled; an open order would ask the partner to pay for a delivery that can
 * no longer happen. Kept apart from
 * DemoData because DemoData has to stay in sync with TMS, which knows no orders.
 */
@UtilityClass
public class DemoOrderData {

    /** Default BP: a failed first attempt followed by a successful one. */
    public static final DemoOrder TRUST_ONBOARDING_RE_VERIFICATION = new DemoOrder(
        UUID.fromString("7a1e4c2b-9d3f-4e8a-b6c5-2f0e1d3c4b01"),
        DemoData.DemoCase.BUSINESS_BP_TRUST_ONBOARDING_RE_VERIFICATION.bp.id(),
        true
    );

    public static final DemoOrder VERIFIED_NO_PROTECTED_VERIFICATION = new DemoOrder(
        UUID.fromString("7a1e4c2b-9d3f-4e8a-b6c5-2f0e1d3c4b02"),
        DemoData.DemoCase.BP_VERIFIED_NO_PROTECTED_VERIFICATION.bp.id(),
        true
    );

    public static final DemoOrder WANTS_TO_BE_TRUSTED = new DemoOrder(
        UUID.fromString("7a1e4c2b-9d3f-4e8a-b6c5-2f0e1d3c4b03"),
        DemoData.DemoCase.BP_WANTS_TO_BE_TRUSTED.bp.id(),
        true
    );

    public static final DemoOrder BASE_ONBOARDING_ONLY = new DemoOrder(
        UUID.fromString("7a1e4c2b-9d3f-4e8a-b6c5-2f0e1d3c4b04"),
        DemoData.DemoCase.BUSINESS_BP_BASE_ONBOARDING_ONLY.bp.id(),
        true
    );

    public static final List<DemoOrder> ORDERS = List.of(
        TRUST_ONBOARDING_RE_VERIFICATION,
        VERIFIED_NO_PROTECTED_VERIFICATION,
        WANTS_TO_BE_TRUSTED,
        BASE_ONBOARDING_ONLY
    );

    public static List<UUID> ids() {
        return ORDERS.stream().map(DemoOrder::id).toList();
    }

    /** All demo orders are for product BASE_REGISTRATION. A settled demo order was paid. */
    public record DemoOrder(@NotNull UUID id, @NotNull UUID businessPartnerId, boolean settled) {}
}
