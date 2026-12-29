/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.core.business.common.did;

import static ch.admin.bj.swiyu.core.business.test.StatusTestData.DID_ENTRY_ID_FROM_ISSUER_A;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.exceptions.DidResolveException;
import ch.admin.bj.swiyu.core.business.common.utils.FileUtil;
import ch.admin.bj.swiyu.core.business.test.StatusTestData;
import ch.admin.bj.swiyu.registry.identifier.service.IdentifierRegistryService;
import ch.admin.eid.did_sidekicks.Jwk;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

class DidPublicKeyLoaderTest {

    private static final byte[] SIGNING_INPUT = "eyJhbGciOiJFZERTQSJ9.eyJub25jZSI6ImFiYyJ9".getBytes(
        StandardCharsets.US_ASCII
    );
    private static final UUID DIDTOOLBOX_IDENTIFIER_ENTRY_ID = UUID.fromString("2b92aa3b-f945-4bd0-ac16-e4e70ec3ed44");

    private DidPublicKeyLoader publicKeyLoader;
    private IdentifierRegistryService identifierRegistryService;

    @BeforeEach
    void setUp() {
        identifierRegistryService = mock(IdentifierRegistryService.class);
        publicKeyLoader = new DidPublicKeyLoader(new JsonMapper(), identifierRegistryService);
    }

    @Test
    void loadPublicKey_JsonWebKey() {
        // GIVEN (an issuer stored in the local identifier registry)
        when(identifierRegistryService.findDidTdwFile(DID_ENTRY_ID_FROM_ISSUER_A)).thenReturn(
            Optional.of(StatusTestData.VALID_STATUS_LIST_ISSUER_A_DID_LOG)
        );

        // WHEN / THEN
        assertDoesNotThrow(() -> publicKeyLoader.loadPublicKey(StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID));
        verify(identifierRegistryService).findDidTdwFile(DID_ENTRY_ID_FROM_ISSUER_A);
    }

