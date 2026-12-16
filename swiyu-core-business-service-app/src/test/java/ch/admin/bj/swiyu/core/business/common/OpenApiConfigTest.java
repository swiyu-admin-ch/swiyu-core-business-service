package ch.admin.bj.swiyu.core.business.common;

import static org.assertj.core.api.Assertions.assertThat;

import ch.admin.bj.swiyu.core.business.common.config.OpenApiConfig;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig
@ContextConfiguration(classes = { OpenApiConfig.class, OpenApiConfigTest.TestConfig.class })
class OpenApiConfigTest {

    @Configuration
    static class TestConfig {

        @Bean
        public BuildProperties buildProperties() {
            return new BuildProperties(
                new Properties() {
                    {
                        put("version", "test-version");
                    }
                }
            );
        }
    }

    private final OpenApiConfig openApiConfig = new OpenApiConfig(new TestConfig().buildProperties());

    @Test
    void testBaseOpenAPI() {
        OpenAPI openAPI = openApiConfig.api();
        assertThat(openAPI.getComponents().getSecuritySchemes()).containsKey("bearer-jwt");
        assertThat(openAPI.getSecurity()).isNotEmpty();
    }

    @Test
    void testStatusGroup() {
        GroupedOpenApi group = openApiConfig.status();
        assertThat(group.getGroup()).isEqualTo("B2B_STATUS");
    }

    @Test
    void testIdentifierGroup() {
        GroupedOpenApi group = openApiConfig.identifier();
        assertThat(group.getGroup()).isEqualTo("B2B_IDENTIFIER");
    }

    @Test
    void testB2bGroupsContainPingEndpoint() {
        assertThat(openApiConfig.identifier().getPathsToMatch()).contains("/ping");
        assertThat(openApiConfig.status().getPathsToMatch()).contains("/ping");
        assertThat(openApiConfig.trust().getPathsToMatch()).contains("/ping");
        assertThat(openApiConfig.saferPay().getPathsToMatch()).contains("/ping");
    }

    @Test
    void testB2bGroupsMarkPingAsUnauthenticated() {
        List<GroupedOpenApi> b2bGroups = List.of(
            openApiConfig.identifier(),
            openApiConfig.status(),
            openApiConfig.trust(),
            openApiConfig.saferPay()
        );
        for (GroupedOpenApi group : b2bGroups) {
            OpenAPI openApi = openApiConfig.api();
            openApi.path("/ping", new PathItem().get(new Operation().operationId("ping")));
            group.getOpenApiCustomizers().forEach(customizer -> customizer.customise(openApi));

            Operation ping = openApi.getPaths().get("/ping").getGet();
            assertThat(ping.getSecurity()).as("empty security list of group %s", group.getGroup()).isEmpty();
            assertThat(ping.getExtensions())
                .as("WSO2 auth type override of group %s", group.getGroup())
                .containsEntry("x-auth-type", "None");
        }
    }
}
