package ch.admin.bj.swiyu.core.business.modules.status.service;

import ch.admin.bj.swiyu.core.business.common.did.CryptoIntegrityValidator;
import ch.admin.bj.swiyu.core.business.common.exceptions.CryptoIntegrityValidationFailedException;
import ch.admin.bj.swiyu.core.business.common.features.FeaturesProperties;
import ch.admin.bj.swiyu.core.business.modules.identifier.service.IdentifierEntryService;
import ch.admin.bj.swiyu.core.business.modules.status.config.StatusListsLimitProperties;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListEntry;
import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.bj.swiyu.registry.status.service.StatusListRegistryService;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.ValidationMessage;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.zip.InflaterInputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class StatusListValidator {

    private static final int MAX_DECOMPRESSED_STATUS_LIST_SIZE_BYTES = 200 * 1024;
    private static final String REQUIRED_TYP = "statuslist+jwt";
    private static final String REQUIRED_PROFILE_VERSION = "swiss-profile-vc:1.0.0";

    private final JsonSchema statusListSchema;
    private final StatusListsLimitProperties statusListsLimitProperties;
    private final StatusListRegistryService statusListRegistryService;
    private final IdentifierEntryService identifierEntryService;
    private final CryptoIntegrityValidator cryptoIntegrityValidator;
    private final FeaturesProperties featuresProperties;

    StatusListJwtMetadata validateStatusListVcV2(StatusListEntry entry, String newRawStatusListVc)
        throws StatusListValidationFailedException {
        if (newRawStatusListVc == null || newRawStatusListVc.isEmpty()) {
            throw new StatusListValidationFailedException("Status list VC is null or empty", null);
        }

        checkStatusListVcSize(newRawStatusListVc);

        SignedJWT newStatusList;
        try {
            newStatusList = SignedJWT.parse(newRawStatusListVc);

            checkTypHeader(newStatusList.getHeader());
            checkProfileVersionHeader(newStatusList.getHeader());

            checkStatusListCryptoIntegrity(newStatusList);
            checkStatusListConformsToSchema(newStatusList);

            var claims = newStatusList.getJWTClaimsSet();
            checkExpClaimIsSet(claims);
            checkStatusListIsNewlyCreated(claims);

            checkDecompressedStatusList(claims);

            var metadata = StatusListJwtMetadataParser.parse(newStatusList, claims);
            validateAgainstPreviousUpload(entry, metadata, true);
            return metadata;
        } catch (ParseException e) {
            throw new StatusListValidationFailedException("Statuslist VC could not be parsed.", e);
        }
    }

    StatusListJwtMetadata validateStatusListVc(StatusListEntry entry, String rawStatusListVc)
        throws StatusListValidationFailedException {
        if (rawStatusListVc == null || rawStatusListVc.isEmpty()) {
            throw new StatusListValidationFailedException("Status list VC is null or empty", null);
        }

        checkStatusListVcSize(rawStatusListVc);

        SignedJWT statusListVc;
        try {
            statusListVc = SignedJWT.parse(rawStatusListVc);

            checkStatusListCryptoIntegrity(statusListVc);
            checkStatusListConformsToSchema(statusListVc);

            var claims = statusListVc.getJWTClaimsSet();
            checkStatusListIsNewlyCreated(claims);

            var metadata = StatusListJwtMetadataParser.parse(statusListVc, claims);
            validateAgainstPreviousUpload(entry, metadata, false);
            return metadata;
        } catch (ParseException e) {
            throw new StatusListValidationFailedException("Statuslist VC could not be parsed.", e);
        }
    }

    void checkStatusListIsNewlyCreated(JWTClaimsSet claims) {
        if (claims.getIssueTime().toInstant().compareTo(Instant.now().minus(statusListsLimitProperties.maxAge())) < 0) {
            throw new StatusListValidationFailedException("Statuslist VC is too old.", null);
        }
    }

    void checkStatusListBelongsToBusinessPartner(StatusListEntry entry, StatusListJwtMetadata metadata) {
        if (
            !identifierEntryService.belongsIdentifierToBusinessPartner(
                metadata.issuerIdentifierEntryId(),
                entry.getBusinessEntityId()
            )
        ) {
            throw new StatusListValidationFailedException(
                "Statuslist VC is not signed by an issuer belonging to the same business partner.",
                null
            );
        }
    }

    private void checkStatusListConformsToSchema(SignedJWT statusListVc) {
        var payload = statusListVc.getPayload().toString();

        Set<ValidationMessage> validationResult;
        try {
            validationResult = statusListSchema.validate(payload, InputFormat.JSON);
        } catch (RuntimeException e) {
            throw new StatusListValidationFailedException(e.getMessage(), e);
        }
        if (!validationResult.isEmpty()) {
            throw new StatusListValidationFailedException(validationResult.toString(), null);
        }
    }

    void checkStatusListCryptoIntegrity(SignedJWT statusListVc) throws StatusListValidationFailedException {
        try {
            cryptoIntegrityValidator.checkJwtCryptoIntegrity(statusListVc);
        } catch (CryptoIntegrityValidationFailedException e) {
            throw new StatusListValidationFailedException(String.join("", e.getAdditionalDetails()), e);
        }
    }

    private void checkStatusListVcSize(String statusListVc) throws StatusListValidationFailedException {
        long minSizeBytes = statusListsLimitProperties.minSize().toBytes();
        long maxSizeKilobytes = statusListsLimitProperties.maxSize().toKilobytes();
        long maxSizeBytes = statusListsLimitProperties.maxSize().toBytes();

        var statusListVcByteArray = statusListVc.getBytes(StandardCharsets.UTF_8);
        var actualSizeBytes = statusListVcByteArray.length;

        if (actualSizeBytes <= minSizeBytes || actualSizeBytes >= maxSizeBytes) {
            var message = String.format(
                "Status list VC size must be greater than %d bytes and less than %d kilobytes. Actual size: %d bytes.",
                minSizeBytes,
                maxSizeKilobytes,
                actualSizeBytes
            );
            throw new StatusListValidationFailedException(message, null);
        }
    }

    private void checkTypHeader(JWSHeader header) {
        var typ = header.getType();
        if (typ == null || !REQUIRED_TYP.equals(typ.getType())) {
            throw new StatusListValidationFailedException(
                "JWT typ header must be '" + REQUIRED_TYP + "' but was: " + (typ == null ? "null" : typ.getType()),
                null
            );
        }
    }

    private void checkProfileVersionHeader(JWSHeader header) {
        var profileVersion = header.getCustomParam("profile_version");
        if (!REQUIRED_PROFILE_VERSION.equals(profileVersion)) {
            throw new StatusListValidationFailedException(
                "JWT profile_version header must be '" + REQUIRED_PROFILE_VERSION + "' but was: " + profileVersion,
                null
            );
        }
    }

    private void checkExpClaimIsSet(JWTClaimsSet claims) {
        if (claims.getExpirationTime() == null) {
            throw new StatusListValidationFailedException("exp claim must be set in the status list JWT", null);
        }
    }

    void checkDecompressedStatusList(JWTClaimsSet claims) throws ParseException {
        var statusListClaim = claims.getJSONObjectClaim("status_list");
        if (statusListClaim == null) {
            throw new StatusListValidationFailedException("status_list claim must be set in the status list JWT", null);
        }
        if (!statusListClaim.containsKey("lst")) {
            throw new StatusListValidationFailedException("lst claim must be set in the status list JWT", null);
        }
        if (!(statusListClaim.get("lst") instanceof String lst)) {
            throw new StatusListValidationFailedException("lst claim must be a string in the status list JWT", null);
        }

        byte[] compressedData;
        try {
            compressedData = Base64.getUrlDecoder().decode(lst);
        } catch (IllegalArgumentException e) {
            throw new StatusListValidationFailedException("lst claim is not valid Base64url", e);
        }

        var totalRead = 0;
        var buffer = new byte[4096];
        try (var inflater = new InflaterInputStream(new ByteArrayInputStream(compressedData))) {
            int bytesRead;
            while ((bytesRead = inflater.read(buffer)) != -1) {
                totalRead += bytesRead;
                if (totalRead > MAX_DECOMPRESSED_STATUS_LIST_SIZE_BYTES) {
                    throw new StatusListValidationFailedException(
                        "Decompressed status list exceeds the size limit",
                        null
                    );
                }
            }

            if (!(statusListClaim.get("bits") instanceof Number)) {
                throw new StatusListValidationFailedException(
                    "bits claim must be a number in the status list JWT",
                    null
                );
            }
            var bitsPerEntry = ((Number) statusListClaim.get("bits")).intValue();
            var totalBits = (long) totalRead * 8;
            if (bitsPerEntry > 0 && totalBits % bitsPerEntry != 0) {
                throw new StatusListValidationFailedException(
                    "Decompressed status list bit count is not aligned with the bits-per-entry value (" +
                        bitsPerEntry +
                        ")",
                    null
                );
            }
        } catch (StatusListValidationFailedException e) {
            throw e;
        } catch (IOException e) {
            throw new StatusListValidationFailedException("Failed to decompress the status list lst claim", e);
        }
    }

    private void validateAgainstPreviousUpload(
        StatusListEntry entry,
        StatusListJwtMetadata newMetadata,
        boolean checkIssuedAt
    ) {
        if (entry.getUploadCount() == 0) {
            checkStatusListBelongsToBusinessPartner(entry, newMetadata);
            return;
        }
        if (Boolean.TRUE.equals(featuresProperties.getEidartfe7688StatusWriteOptimization())) {
            var storedMetadata = entry.getCurrentStatusListJwtMetadata();
            if (
                storedMetadata == null ||
                storedMetadata.issuedAt() == null ||
                storedMetadata.issuerIdentifierEntryId() == null
            ) {
                throw new IllegalStateException(
                    "Stored status list metadata (issued_at, issuer_identifier_entry_id) is missing for an already uploaded status list."
                );
            }
            if (checkIssuedAt) {
                checkStatusListIsMoreRecentThan(newMetadata.issuedAt(), storedMetadata.issuedAt());
            }
            checkStatusListIsFromSameIssuer(
                storedMetadata.issuerIdentifierEntryId(),
                newMetadata.issuerIdentifierEntryId()
            );
        } else {
            var oldMetadata = loadOldStatusListJwtMetadata(entry);
            if (checkIssuedAt) {
                checkStatusListIsMoreRecentThan(newMetadata.issuedAt(), oldMetadata.issuedAt());
            }
            checkStatusListIsFromSameIssuer(
                oldMetadata.issuerIdentifierEntryId(),
                newMetadata.issuerIdentifierEntryId()
            );
        }
    }

    private void checkStatusListIsMoreRecentThan(Instant newIssuedAt, Instant oldIssuedAt) {
        if (newIssuedAt != null && oldIssuedAt != null && newIssuedAt.compareTo(oldIssuedAt) < 0) {
            throw new StatusListValidationFailedException("Status list is older than last upload.", null);
        }
    }

    private void checkStatusListIsFromSameIssuer(UUID oldIssuer, UUID newIssuer) {
        if (!oldIssuer.equals(newIssuer)) {
            throw new StatusListValidationFailedException(
                "Statuslist VC issuer does not match the issuer of the already uploaded statuslist.",
                null
            );
        }
    }

    private StatusListJwtMetadata loadOldStatusListJwtMetadata(StatusListEntry entry) {
        var oldStatusListRaw = statusListRegistryService.findStatusListVc(entry.getStatusRegistryEntryId());
        if (oldStatusListRaw.isEmpty() || oldStatusListRaw.get() == null || oldStatusListRaw.get().isEmpty()) {
            log.warn(
                "Statuslist VC could not be retrieved from the server for status list entry {}.",
                entry.getStatusRegistryEntryId()
            );
            throw new StatusListValidationFailedException("Old statuslist VC could not be resolved.", null);
        }
        try {
            return StatusListJwtMetadataParser.parse(SignedJWT.parse(oldStatusListRaw.get()));
        } catch (ParseException e) {
            throw new StatusListValidationFailedException("Old statuslist VC could not be parsed.", e);
        }
    }
}
