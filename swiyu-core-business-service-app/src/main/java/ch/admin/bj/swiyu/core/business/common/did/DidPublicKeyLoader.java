/*
 * SPDX-FileCopyrightText: 2025 Swiss Confederation
 *
 * SPDX-License-Identifier: MIT
 */

package ch.admin.bj.swiyu.core.business.common.did;

import ch.admin.bj.swiyu.core.business.common.exceptions.DidResolveException;
import ch.admin.bj.swiyu.core.business.common.exceptions.MaxSizeApiException;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryProperties;
import ch.admin.eid.did_sidekicks.Jwk;
import ch.admin.eid.didresolver.DidKt;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.Ed25519Verifier;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.OctetKeyPair;
import com.nimbusds.jose.util.Base64URL;
import java.text.ParseException;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * This class is responsible for loading the public key of an issuer from a JWT Token. The issuer is identified by its
 * DID (Decentralized Identifier) which is stored in the <code>iss</code> claim of the JWT Token. The public key is
 * identified by the <code>kid</code> attribute in the header of the JWT Token.
 * <p>
 * See SD-JWT-based Verifiable Credentials (SD-JWT VC) specification
 * <a href="https://www.ietf.org/archive/id/draft-ietf-oauth-sd-jwt-vc-04.html#section-3.5">Section 3.5 (did document
 * resolution)</a>
 */
@Service
@Slf4j
public class DidPublicKeyLoader {

    private final RestClient didResolverClient;
    private final ObjectMapper objectMapper;
    private final IdentifierRegistryProperties identifierRegistryProperties;

    public DidPublicKeyLoader(
        @Qualifier("didResolverClient") RestClient didResolverClient,
        ObjectMapper objectMapper,
        IdentifierRegistryProperties identifierRegistryProperties
    ) {
        this.didResolverClient = didResolverClient;
        this.objectMapper = objectMapper;
        this.identifierRegistryProperties = identifierRegistryProperties;
    }

    /**
     * Builds the verifier for a verification method key. EC (P-256) keys are verified with ECDSA, OKP (Ed25519) keys
     * with Ed25519.
     * <p>
     * DIDToolbox >= 2.3.1 signs proofs of possession with the JOSE header <code>alg: Ed25519</code> instead of the
     * JOSE-registered <code>EdDSA</code>, both are accepted for Ed25519 keys.
     * <p>
     * Package-private so that the routing by key type can be tested without a DID resolver.
     *
     * @param jwk a public json web key of a verification method
     * @return the verifier matching the key type of the given json web key
     */
    JWSVerifier toJwsVerifier(Jwk jwk) throws JOSEException, ParseException {
        if (jwk == null) {
            throw new IllegalArgumentException(
                "Failed to parse Json Web Key from verification method since no jwk was provided"
            );
        }
        var parsedJwk = JWK.parse(objectMapper.writeValueAsString(jwk));
        if (parsedJwk instanceof ECKey ecKey) {
            return new ECDSAVerifier(ecKey.toECPublicKey());
        }
        if (parsedJwk instanceof OctetKeyPair octetKeyPair) {
            return new Ed25519JwsVerifier(new Ed25519Verifier(octetKeyPair));
        }
        throw new IllegalArgumentException("Unsupported JWK key type: " + parsedJwk.getKeyType());
    }

    /**
     * Loads the public key of the issuer with the given <code>kid</code>.
     *
     * @return The public key of the issuer.
     * @throws DidResolveException if the public key could not be loaded
     */
    public JWSVerifier loadPublicKey(String kid) throws DidResolveException {
        try {
            log.trace("Fetching Public Key for issuer {}", kid);
            return toJwsVerifier(loadJwk(kid));
        } catch (RuntimeException e) {
            throw new DidResolveException(kid, "Failed to lookup public key from JWT Token", e);
        } catch (JOSEException | ParseException e) {
            throw new DidResolveException(kid, "Could not parse public key.", e);
        }
    }

