package ch.admin.bj.swiyu.core.business.modules.management.service.mapper;

import static ch.admin.bj.swiyu.core.business.common.service.mapper.BusinessPartnerTypeMapper.toBusinessPartnerTypeDto;

import ch.admin.bj.swiyu.core.business.common.api.AddressDto;
import ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto;
import ch.admin.bj.swiyu.core.business.common.api.ContactDto;
import ch.admin.bj.swiyu.core.business.common.api.LanguageDto;
import ch.admin.bj.swiyu.core.business.common.domain.Address;
import ch.admin.bj.swiyu.core.business.common.domain.Contact;
import ch.admin.bj.swiyu.core.business.common.domain.Language;
import ch.admin.bj.swiyu.core.business.common.service.mapper.AddressMapper;
import ch.admin.bj.swiyu.core.business.modules.management.api.*;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessEntity;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentity;
import ch.admin.bj.swiyu.core.business.modules.management.domain.BusinessPartnerIdentityStatus;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Collection of static mapping functions
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class BusinessPartnerMapper {

    public static Address toAddress(AddressDto source) {
        return AddressMapper.toAddressEntity(source);
    }

    public static Contact toContact(ContactDto source) {
        if (source == null) {
            return null;
        }
        return new Contact(
            source.firstName(),
            source.lastName(),
            source.email(),
            source.phone(),
            toLanguage(source.correspondingLanguage())
        );
    }

    /**
     * Maps a BusinessEntity to a BusinessPartnerDto.
     *
     * @param source      the entity to map
     */
    public static BusinessPartnerDto toBusinessPartnerDto(
        BusinessEntity source,
        BusinessPartnerTrustStatusDto trustStatus,
        Instant maxDateForTrustVerificationStatus
    ) {
        BusinessPartnerTypeDto type = toBusinessPartnerTypeDto(source.getType());
        return new BusinessPartnerDto(
            source.getId(),
            source.getEntityName(),
            type,
            source.isPayedForTrustVerification(),
            source.getPayedForDidSlots(),
            source.getAuditMetadata().getCreatedAt(),
            source.getAuditMetadata().getLastModifiedAt(),
            source.getUid(),
            AddressMapper.toAddressDto(source.getAddress()),
            // deprecated: computed on-the-fly from BPI + submission history (never persisted)
            trustStatus,
            maxDateForTrustVerificationStatus,
            toContactDto(source.getContact()),
            toBusinessPartnerIdentityDto(source.getBusinessPartnerIdentity()),
            source.isHardDeleteAllowed(),
            source.isProvisioned()
        );
    }

    /**
     * Maps a BusinessEntity to a BusinessPartnerListItemDto.
     *
     * @param source      the entity to map
     */
    public static BusinessPartnerListItemDto toBusinessPartnerListItemDto(
        BusinessEntity source,
        BusinessPartnerTrustStatusDto trustStatus,
        Instant maxDateForTrustVerificationStatus
    ) {
        BusinessPartnerTypeDto type = toBusinessPartnerTypeDto(source.getType());
        return new BusinessPartnerListItemDto(
            source.getId(),
            source.getEntityName(),
            type,
            source.isPayedForTrustVerification(),
            source.getPayedForDidSlots(),
            source.getAuditMetadata().getCreatedAt(),
            source.getAuditMetadata().getLastModifiedAt(),
            trustStatus,
            maxDateForTrustVerificationStatus,
            source.isHardDeleteAllowed(),
            source.isProvisioned()
        );
    }

    public static Language toLanguage(LanguageDto source) {
        if (source == null) {
            return null;
        }
        return Language.valueOf(source.name());
    }

    public static BusinessPartnerIdentityStatus toBusinessPartnerIdentityStatus(
        ch.admin.bj.swiyu.messagetype.ti.BusinessPartnerIdentityStatus source
    ) {
        return switch (source) {
            case DEACTIVATED -> BusinessPartnerIdentityStatus.DEACTIVATED;
            case ACTIVE -> BusinessPartnerIdentityStatus.ACTIVE;
            // SUSPENDED is produced by TMS once the suspension feature ships (EID-7298); this version does not handle it yet
            case SUSPENDED -> throw new IllegalStateException(
                "SUSPENDED business partner identity status is not supported (EID-7298)"
            );
        };
    }

    // ---------------------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------------------

    private static ContactDto toContactDto(Contact source) {
        if (source == null) {
            return null;
        }
        return ContactDto.builder()
            .firstName(source.getFirstName())
            .lastName(source.getLastName())
            .email(source.getEmail())
            .phone(source.getPhone())
            .correspondingLanguage(toLanguageDto(source.getCorrespondingLanguage()))
            .build();
    }

    private static BusinessPartnerIdentityDto toBusinessPartnerIdentityDto(BusinessPartnerIdentity source) {
        if (source == null) {
            return null;
        }
        return new BusinessPartnerIdentityDto(
            source.getValidUntil(),
            source.getTrustedIdentifier(),
            toBusinessPartnerIdentityStatusDto(source.getStatus()),
            source.getLastActivated(),
            source.getUid(),
            source.getEntityName()
        );
    }

    private static BusinessPartnerIdentityStatusDto toBusinessPartnerIdentityStatusDto(
        BusinessPartnerIdentityStatus source
    ) {
        if (source == null) {
            return null;
        }
        return switch (source) {
            case ACTIVE -> BusinessPartnerIdentityStatusDto.ACTIVE;
            case DEACTIVATED -> BusinessPartnerIdentityStatusDto.DEACTIVATED;
        };
    }

    private static LanguageDto toLanguageDto(Language source) {
        if (source == null) {
            return null;
        }
        return LanguageDto.valueOf(source.name());
    }
}
