package com.mugen.notification.config;

import com.mugen.web.openapi.MugenApiDocs;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The document Swagger UI renders and {@code /v3/api-docs} serves. */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI notificationOpenApi(ObjectProvider<BuildProperties> buildProperties) {
        return new OpenAPI()
                .info(new Info()
                        .title("Mugen Notification API")
                        .version(MugenApiDocs.version(buildProperties))
                        .description("""
                                The inbox of notifications other users' actions produce.

                                **Reached through the gateway in every real deployment** — the port this \
                                document was served from is a development convenience. Paths are unchanged \
                                by the hop.

                                ### Identity
                                Every request is scoped to the caller: the inbox is the token's user's, and \
                                no one reads or marks another user's notifications.

                                ### Errors
                                Every failure is an RFC 9457 `application/problem+json` document carrying a \
                                `code` and a `traceId`. Quote the `traceId` when reporting a problem.
                                """)
                        .license(new License().name("Apache-2.0")))
                .components(new Components()
                        .addSecuritySchemes(MugenApiDocs.BEARER_SCHEME, MugenApiDocs.bearerScheme(
                                "The access token from mugen-auth. Verified here with its public key; "
                                        + "this service never calls back.")));
    }
}
