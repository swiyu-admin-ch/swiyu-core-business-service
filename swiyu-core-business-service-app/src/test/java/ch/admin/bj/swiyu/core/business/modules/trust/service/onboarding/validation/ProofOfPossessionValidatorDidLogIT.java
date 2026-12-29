package ch.admin.bj.swiyu.core.business.modules.trust.service.onboarding.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ch.admin.bj.swiyu.core.business.common.did.CryptoIntegrityValidator;
import ch.admin.bj.swiyu.core.business.common.did.DidPublicKeyLoader;
import ch.admin.bj.swiyu.core.business.common.did.DidUtil;
import ch.admin.bj.swiyu.core.business.common.exceptions.CryptoIntegrityValidationFailedException;
import ch.admin.bj.swiyu.core.business.common.utils.FileUtil;
import ch.admin.bj.swiyu.core.business.modules.trust.config.TrustOnboardingSubmissionProofOfPossessionProperties;
import ch.admin.bj.swiyu.core.business.modules.trust.domain.onboarding.ProofOfPossession;
import ch.admin.bj.swiyu.core.business.test.DataJpaTestConfiguration;
import ch.admin.bj.swiyu.core.business.test.IdentifierRegistryTestData;
import ch.admin.bj.swiyu.core.business.test.container.WithAllTestContainerInitializers;
import ch.admin.bj.swiyu.registry.identifier.IdentifierRegistryConfig;
import ch.admin.bj.swiyu.registry.identifier.domain.DidEntityRepository;
import ch.admin.bj.swiyu.registry.identifier.domain.IdentifierDatastoreEntityRepository;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
@Import(
    {
        DataJpaTestConfiguration.class,
        IdentifierRegistryConfig.class,
        CryptoIntegrityValidator.class,
        DidPublicKeyLoader.class,
    }
)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@WithAllTestContainerInitializers
class ProofOfPossessionValidatorDidLogIT {

    private static final String DID_TOOLBOX_LOG = "data/identifier/didtoolbox/2.3.2/valid_eddsa.jsonl";
    private static final String DID_TOOLBOX_POP = "data/identifier/didtoolbox/2.3.2/pop_eddsa.jwt";

    @Autowired
    DidPublicKeyLoader didPublicKeyLoader;

    @Autowired
    IdentifierDatastoreEntityRepository identifierDatastoreEntityRepository;

    @Autowired
    DidEntityRepository didEntityRepository;

    private CryptoIntegrityValidator cryptoIntegrityValidator;
    private ProofOfPossessionValidator proofOfPossessionValidator;
    private String did;
    private String popJwt;
    private SignedJWT popSignedJwt;
    private ProofOfPossession proofOfPossession;

    @BeforeEach
    void setUp() throws Exception {
        IdentifierRegistryTestData.clear(identifierDatastoreEntityRepository, didEntityRepository);
        cryptoIntegrityValidator = new CryptoIntegrityValidator(didPublicKeyLoader);
        proofOfPossessionValidator = new ProofOfPossessionValidator(
            cryptoIntegrityValidator,
            new TrustOnboardingSubmissionProofOfPossessionProperties(Duration.ofDays(1))
        );
        popJwt = FileUtil.asString(new ClassPathResource(DID_TOOLBOX_POP));
        popSignedJwt = SignedJWT.parse(popJwt);
        did = DidUtil.getDidFromKeyId(popSignedJwt.getHeader().getKeyID());
        proofOfPossession = new ProofOfPossession(did, popSignedJwt.getJWTClaimsSet().getClaimAsString("nonce"));
    }

    @Test
    void proofOfPossessionCryptoValidation_usesSeededLocalDidLog() {
        // GIVEN the DID log is stored in the local identifier registry
        IdentifierRegistryTestData.seedDidTdwLog(
            identifierDatastoreEntityRepository,
            didEntityRepository,
            did,
            FileUtil.asString(new ClassPathResource(DID_TOOLBOX_LOG))
        );

        // WHEN / THEN the real loader resolves the PoP signing key from the local DB
        assertDoesNotThrow(() -> cryptoIntegrityValidator.checkJwtCryptoIntegrity(popSignedJwt));
        var errors = proofOfPossessionValidator.validateProofOfPossessionSubmissions(
            List.of(popJwt),
            List.of(proofOfPossession)
        );
        assertThat(errors.getAllErrors())
            .extracting(error -> String.valueOf(error.getCode()))
            .isNotEmpty()
            .doesNotContain("invalid_crypto_integrity");
    }

    @Test
    void proofOfPossessionCryptoValidation_failsWhenLocalDidLogIsMissing() {
        // GIVEN no DID log in the local identifier registry

        // WHEN / THEN crypto validation and the PoP validator fail closed
        var cryptoException = assertThrows(CryptoIntegrityValidationFailedException.class, () ->
            cryptoIntegrityValidator.checkJwtCryptoIntegrity(popSignedJwt)
        );
        assertThat(cryptoException.getAdditionalDetails().getFirst()).contains(
            "VC references DID which cannot be resolved."
        );

        var errors = proofOfPossessionValidator.validateProofOfPossessionSubmissions(
            List.of(popJwt),
            List.of(proofOfPossession)
        );
        assertThat(errors.getAllErrors()).anySatisfy(error -> {
            assertThat(error.getCode()).isEqualTo("invalid_crypto_integrity");
            assertThat(error.getDefaultMessage()).contains("VC references DID which cannot be resolved.");
        });
    }
}
