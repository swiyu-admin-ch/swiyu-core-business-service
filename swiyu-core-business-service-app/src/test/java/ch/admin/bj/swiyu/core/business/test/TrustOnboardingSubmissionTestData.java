package ch.admin.bj.swiyu.core.business.test;

import static ch.admin.bj.swiyu.core.business.common.service.LocalizedMapUtil.fromLanguages;
import static ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.TrustOnboardingSubmissionStatus.*;
import static ch.admin.bj.swiyu.core.business.modules.trust.service.mapper.TrustOnboardingMapper.toContactEntity;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.DEFAULT_ENTITY;
import static ch.admin.bj.swiyu.core.business.test.BusinessEntityTestData.entityNameLocalizedMap;
import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static org.hibernate.internal.util.collections.CollectionHelper.listOf;

import ch.admin.bj.swiyu.core.business.common.api.AddressDto;
import ch.admin.bj.swiyu.core.business.common.api.ContactDto;
import ch.admin.bj.swiyu.core.business.common.api.LanguageDto;
import ch.admin.bj.swiyu.core.business.common.domain.BusinessPartnerType;
import ch.admin.bj.swiyu.core.business.common.service.mapper.AddressMapper;
import ch.admin.bj.swiyu.core.business.modules.trust.api.TrustOnboardingSubmissionRequestDto;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.node.JsonNodeFactory;

public class TrustOnboardingSubmissionTestData {

    private static TrustOnboardingSubmissionRequestDto.TrustOnboardingSubmissionRequestDtoBuilder trustOnboardingSubmissionRequestDtoBuilder() {
        return TrustOnboardingSubmissionRequestDto.builder()
            .partnerId(DEFAULT_ENTITY)
            .entityName(entityNameLocalizedMap())
            .entityAddress(
                AddressDto.builder().street("Test Street").postalCode("1234").city("Test City").country("CH").build()
            )
            .registryIds(Map.of("UID", "CHE-123.456.789"))
            .entityEmail("test@example.com")
            .contactPerson(
                ContactDto.builder()
                    .firstName("John")
                    .lastName("Doe")
                    .email("john.doe@example.com")
                    .phone("+41 79 123 45 67")
                    .correspondingLanguage(LanguageDto.DE)
                    .build()
            )
            .dids(List.of("did:example:123", "did:example:abc"))
            .requestedPartnerType(ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto.BUSINESS)
            .signingRule(ch.admin.bj.swiyu.core.business.modules.trust.api.SigningRuleDto.SINGLE_SIGNATURE)
            .signatories(
                List.of(
                    new ch.admin.bj.swiyu.core.business.modules.trust.api.SignatoryDto(
                        "John",
                        "Doe",
                        "+41 79 123 45 67",
                        "john.doe@example.com"
                    )
                )
            );
    }

    public static TrustOnboardingSubmissionRequestDto trustOnboardingSubmissionRequestDto() {
        return trustOnboardingSubmissionRequestDtoBuilder().build();
    }

    public static TrustOnboardingSubmissionRequestDto trustOnboardingSubmissionRequestDtoWithoutUID() {
        return trustOnboardingSubmissionRequestDtoBuilder().registryIds(emptyMap()).build();
    }

    /**
     * A request that carries no requested partner type, as the portal sends it when the partner type is not part of the
     * form. The submission has to take the type the partner has in the database.
     */
    public static TrustOnboardingSubmissionRequestDto trustOnboardingSubmissionRequestDtoWithoutPartnerType() {
        return trustOnboardingSubmissionRequestDtoBuilder().requestedPartnerType(null).build();
    }

    public static TrustOnboardingSubmissionRequestDto trustOnboardingSubmissionRequestDtoWithOnlyPartnerId(
        UUID partnerId
    ) {
        return TrustOnboardingSubmissionRequestDto.builder().partnerId(partnerId).build();
    }

