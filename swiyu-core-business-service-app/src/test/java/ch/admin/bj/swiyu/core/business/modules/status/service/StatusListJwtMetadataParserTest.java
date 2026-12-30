package ch.admin.bj.swiyu.core.business.modules.status.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class StatusListJwtMetadataParserTest {

    private static final String NON_UUID_ISSUER_KID =
        "did:tdw:QmbBoyVLWetfXMKwsrtZcejKVKhMY5nVy138R7F9bQwxtw:identifier-reg-r.trust-infra.swiyu.admin.ch:api:v1:did:not-a-uuid#assert-key-01";

    @Test
    void parse_rejectsNonUuidIssuerDidWithBusinessPartnerValidationMessage() throws Exception {
        // GIVEN a JWT whose issuer DID does not end with an identifier-entry UUID
        var jwt = jwtWithKid(NON_UUID_ISSUER_KID);

        // WHEN / THEN
        assertThatThrownBy(() -> StatusListJwtMetadataParser.parse(jwt))
            .isInstanceOf(StatusListValidationFailedException.class)
            .satisfies(e ->
                assertThat(((StatusListValidationFailedException) e).getAdditionalDetails().getFirst()).isEqualTo(
                    "Statuslist VC issuer is not a valid business partner."
                )
            );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void parse_rejectsMissingOrBlankKid(String kid) throws Exception {
        // GIVEN a JWT without a usable key id
        var jwt = jwtWithHeader(kid == null ? "{\"alg\":\"ES256\"}" : "{\"alg\":\"ES256\",\"kid\":\"" + kid + "\"}");

        // WHEN / THEN
        assertThatThrownBy(() -> StatusListJwtMetadataParser.parse(jwt))
            .isInstanceOf(StatusListValidationFailedException.class)
            .satisfies(e ->
                assertThat(((StatusListValidationFailedException) e).getAdditionalDetails().getFirst()).isEqualTo(
                    "Statuslist VC does not contain a key id."
                )
            );
    }

    @Test
    void parse_rejectsUnresolvableKid() throws Exception {
        // GIVEN a JWT whose key id cannot be converted to a DID
        var jwt = jwtWithKid("not-a-did");

        // WHEN / THEN
        assertThatThrownBy(() -> StatusListJwtMetadataParser.parse(jwt))
            .isInstanceOf(StatusListValidationFailedException.class)
            .satisfies(e ->
                assertThat(((StatusListValidationFailedException) e).getAdditionalDetails().getFirst()).isEqualTo(
                    "Statuslist VC kid cannot be resolved to an issuer DID."
                )
            );
    }

    private static SignedJWT jwtWithKid(String kid) throws Exception {
        return jwtWithHeader("{\"alg\":\"ES256\",\"kid\":\"" + kid + "\"}");
    }

    private static SignedJWT jwtWithHeader(String headerJson) throws Exception {
        var header = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
        var payload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString("{\"iat\":1797962382}".getBytes(StandardCharsets.UTF_8));
        return SignedJWT.parse(header + "." + payload + ".c2ln");
    }
}
