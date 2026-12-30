package ch.admin.bj.swiyu.core.business.common.did;

import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_ISSUER_A_DID;
import static ch.admin.bj.swiyu.core.business.test.StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DidUtilTest {

    @Test
    void isValidDid_acceptsSupportedDids() {
        // GIVEN / WHEN / THEN
        assertThat(DidUtil.isValidDid(VALID_STATUS_LIST_ISSUER_A_DID)).isTrue();
        assertThat(DidUtil.isValidDid("did:webvh:QmTest:example.com")).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   ", "not-a-did", "https://issuer.example", "did:example:issuer" })
    void isValidDid_rejectsValuesThatAreNotSupportedDids(String value) {
        // GIVEN / WHEN / THEN
        assertThat(DidUtil.isValidDid(value)).isFalse();
    }

    @Test
    void getDidFromKid_returnsDidFromKidWithFragment() {
        // GIVEN / WHEN / THEN
        assertThat(DidUtil.getDidFromKid(VALID_STATUS_LIST_ISSUER_A_KID)).isEqualTo(VALID_STATUS_LIST_ISSUER_A_DID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   ", VALID_STATUS_LIST_ISSUER_A_DID, "not-a-did" })
    void getDidFromKid_rejectsInvalidKids(String value) {
        // GIVEN / WHEN / THEN
        assertThatThrownBy(() -> DidUtil.getDidFromKid(value))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Key id cannot be converted to DID.");
    }
}
