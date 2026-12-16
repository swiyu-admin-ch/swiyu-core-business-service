package ch.admin.bj.swiyu.core.business.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class OpenApiConfig {

    private final BuildProperties buildProperties;
    private static final String API_PACKAGE_NAME = "ch.admin.bj.swiyu.core.business";
    private static final String PING_PATH = "/ping";
    private static final String X_AUTH_TYPE = "x-auth-type";
    private static final String AUTH_TYPE_NONE = "None";

    @Bean
    public OpenAPI api() {
        return new OpenAPI()
            .info(
                new Info()
                    .title("SWIYU Service API")
                    .description("APIs for the SWIYU Services")
                    .version(buildProperties.getVersion())
            )
            .addSecurityItem(new SecurityRequirement().addList("OIDC").addList("bearer-jwt"))
            .components(
                new Components().addSecuritySchemes(
                    "bearer-jwt",
                    new SecurityScheme().bearerFormat("jwt").type(SecurityScheme.Type.HTTP).scheme("bearer")
                )
            );
    }

    // Prevents springdoc from introspecting the actual Jackson JsonNode class (which would render
    // all its properties like isObject, isArray, nodeType, ...) by overriding the JsonNode component
    // schema. Note: global OpenApiCustomizer beans are NOT applied to GroupedOpenApi groups, so this
    // customizer must also be registered on every group via addOpenApiCustomizer(...).
    @Bean
    public OpenApiCustomizer jsonNodeSchemaCustomizer() {
        return openApi ->
            openApi.schema(
                "JsonNode",
                new Schema<>().type("object").description("An arbitrary valid JSON value (object, array, or primitive)")
            );
    }

    // The /ping liveness endpoint must stay reachable without a token (see WebSecurityConfig#pingFilterChain).
    // Therefore the generated B2B documents must not let it inherit the API level security requirement, and the
    // API Gateway additionally needs the WSO2 resource level extension "x-auth-type: None" next to the empty
    // security list to publish it as an unauthenticated resource.
    @Bean
    public OpenApiCustomizer pingIsPublicCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            PathItem pingPath = openApi.getPaths().get(PING_PATH);
            if (pingPath == null || pingPath.getGet() == null) {
                return;
            }
            Operation ping = pingPath.getGet();
            ping.setSecurity(List.of());
            ping.addExtension(X_AUTH_TYPE, AUTH_TYPE_NONE);
        };
    }

    @Bean
    public GroupedOpenApi internal() {
        return GroupedOpenApi.builder()
            .group("INTERNAL")
            .pathsToMatch("/api/*/internal/**", "/api/*/management/**")
            .packagesToScan(API_PACKAGE_NAME)
            .addOpenApiCustomizer(openApi ->
                openApi.info(
                    new Info()
                        .title("Internal API")
                        .description("IF-009 - Internal API")
                        .version(buildProperties.getVersion())
                )
            )
            .addOpenApiCustomizer(jsonNodeSchemaCustomizer())
            .build();
    }

    @Bean
    public GroupedOpenApi identifier() {
        return GroupedOpenApi.builder()
            .group("B2B_IDENTIFIER")
            .pathsToMatch("/api/*/identifier/**", "/ping")
            .packagesToScan(API_PACKAGE_NAME)
            .addOpenApiCustomizer(openApi ->
                openApi.info(
                    new Info()
                        .title("Business Identifier API")
                        .description("IF-010 - B2B Identifier API.")
                        .version(buildProperties.getVersion())
                )
            )
            .addOpenApiCustomizer(jsonNodeSchemaCustomizer())
            .addOpenApiCustomizer(pingIsPublicCustomizer())
            .build();
    }

    @Bean
    public GroupedOpenApi status() {
        return GroupedOpenApi.builder()
            .group("B2B_STATUS")
            .pathsToMatch("/api/*/status/**", "/ping")
            .packagesToScan(API_PACKAGE_NAME)
            .addOpenApiCustomizer(openApi ->
                openApi.info(
                    new Info()
                        .title("Business Status API")
                        .description("IF-011 - B2B Status API.")
                        .version(buildProperties.getVersion())
                )
            )
            .addOpenApiCustomizer(jsonNodeSchemaCustomizer())
            .addOpenApiCustomizer(pingIsPublicCustomizer())
            .build();
    }

    @Bean
    public GroupedOpenApi trust() {
        return GroupedOpenApi.builder()
            .group("B2B_TRUST")
            .pathsToMatch("/api/*/trust/**", "/ping")
            .packagesToScan(API_PACKAGE_NAME)
            .addOpenApiCustomizer(openApi ->
                openApi.info(
                    new Info()
                        .title("Business Trust API")
                        .description("IF-014 - B2B Trust API.")
                        .version(buildProperties.getVersion())
                )
            )
            .addOpenApiCustomizer(jsonNodeSchemaCustomizer())
            .addOpenApiCustomizer(pingIsPublicCustomizer())
            .build();
    }

    @Bean
    public GroupedOpenApi saferPay() {
        return GroupedOpenApi.builder()
            .group("B2B_PAYMENT")
            .pathsToMatch("/api/*/saferpay/**", "/ping")
            .packagesToScan(API_PACKAGE_NAME)
            .addOpenApiCustomizer(openApi ->
                openApi.info(
                    new Info()
                        .title("Business Payment API")
                        .description("IF-016 B2B Payment API.")
                        .version(buildProperties.getVersion())
                )
            )
            .addOpenApiCustomizer(jsonNodeSchemaCustomizer())
            .addOpenApiCustomizer(pingIsPublicCustomizer())
            .build();
    }
}
