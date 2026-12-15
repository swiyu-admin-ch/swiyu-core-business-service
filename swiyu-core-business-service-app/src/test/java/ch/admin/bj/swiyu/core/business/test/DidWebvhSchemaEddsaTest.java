package ch.admin.bj.swiyu.core.business.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Verifies that the did:webvh log entry schema accepts EdDSA (Ed25519/OKP) verification methods
 * in addition to the EC P-256 ones, while still rejecting unsupported key types.
 */
class DidWebvhSchemaEddsaTest {

    private static final String DIDTOOLBOX_FIXTURE_PREFIX = "data/identifier/didtoolbox/";
    private static final ObjectMapper mapper = new ObjectMapper();
    private static JsonSchema schema;

    @BeforeAll
    static void loadSchema() throws IOException {
        try (
            var schemaInputStream = DidWebvhSchemaEddsaTest.class.getClassLoader().getResourceAsStream(
                "schema/didwebvh.schema.json"
            )
        ) {
            var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
            var schemaNode = mapper.readTree(schemaInputStream);
            schema = factory.getSchema(schemaNode);
        }
    }

    /**
     * Log entries the schema must accept, with and without the optional 'alg' member: DIDToolbox up to 2.3.0 omits it
     * and from 2.3.1 on writes "alg": "Ed25519" into the publicKeyJwk of OKP verification methods, while P-256 keys
     * keep carrying no 'alg' at all.
     */
    @ParameterizedTest(name = "{0} ({1})")
    @MethodSource("acceptedLogEntries")
    void validDidWebvhLogEntry_isAccepted(String fixture, String description) throws IOException {
        var document = loadLogEntry(DIDTOOLBOX_FIXTURE_PREFIX + fixture);

        var errors = schema.validate(document);

        assertTrue(errors.isEmpty(), description + " should be valid, but was: " + errors);
    }

    private static Stream<Arguments> acceptedLogEntries() {
        return Stream.of(
            // DIDToolbox <= 2.3.0 omits the optional 'alg' for OKP keys.
            Arguments.of("2.3.0/valid_eddsa.jsonl", "EdDSA log entry without alg"),
            // DIDToolbox >= 2.3.1 writes "alg": "Ed25519" into the publicKeyJwk of OKP verification methods.
            Arguments.of("2.3.2/valid_eddsa.jsonl", "EdDSA log entry with alg"),
            // DIDToolbox 2.3.2 keeps omitting the optional 'alg' for P-256 keys.
            Arguments.of("2.3.2/valid.jsonl", "EC P-256 log entry without alg"),
            // a P-256 log entry from before the 'alg' member was introduced.
            Arguments.of("2.1.0/valid.jsonl", "EC P-256 log entry")
        );
    }

    @Test
    void ecAlgOnOkpKey_isRejected() throws IOException {
        var document = loadLogEntry("data/identifier/didtoolbox/2.3.2/valid_eddsa.jsonl");
        publicKeyJwkOf(document).put("alg", "ES256");

        var errors = schema.validate(document);

        assertFalse(errors.isEmpty(), "OKP key with the EC alg 'ES256' should be invalid");
    }

    @Test
    void notAllowedAlg_isRejected() throws IOException {
        var document = loadLogEntry("data/identifier/didtoolbox/2.3.2/valid_eddsa.jsonl");
        publicKeyJwkOf(document).put("alg", "RS256");

        var errors = schema.validate(document);

        assertFalse(errors.isEmpty(), "Log entry with the not allowed alg 'RS256' should be invalid");
    }

    @Test
    void unsupportedKeyType_isRejected() throws IOException {
        var document = loadLogEntry("data/identifier/didtoolbox/2.3.0/valid_eddsa.jsonl");

        // Replace the first verification method's OKP/Ed25519 key with an unsupported RSA JWK.
        ObjectNode publicKeyJwk = publicKeyJwkOf(document);
        publicKeyJwk.put("kty", "RSA");
        publicKeyJwk.put("crv", "not-a-curve");
        publicKeyJwk.put("e", "AQAB");
        publicKeyJwk.put("n", "unused");

        var errors = schema.validate(document);
        assertFalse(errors.isEmpty(), "Log entry with unsupported RSA key should be invalid");
    }

    private static ObjectNode publicKeyJwkOf(JsonNode document) {
        return (ObjectNode) document.at("/state/verificationMethod/0").get("publicKeyJwk");
    }

    private static JsonNode loadLogEntry(String path) throws IOException {
        try (var inputStream = DidWebvhSchemaEddsaTest.class.getClassLoader().getResourceAsStream(path)) {
            return mapper.readTree(inputStream);
        }
    }
}
