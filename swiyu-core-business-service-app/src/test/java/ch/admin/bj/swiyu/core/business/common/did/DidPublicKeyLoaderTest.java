/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.core.business.common.did;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.admin.bj.swiyu.core.business.common.exceptions.DidResolveException;
import ch.admin.bj.swiyu.core.business.common.utils.FileUtil;
import ch.admin.bj.swiyu.core.business.test.StatusTestData;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryProperties;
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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class DidPublicKeyLoaderTest {

    private static final String ALLOWED_REGISTRY_TEMPLATE =
        "https://identifier-reg-r.trust-infra.swiyu.admin.ch/api/v1/did/%s";
    private static final String DIDTOOLBOX_REGISTRY_URL_PREFIX =
        "https://identifier-reg-d.trust-infra.swiyu.admin.ch/api/v1/did/";
    private static final String DIDTOOLBOX_REGISTRY_TEMPLATE = DIDTOOLBOX_REGISTRY_URL_PREFIX + "%s";
    private static final byte[] SIGNING_INPUT = "eyJhbGciOiJFZERTQSJ9.eyJub25jZSI6ImFiYyJ9".getBytes(
        StandardCharsets.US_ASCII
    );

    private DidPublicKeyLoader publicKeyLoader;
    private RestClient mockedDidResolverAdapter;
    private IdentifierRegistryProperties mockedRegistryProperties;

    @BeforeEach
    void setUp() {
        mockedDidResolverAdapter = mock(RestClient.class, Answers.RETURNS_DEEP_STUBS);
        mockedRegistryProperties = mock(IdentifierRegistryProperties.class);
        when(mockedRegistryProperties.getPublicResolveUrlTemplates()).thenReturn(List.of(ALLOWED_REGISTRY_TEMPLATE));
        publicKeyLoader = new DidPublicKeyLoader(mockedDidResolverAdapter, new JsonMapper(), mockedRegistryProperties);
    }

    @Test
    void loadPublicKey_JsonWebKey() {
        // GIVEN (an issuer registered in the DID registry and an issuer signed SD-JWT)
        when(
            mockedDidResolverAdapter
                .get()
                .uri(startsWith(StatusTestData.VALID_STATUS_LIST_ISSUER_A_DID_URL))
                .retrieve()
                .body(String.class)
        ).thenReturn(StatusTestData.VALID_STATUS_LIST_ISSUER_A_DID_LOG);

        // WHEN / THEN
        assertDoesNotThrow(() -> publicKeyLoader.loadPublicKey(StatusTestData.VALID_STATUS_LIST_ISSUER_A_KID));
    }

    @Test
    void loadPublicKey_rejectsDidUrlNotInAllowedRegistry() {
        // GIVEN a kid whose DID resolves to a URL not in the allowed registry list
        var unknownRegistryKid =
            "did:tdw:QmbBoyVLWetfXMKwsrtZcejKVKhMY5nVy138R7F9bQwxtw:unknown-registry.example.com:api:v1:did:1abc96db-2ade-4b6c-baaf-b4f461cdabed#assert-key-01";

        // WHEN / THEN
        assertThrows(DidResolveException.class, () -> publicKeyLoader.loadPublicKey(unknownRegistryKid));
    }

    @Test
    void loadPublicKey_ed25519KeyVerifiesDidToolboxProofOfPossession() throws Exception {
        // GIVEN a DID created by DIDToolbox 2.3.2 with Ed25519 keys and a proof of possession signed with one of them
        when(mockedRegistryProperties.getPublicResolveUrlTemplates()).thenReturn(
            List.of(ALLOWED_REGISTRY_TEMPLATE, DIDTOOLBOX_REGISTRY_TEMPLATE)
        );
        var didLog = FileUtil.asString(new ClassPathResource("data/identifier/didtoolbox/2.3.2/valid_eddsa.jsonl"));
        var proofOfPossession = SignedJWT.parse(
            FileUtil.asString(new ClassPathResource("data/identifier/didtoolbox/2.3.2/pop_eddsa.jwt"))
        );
        var kid = proofOfPossession.getHeader().getKeyID();
        when(
            mockedDidResolverAdapter.get().uri(startsWith(DIDTOOLBOX_REGISTRY_URL_PREFIX)).retrieve().body(String.class)
        ).thenReturn(didLog);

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
