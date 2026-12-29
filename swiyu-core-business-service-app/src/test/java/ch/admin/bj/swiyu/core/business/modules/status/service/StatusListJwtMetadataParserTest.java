package ch.admin.bj.swiyu.core.business.modules.status.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.admin.bj.swiyu.core.business.modules.status.exceptions.StatusListValidationFailedException;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class StatusListJwtMetadataParserTest {

    private static final String NON_UUID_ISSUER_KID =
        "did:tdw:QmbBoyVLWetfXMKwsrtZcejKVKhMY5nVy138R7F9bQwxtw:identifier-reg-r.trust-infra.swiyu.admin.ch:api:v1:did:not-a-uuid#assert-key-01";

    @Test
    void parse_rejectsNonUuidIssuerDidWithBusinessPartnerValidationMessage() throws Exception {
        // GIVEN a JWT whose issuer DID does not end with an identifier-entry UUID
        var header = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                ("{\"alg\":\"ES256\",\"kid\":\"" + NON_UUID_ISSUER_KID + "\"}").getBytes(StandardCharsets.UTF_8)
            );
        var payload = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString("{\"iat\":1797962382}".getBytes(StandardCharsets.UTF_8));
        var jwt = SignedJWT.parse(header + "." + payload + ".c2ln");

        // WHEN / THEN
        assertThatThrownBy(() -> StatusListJwtMetadataParser.parse(jwt))
            .isInstanceOf(StatusListValidationFailedException.class)
            .satisfies(e ->
                assertThat(((StatusListValidationFailedException) e).getAdditionalDetails().getFirst()).isEqualTo(
                    "Statuslist VC issuer is not a valid business partner."
                )
            );
    }
}
