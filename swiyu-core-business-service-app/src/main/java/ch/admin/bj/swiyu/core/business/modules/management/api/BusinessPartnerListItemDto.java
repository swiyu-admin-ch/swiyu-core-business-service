package ch.admin.bj.swiyu.core.business.modules.management.api;

import ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto;
import ch.admin.bj.swiyu.core.business.common.api.ListItemDto;
import ch.admin.bj.swiyu.core.business.common.i18n.ValidLocalizedMap;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Schema(name = "BusinessPartnerListItem")
public record BusinessPartnerListItemDto(
    @Schema(description = "Key of the partner under which it is registered with ePortal") @NotBlank UUID id,
    @Schema(description = "Localized entity name map with required default key and BCP-47 locale keys")
    @NotNull
    @ValidLocalizedMap
    Map<String, String> entityName,
    @Schema(description = "Type of the partner") @NotNull BusinessPartnerTypeDto type,
    @Schema(description = "User paid for trust onboarding") boolean payedForTrustVerification,
    @Schema(description = "Number of DID slots the user paid for already") int payedForDIDSlots,
    @Schema(example = "2024-10-29T09:35:16.809924Z") Instant createdAt,
    @Schema(example = "2024-10-29T09:35:16.809924Z") Instant updatedAt,
    @Schema(description = "Aggregated state of the trust process for this business partner")
    BusinessPartnerTrustStatusDto trustVerificationStatus,
    @Schema(description = "Time limit, if necessary, of the current aggregated state of the trust process")
    Instant maxDateForTrustVerificationStatus,
    @Schema(description = "Hard delete is refused while false. Always false for governmental institutions.")
    boolean hardDeleteAllowed,
    @Schema(
        description = "False until the base registration is provisioned; until then the partner may only register and pay."
    )
    boolean provisioned
) implements ListItemDto {}