    public static TrustOnboardingSubmissionRequestDto trustOnboardingSubmissionRequestDtoUpdate() {
        return trustOnboardingSubmissionRequestDtoBuilder()
            // the default partner of the test data is a governmental institution, and an update may only confirm the
            // partner type the partner already has
            .requestedPartnerType(
                ch.admin.bj.swiyu.core.business.common.api.BusinessPartnerTypeDto.GOVERNMENTAL_INSTITUTION
            )
            .entityName(
                fromLanguages(
                    "Updated Test Entity Name DE",
                    "Updated Test Entity Name DE",
                    "Updated Test Entity Name FR",
                    "Updated Test Entity Name IT",
                    "Updated Test Entity Name EN",
                    "Updated Test Entity Name RM"
                )
            )
            .entityEmail("updated@email.com")
            .entityAddress(
                AddressDto.builder()
                    .street("Updated Test Street")
                    .postalCode("5678")
                    .city("Updated Test City")
                    .country("CH")
                    .build()
            )
            .registryIds(Map.of("UID", "CHE-789.012.345"))
            .contactPerson(
                ContactDto.builder()
                    .firstName("Updated John")
                    .lastName("Updated Doe")
                    .email("john.doe@udpated.com")
                    .phone("+41 987 654 321")
                    .correspondingLanguage(LanguageDto.DE)
                    .build()
            )
            .dids(listOf("did:example:456"))
            .build();
    }

