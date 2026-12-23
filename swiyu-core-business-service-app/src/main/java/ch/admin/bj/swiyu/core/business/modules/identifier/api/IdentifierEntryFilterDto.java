package ch.admin.bj.swiyu.core.business.modules.identifier.api;

import ch.admin.bj.swiyu.core.business.common.api.IdentifierStatusDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import lombok.Builder;

/**
 * Filter parameters for querying identifier entries.
 *
 * @param businessPartnerId return only entries with for this partner
 * @param activeOnly        return only entries with uploaded did; ignored when a status is given
 * @param status            return only entries in one of these states
 */
@Builder
@Schema(name = "IdentifierEntry")
public record IdentifierEntryFilterDto(UUID businessPartnerId, Boolean activeOnly, List<IdentifierStatusDto> status) {}
