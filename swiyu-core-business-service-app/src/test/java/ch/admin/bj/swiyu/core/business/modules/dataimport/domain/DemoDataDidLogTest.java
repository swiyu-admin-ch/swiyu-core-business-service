package ch.admin.bj.swiyu.core.business.modules.dataimport.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.common.did.DidUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Guards the hand-written demo DID logs against part of the validation the demo data import applies:
 * every log entry must conform to didwebvh.schema.json, resolve via {@link DidUtil#getDidDoc(String)} to the
 * DID declared on its demo identifier, and its DID document must conform to diddoc.schema.json.
 * <p>
 * The production {@code IdentifierValidator} additionally checks size limits and the base-registry URL and
 * controller rules, which need the registry configuration and are not covered here.
 */
class DemoDataDidLogTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static JsonSchema didWebvhSchema;
    private static JsonSchema didDocSchema;

    @BeforeAll
    static void loadSchemas() throws IOException {
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        try (
            var didWebvhSchemaStream = DemoDataDidLogTest.class.getClassLoader().getResourceAsStream(
                "schema/didwebvh.schema.json"
            );
            var didDocSchemaStream = DemoDataDidLogTest.class.getClassLoader().getResourceAsStream(
                "schema/diddoc.schema.json"
            )
        ) {
            didWebvhSchema = factory.getSchema(MAPPER.readTree(didWebvhSchemaStream));
            didDocSchema = factory.getSchema(MAPPER.readTree(didDocSchemaStream));
        }
    }

    @Test
    void demoDidLogs_conformToSchemasAndResolveToTheirDeclaredDid() throws Exception {
        var validatedLogs = 0;
        for (var demoCase : DemoData.DemoCase.values()) {
            for (var identifier : demoCase.bp.identifiers()) {
                if (identifier.data() == null) {
                    continue;
                }
                validatedLogs++;
                JsonNode didLogEntry = MAPPER.readTree(identifier.data());

                var didLogErrors = didWebvhSchema.validate(didLogEntry);
                assertThat(didLogErrors)
                    .as("DID log of %s (%s) must conform to the did:webvh schema", demoCase, identifier.id())
                    .isEmpty();

                var didDoc = DidUtil.getDidDoc(identifier.data());
                assertThat(didDoc.getId())
                    .as("DID log of %s (%s) must resolve to its declared DID", demoCase, identifier.id())
                    .isEqualTo(identifier.did());

                var didDocErrors = didDocSchema.validate(MAPPER.readTree(didDoc.toJson()));
                assertThat(didDocErrors)
                    .as("DID document of %s (%s) must conform to the DID document schema", demoCase, identifier.id())
                    .isEmpty();
            }
        }
        assertThat(validatedLogs).as("at least one demo identifier must carry a DID log to validate").isPositive();
    }
}