    @Test
    void loadPublicKey_rejectsMissingDidLog() {
        // GIVEN no DID log in the local identifier registry
        when(identifierRegistryService.findDidTdwFile(DID_ENTRY_ID_FROM_ISSUER_A)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertThatThrownBy(() -> publicKeyLoader.loadPublicKey(StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID))
            .isInstanceOf(DidResolveException.class)
            .satisfies(e ->
                org.assertj.core.api.Assertions.assertThat(
                    ((DidResolveException) e).getAdditionalDetails().getFirst()
                ).contains("DID log not found in local identifier registry.")
            );
    }

    @Test
    void loadPublicKey_rejectsUnparseableDidLog() {
        // GIVEN a DID log that cannot be parsed
        when(identifierRegistryService.findDidTdwFile(DID_ENTRY_ID_FROM_ISSUER_A)).thenReturn(
            Optional.of("not-a-did-log")
        );

        // WHEN / THEN
        assertThrows(DidResolveException.class, () ->
            publicKeyLoader.loadPublicKey(StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID)
        );
    }

    @Test
    void loadPublicKey_rejectsNonUuidDid() {
        // GIVEN a kid whose DID does not end with an identifier entry UUID
        var kid =
            "did:tdw:QmbBoyVLWetfXMKwsrtZcejKVKhMY5nVy138R7F9bQwxtw:identifier-reg-r.trust-infra.swiyu.admin.ch:api:v1:did:not-a-uuid#assert-key-01";

        // WHEN / THEN
        assertThatThrownBy(() -> publicKeyLoader.loadPublicKey(kid))
            .isInstanceOf(DidResolveException.class)
            .satisfies(e ->
                org.assertj.core.api.Assertions.assertThat(
                    ((DidResolveException) e).getAdditionalDetails().getFirst()
                ).contains("Could not derive identifier entry id from DID.")
            );
    }

    @Test
    void loadPublicKey_ed25519KeyVerifiesDidToolboxProofOfPossession() throws Exception {
        // GIVEN a DID created by DIDToolbox 2.3.2 with Ed25519 keys and a proof of possession signed with one of them
        var didLog = FileUtil.asString(new ClassPathResource("data/identifier/didtoolbox/2.3.2/valid_eddsa.jsonl"));
        var proofOfPossession = SignedJWT.parse(
            FileUtil.asString(new ClassPathResource("data/identifier/didtoolbox/2.3.2/pop_eddsa.jwt"))
        );
        var kid = proofOfPossession.getHeader().getKeyID();
        when(identifierRegistryService.findDidTdwFile(DIDTOOLBOX_IDENTIFIER_ENTRY_ID)).thenReturn(Optional.of(didLog));

        // WHEN
        var verifier = publicKeyLoader.loadPublicKey(kid);

        // THEN
        assertTrue(proofOfPossession.verify(verifier));
    }

    @Test
    void toJwsVerifier_ed25519KeyAcceptsEdDsaAndEd25519Header() throws Exception {
        // GIVEN an Ed25519 verification method key and a signature over the JWS signing input
        var keyPair = generateEd25519KeyPair();
        var verifier = publicKeyLoader.toJwsVerifier(ed25519Jwk(keyPair.getPublic()));
        var signature = sign(keyPair.getPrivate(), SIGNING_INPUT);

        // WHEN / THEN both the JOSE-registered algorithm and the value DIDToolbox >= 2.3.1 sends are accepted.
        // The Ed25519 case also guards the Tink backed delegate: it must keep accepting the non-registered value.
        assertTrue(verifier.verify(new JWSHeader(JWSAlgorithm.Ed25519), SIGNING_INPUT, signature));
        assertTrue(verifier.verify(new JWSHeader(JWSAlgorithm.EdDSA), SIGNING_INPUT, signature));
    }

    @Test
    void toJwsVerifier_ed25519KeyRejectsOtherAlgorithms() throws Exception {
        // GIVEN a valid Ed25519 signature, but a JWS header claiming another algorithm
        var keyPair = generateEd25519KeyPair();
        var verifier = publicKeyLoader.toJwsVerifier(ed25519Jwk(keyPair.getPublic()));
        var signature = sign(keyPair.getPrivate(), SIGNING_INPUT);

        // WHEN / THEN the algorithm in the header must not be trusted
        assertThrows(JOSEException.class, () ->
            verifier.verify(new JWSHeader(JWSAlgorithm.ES256), SIGNING_INPUT, signature)
        );
        assertThrows(JOSEException.class, () ->
            verifier.verify(new JWSHeader(JWSAlgorithm.RS256), SIGNING_INPUT, signature)
        );
    }

    @Test
    void toJwsVerifier_ed25519KeyRejectsSignaturesThatAreNotRaw64Bytes() throws Exception {
        // GIVEN an Ed25519 verification method key
        var keyPair = generateEd25519KeyPair();
        var verifier = publicKeyLoader.toJwsVerifier(ed25519Jwk(keyPair.getPublic()));
        var validSignature = sign(keyPair.getPrivate(), SIGNING_INPUT).decode();
        var header = new JWSHeader(JWSAlgorithm.Ed25519);

        // WHEN / THEN anything that is not a raw 64 byte RFC 8037 signature is refused: 72 arbitrary bytes carrying a
        // DER prefix, and a truncated signature. The Tink backed verifier reports both as a negative result.
        var derEncoded = new byte[72];
        derEncoded[0] = 0x30;
        derEncoded[1] = 0x44;
        System.arraycopy(validSignature, 0, derEncoded, 4, 32);
        assertFalse(verifier.verify(header, SIGNING_INPUT, Base64URL.encode(derEncoded)));
        assertFalse(verifier.verify(header, SIGNING_INPUT, Base64URL.encode(Arrays.copyOf(validSignature, 32))));
    }

    @Test
    void toJwsVerifier_ed25519KeyRejectsSignatureOfAnotherKey() throws Exception {
        // GIVEN a signature made by another Ed25519 key
        var keyPair = generateEd25519KeyPair();
        var otherKeyPair = generateEd25519KeyPair();
        var verifier = publicKeyLoader.toJwsVerifier(ed25519Jwk(keyPair.getPublic()));

        // WHEN / THEN the signature does not verify
        var foreignSignature = sign(otherKeyPair.getPrivate(), SIGNING_INPUT);

        assertFalse(verifier.verify(new JWSHeader(JWSAlgorithm.Ed25519), SIGNING_INPUT, foreignSignature));
    }

    private static KeyPair generateEd25519KeyPair() throws GeneralSecurityException {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    /**
     * Builds the verification method key as the did:webvh log carries it: an OKP json web key with the raw 32 byte
     * public key in <code>x</code>.
     */
    private static Jwk ed25519Jwk(PublicKey publicKey) {
        var encoded = publicKey.getEncoded();
        var x = Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length);
        return new Jwk(null, "key-01", "OKP", "Ed25519", Base64URL.encode(x).toString(), null, null, null);
    }

    private static Base64URL sign(PrivateKey privateKey, byte[] signingInput) throws GeneralSecurityException {
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(signingInput);
        return Base64URL.encode(signer.sign());
    }
}