    /**
     * Resolves the DID document for the given <code>kid</code> from the base registry and returns the
     * <a href="https://www.w3.org/TR/did-core/#verification-method-properties">verification method</a> key as JWK.
     *
     * @param kid the key id (in jwt token header provided as 'kid' attribute) indicating which verification method to use
     * @return The JWK public key of the verification method identified by the kid.
     */
    private Jwk loadJwk(String kid) throws DidResolveException {
        try (var keyIdAsDid = DidKt.getDidFromAbsoluteKid(kid)) {
            var didUrl = keyIdAsDid.getUrl();
            validateDidUrlIsFromKnownRegistry(didUrl, kid);
            var didLog = didResolverClient.get().uri(didUrl).retrieve().body(String.class);
            if (didLog == null || didLog.isEmpty()) {
                throw new DidResolveException(kid, "DID resolves to empty DidDoc.", null);
            }
            var didDoc = keyIdAsDid.resolveAll(didLog).getDidDoc();
            if (!kid.startsWith(didDoc.getId() + "#")) {
                throw new DidResolveException(
                    kid,
                    "DID resolves to DidDoc which identifies itself as a different DID (%s).".formatted(didDoc.getId()),
                    null
                );
            }
            return didDoc.getKeyByMethodId(kid);
        } catch (MaxSizeApiException e) {
            throw new DidResolveException(kid, "DidDoc exceeds maximum size and cannot be resolved.", e);
        } catch (DidResolveException e) {
            throw e;
        } catch (ch.admin.eid.didresolver.DidResolveException e) {
            throw new DidResolveException(kid, e.getMessage(), e);
        } catch (Exception e) {
            // NOSONAR
            // Should be ch.admin.eid.didresolver.DidResolveException, but not all exceptions are properly wrapped by didresolver lib
            throw new DidResolveException(kid, "Could not resolve key id as DID.", e);
        }
    }

    private void validateDidUrlIsFromKnownRegistry(String didUrl, String kid) {
        var knownRegistryUrlPrefixes = identifierRegistryProperties
            .getPublicResolveUrlTemplates()
            .stream()
            .map(template -> template.contains("%s") ? template.substring(0, template.indexOf("%s")) : template)
            .toList();
        boolean isAllowed = knownRegistryUrlPrefixes.stream().anyMatch(didUrl::startsWith);
        if (!isAllowed) {
            throw new DidResolveException(
                kid,
                "DID URL '%s' does not point to a known registry.".formatted(didUrl),
                null
            );
        }
    }

    /**
     * Guards Ed25519 JSON Web Signature verification of the Tink backed Nimbus {@link Ed25519Verifier}.
     * <p>
     * DIDToolbox >= 2.3.1 signs proofs of possession with the JOSE header <code>alg: Ed25519</code>, which is not a
     * JOSE-registered algorithm (RFC 7518 registers <code>EdDSA</code>). This wrapper is the decision point: only these
     * two algorithm values reach the delegate, every other value is refused before a signature is verified. The
     * delegate accepts both values as well, but its algorithm handling must not be the only guard.
     */
    private static final class Ed25519JwsVerifier implements JWSVerifier {

        private static final Set<JWSAlgorithm> SUPPORTED_ALGORITHMS = Set.of(JWSAlgorithm.EdDSA, JWSAlgorithm.Ed25519);

        private final Ed25519Verifier delegate;

        private Ed25519JwsVerifier(Ed25519Verifier delegate) {
            this.delegate = delegate;
        }

        @Override
        public Set<JWSAlgorithm> supportedJWSAlgorithms() {
            return SUPPORTED_ALGORITHMS;
        }

        @Override
        public JCAContext getJCAContext() {
            return delegate.getJCAContext();
        }

        @Override
        public boolean verify(JWSHeader header, byte[] signingInput, Base64URL signature) throws JOSEException {
            if (!SUPPORTED_ALGORITHMS.contains(header.getAlgorithm())) {
                throw new JOSEException(
                    "Ed25519 verification requires alg=EdDSA or alg=Ed25519 in the JWS header, but was " +
                        header.getAlgorithm()
                );
            }
            return delegate.verify(header, signingInput, signature);
        }
    }
}
