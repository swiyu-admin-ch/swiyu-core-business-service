package ch.admin.bj.swiyu.core.business.modules.status.service;

import static ch.admin.bj.swiyu.core.business.common.did.DidUtil.parseIdentifierEntryId;

import ch.admin.bj.swiyu.core.business.modules.status.domain.StatusListJwtMetadata;
import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import ch.admin.eid.didresolver.DidKt;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import lombok.experimental.UtilityClass;

@UtilityClass
public class StatusListJwtMetadataParser {

    public static StatusListJwtMetadata parse(SignedJWT statusListVc) {
        try {
            return parse(statusListVc, statusListVc.getJWTClaimsSet());
        } catch (ParseException e) {
            throw new StatusListValidationFailedException("Statuslist VC could not be parsed.", e);
        }
    }

    public static StatusListJwtMetadata parse(SignedJWT statusListVc, JWTClaimsSet claims) {
        var keyId = statusListVc.getHeader().getKeyID();
        if (keyId == null || keyId.isBlank()) {
            throw new StatusListValidationFailedException("Statuslist VC does not contain a key id.", null);
        }
        Instant issuedAt = Optional.ofNullable(claims.getIssueTime()).map(Date::toInstant).orElse(null);
        String issuerDid;
        try (var did = DidKt.getDidFromAbsoluteKid(keyId)) {
            issuerDid = did.asString();
        } catch (ch.admin.eid.didresolver.DidResolveException | IllegalArgumentException e) {
            throw new StatusListValidationFailedException("Statuslist VC kid cannot be resolved to an issuer DID.", e);
        }
        UUID issuerIdentifierEntryId;
        try {
            issuerIdentifierEntryId = parseIdentifierEntryId(issuerDid);
        } catch (IllegalArgumentException e) {
            throw new StatusListValidationFailedException("Statuslist VC issuer is not a valid business partner.", e);
        }
        return new StatusListJwtMetadata(issuedAt, issuerIdentifierEntryId);
    }
}
