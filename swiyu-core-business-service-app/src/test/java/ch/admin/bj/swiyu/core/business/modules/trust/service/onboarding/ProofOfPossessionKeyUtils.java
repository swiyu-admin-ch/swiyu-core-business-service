package ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.util.Base64URL;
import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Set;
import net.minidev.json.JSONObject;

public class ProofOfPossessionKeyUtils {

    public static KeyPair generateKeyPair() throws NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        var kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        return kpg.generateKeyPair();
    }

    public static ECDSASigner getSigner(PrivateKey privateKey) throws JOSEException {
        return new ECDSASigner((ECPrivateKey) privateKey);
    }

    public static ECDSAVerifier getVerifier(PublicKey publicKey) throws JOSEException {
        return new ECDSAVerifier((ECPublicKey) publicKey);
    }

    public static String getPoPSubmission(String nonce, String did, ECDSASigner signer) throws JOSEException {
        return getPoPSubmission(nonce, did, did + "#suffix", signer, Instant.now(), Instant.now().plusSeconds(3600));
    }

    public static String getPoPSubmission(String nonce, String did, String keyId, ECDSASigner signer)
        throws JOSEException {
        return getPoPSubmission(nonce, did, keyId, signer, Instant.now(), Instant.now().plusSeconds(3600));
    }

    /**
     * Creates a signed PoP submission JWT based on the EIDARTFE-959 feature specification.
     * @param nonce UUID nonce to include in the JWT
     * @param did DID to include in the JWT as 'iss' claim, without suffix
     * @param keyId key id of the signing key, put into the JWT header as 'kid'
     * @param signer private key signer
     * @param issuedAt issued at time for the jwt
     * @param expiresAt expiration time for the jwt
     * @return the serialized JWT
     */
    public static String getPoPSubmission(
        String nonce,
        String did,
        String keyId,
        ECDSASigner signer,
        Instant issuedAt,
        Instant expiresAt
    ) throws JOSEException {
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keyId).build();
        JWSObject jws = new JWSObject(header, new Payload(popPayload(nonce, did, issuedAt, expiresAt)));
        jws.sign(signer);
        return jws.serialize();
    }

    /**
     * Creates a PoP submission JWT signed with an Ed25519 key the way DIDToolbox >= 2.3.1 does it: the JOSE header
     * carries {@code alg: Ed25519} instead of the JOSE-registered {@code EdDSA}.
     * @param nonce UUID nonce to include in the JWT
     * @param did DID to include in the JWT as 'iss' claim, without suffix
     * @param keyId key id of the signing key, put into the JWT header as 'kid'
     * @param privateKey Ed25519 private key to sign the JWT with
     * @return the serialized JWT
     */
    public static String getEd25519PoPSubmission(String nonce, String did, String keyId, PrivateKey privateKey)
        throws JOSEException {
        var issuedAt = Instant.now();
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.Ed25519).keyID(keyId).build();
        JWSObject jws = new JWSObject(
            header,
            new Payload(popPayload(nonce, did, issuedAt, issuedAt.plusSeconds(3600)))
        );
        jws.sign(new JcaEd25519Signer(privateKey));
        return jws.serialize();
    }

    public static KeyPair generateEd25519KeyPair() throws NoSuchAlgorithmException {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    public static JWSVerifier getEd25519Verifier(PublicKey publicKey) {
        return new JcaEd25519Verifier((EdECPublicKey) publicKey);
    }

    private static JSONObject popPayload(String nonce, String did, Instant issuedAt, Instant expiresAt) {
        JSONObject payload = new JSONObject();
        payload.put("exp", (int) expiresAt.getEpochSecond()); // 1 hour expiration
        payload.put("nonce", nonce);
        payload.put("iat", (int) issuedAt.getEpochSecond());
        payload.put("iss", did);
        return payload;
    }

    /**
     * Signs with the JDK's Ed25519 implementation, since Nimbus signs Ed25519 with Google Tink, an optional Nimbus
     * dependency that is not on the classpath.
     */
    private record JcaEd25519Signer(PrivateKey privateKey) implements JWSSigner {
        @Override
        public Base64URL sign(JWSHeader header, byte[] signingInput) throws JOSEException {
            try {
                var signer = Signature.getInstance("Ed25519");
                signer.initSign(privateKey);
                signer.update(signingInput);
                return Base64URL.encode(signer.sign());
            } catch (GeneralSecurityException e) {
                throw new JOSEException("Could not sign the JWT with the Ed25519 key", e);
            }
        }

        @Override
        public Set<JWSAlgorithm> supportedJWSAlgorithms() {
            return Set.of(JWSAlgorithm.EdDSA, JWSAlgorithm.Ed25519);
        }

        @Override
        public JCAContext getJCAContext() {
            return new JCAContext();
        }
    }

    /**
     * Verifies with the JDK's Ed25519 implementation, since Nimbus verifies Ed25519 with Google Tink, an optional
     * Nimbus dependency that is not on the classpath.
     */
    private record JcaEd25519Verifier(EdECPublicKey publicKey) implements JWSVerifier {
        @Override
        public boolean verify(JWSHeader header, byte[] signingInput, Base64URL signature) throws JOSEException {
            try {
                var verifier = Signature.getInstance("Ed25519");
                verifier.initVerify(publicKey);
                verifier.update(signingInput);
                return verifier.verify(signature.decode());
            } catch (GeneralSecurityException e) {
                throw new JOSEException("Could not verify the Ed25519 signature", e);
            }
        }

        @Override
        public Set<JWSAlgorithm> supportedJWSAlgorithms() {
            return Set.of(JWSAlgorithm.EdDSA, JWSAlgorithm.Ed25519);
        }

        @Override
        public JCAContext getJCAContext() {
            return new JCAContext();
        }
    }
}
