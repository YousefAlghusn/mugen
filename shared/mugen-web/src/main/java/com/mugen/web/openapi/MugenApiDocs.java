package com.mugen.web.openapi;

import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;

/** What every service's OpenAPI document shares with the customizers that fill it in, and with each other. */
public final class MugenApiDocs {

    /** The scheme behind Swagger UI's "Authorize" button. */
    public static final String BEARER_SCHEME = "bearerAuth";

    /**
     * The RFC 9457 body every failure has. Referenced from inside a response's media
     * type by {@code ApiErrorResponsesCustomizer} — never as the response itself, since
     * OpenAPI drops a {@code $ref}'s siblings and the description would go with them.
     */
    public static final String PROBLEM_SCHEMA = "Problem";

    public static final String PROBLEM_SCHEMA_REF = "#/components/schemas/" + PROBLEM_SCHEMA;

    public static final String PROBLEM_MEDIA_TYPE = "application/problem+json";

    private MugenApiDocs() {
    }

    /**
     * HTTP bearer with a JWT format — what makes Swagger UI's "Authorize" send an
     * {@code Authorization} header. Register it under {@link #BEARER_SCHEME}, the name
     * {@code SecurityRequirementCustomizer} attaches to every secured operation.
     */
    public static SecurityScheme bearerScheme(String description) {
        return new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description(description);
    }

    /**
     * The artifact's version from the {@code build-info} goal, so no service keeps a
     * literal that goes stale. {@code dev} when started from an IDE without Maven.
     */
    public static String version(ObjectProvider<BuildProperties> buildProperties) {
        BuildProperties build = buildProperties.getIfAvailable();
        return build == null ? "dev" : build.getVersion();
    }
}
