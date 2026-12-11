package com.mugen.search.config;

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
    OpenAPI searchOpenApi(ObjectProvider<BuildProperties> buildProperties) {
        return new OpenAPI()
                .info(new Info()
                        .title("Mugen Search API")
                        .version(MugenApiDocs.version(buildProperties))
                        .description("""
                                Full-text search over users and posts.

                                **Reached through the gateway in every real deployment** — the port this \
                                document was served from is a development convenience. Paths are unchanged \
                                by the hop.

                                ### Freshness
                                The index is a read model fed by events, so a post or a profile change \
                                appears in results shortly after it happens, not at once.

                                ### Paging
                                Results come as `{ items, nextCursor }`. Pass `nextCursor` back unchanged \
                                for the next page; it is opaque and absent on the last page.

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