    public static TrustOnboardingSubmission trustOnboardingSubmissionEmpty() {
        return new TrustOnboardingSubmission(
            UUID.randomUUID(),
            DEFAULT_ENTITY,
            null,
            null,
            null,
            null,
            null,
            false,
            emptyList(),
            BusinessPartnerType.BUSINESS,
            null,
            emptyList()
        );
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission() {
        return trustOnboardingSubmission(UUID.randomUUID(), DEFAULT_ENTITY);
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(UUID id, UUID partnerId) {
        return trustOnboardingSubmission(id, partnerId, TrustOnboardingSubmissionStatus.UNSUBMITTED, Instant.now());
    }

    public static TrustOnboardingSubmission trustOnboardingSubmissionOfTypeRenewalWithDoi() {
        // For a RENEWAL submission the entity address may be changed without invalidating the signed DOI.
        var submission = trustOnboardingSubmission(
            UUID.randomUUID(),
            UUID.randomUUID(),
            TrustOnboardingSubmissionType.RENEWAL
        );
        var doiDocumentId2 = UUID.randomUUID();
        submission.updateDeclarationOfIntent(new DeclarationOfIntent(doiDocumentId2, null));
        return submission;
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(
        UUID id,
        UUID partnerId,
        TrustOnboardingSubmissionType type
    ) {
        return trustOnboardingSubmission(
            id,
            partnerId,
            TrustOnboardingSubmissionStatus.UNSUBMITTED,
            Instant.now(),
            type
        );
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(UUID id, UUID partnerId, Instant initiatedAt) {
        return trustOnboardingSubmission(id, partnerId, TrustOnboardingSubmissionStatus.UNSUBMITTED, initiatedAt);
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(
        UUID id,
        UUID partnerId,
        TrustOnboardingSubmissionStatus status
    ) {
        return trustOnboardingSubmission(id, partnerId, status, Instant.now());
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(
        UUID id,
        UUID partnerId,
        TrustOnboardingSubmissionStatus status,
        Instant initiatedAt
    ) {
        return trustOnboardingSubmission(
            id,
            partnerId,
            status,
            initiatedAt,
            TrustOnboardingSubmissionType.REGISTRATION
        );
    }

    public static TrustOnboardingSubmission trustOnboardingSubmission(
        UUID id,
        UUID partnerId,
        TrustOnboardingSubmissionStatus status,
        Instant initiatedAt,
        TrustOnboardingSubmissionType type
    ) {
        return trustOnboardingSubmission(id, partnerId, status, initiatedAt, type, BusinessPartnerType.BUSINESS);
    }

    /**
     * A submission of the given type that asks for a partner type other than {@code BUSINESS}. The requested type is
     * what approval writes onto the partner, so tests about that hand-over have to set it explicitly - deriving it
     * from a test partner instead would hide the very value the test is about.
     */
    public static TrustOnboardingSubmission trustOnboardingSubmission(
        UUID id,
        UUID partnerId,
        TrustOnboardingSubmissionStatus status,
        Instant initiatedAt,
        TrustOnboardingSubmissionType type,
        BusinessPartnerType requestedPartnerType
    ) {
        TrustOnboardingSubmissionRequestDto dto = trustOnboardingSubmissionRequestDto();
        var proofOfPossessions = List.of(SUBMITTED, REJECTED).contains(status)
            ? proofOfPossessionValid(dto.getDids())
            : proofOfPossessionNotSupplied(dto.getDids());
        var submission = new TrustOnboardingSubmission(
            type,
            id,
            partnerId,
            dto.getEntityName(),
            AddressMapper.toAddressEntity(dto.entityAddress()),
            dto.getEntityEmail(),
            toContactEntity(dto.getContactPerson()),
            dto.getRegistryIds().get("UID"),
            true,
            proofOfPossessions,
            requestedPartnerType,
            SigningRule.SINGLE_SIGNATURE,
            List.of(new Signatory("John", "Doe", "+41 79 123 45 67", "john.doe@example.com"))
        );
        submission.setInitiatedAt(initiatedAt);
        switch (status) {
            case UNSUBMITTED_TIMEOUT -> submission.markAsExpired();
            case SUBMITTED -> submission.markAsSubmitted();
            case SUCCEEDED -> submission.markAsSucceeded();
            case RESUBMITTED -> submission.markAsResubmitted(Instant.now().plus(7, ChronoUnit.DAYS), "Please adjust");
            case REJECTED -> submission.markAsRejected(TrustOnboardingRejectReason.FRAUDULENT_ACTIVITY);
            case INFORMATION_REQUESTED -> submission.markAsInformationRequested("something missing");
            case UNSUBMITTED -> {
                // nothing to do since default state is unsubmitted
            }
        }
        return submission;
    }

    /**
     * A submission that has been waiting for review since {@code submittedAt}.
     *
     * <p>{@code markAsSubmitted()} stamps the current time, and the "review delayed" reminder is about
     * a submission that has been waiting - so the timestamp has to be moved back. There is deliberately
     * no setter on the entity for it: outside of tests, nothing may backdate a submission.
     */
    public static TrustOnboardingSubmission submittedSince(UUID id, UUID partnerId, Instant submittedAt) {
        var submission = trustOnboardingSubmission(id, partnerId, TrustOnboardingSubmissionStatus.SUBMITTED);
        ReflectionTestUtils.setField(submission, "submittedAt", submittedAt);
        return submission;
    }

    public static DeclarationOfIntent declarationOfIntent(UUID partnerDocumentId) {
        return new DeclarationOfIntent(partnerDocumentId, JsonNodeFactory.instance.objectNode());
    }

    private static List<ProofOfPossession> proofOfPossessionValid(List<String> dids) {
        return dids
            .stream()
            .map(did -> new ProofOfPossession(did, UUID.randomUUID().toString()).toValid())
            .toList();
    }

    private static List<ProofOfPossession> proofOfPossessionNotSupplied(List<String> didsForProofOfPossession) {
        return didsForProofOfPossession
            .stream()
            .map(did -> new ProofOfPossession(did, UUID.randomUUID().toString()))
            .toList();
    }

    public static TrustOnboardingSubmission submissionWithProofOfPossessions(
        TrustOnboardingSubmission base,
        List<ProofOfPossession> proofOfPossessions
    ) {
        return new TrustOnboardingSubmission(
            base.getId(),
            base.getPartnerId(),
            base.getEntityName(),
            base.getEntityAddress(),
            base.getEntityEmail(),
            base.getContactPerson(),
            base.getUid(),
            base.getIsRegisteredInCommercialRegister(),
            proofOfPossessions,
            base.getRequestedPartnerType(),
            base.getSigningRule(),
            base.getSignatories()
        );
    }
}
