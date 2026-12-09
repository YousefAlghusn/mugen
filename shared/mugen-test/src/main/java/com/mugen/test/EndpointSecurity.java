package com.mugen.test;

import com.jayway.jsonpath.JsonPath;
import com.mugen.web.openapi.MugenApiDocs;
import com.mugen.web.security.PublicEndpoints;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * The security invariant every resource server shares: an operation is open exactly when
 * its handler is {@code @PublicEndpoint} — in the filter chain and in the API document.
 */
public final class EndpointSecurity {

    private EndpointSecurity() {
    }

    /**
     * Every operation under {@code pathsToMatch} (springdoc's own filter) as
     * {@code "/api/v1/users/{userId} get"} to its handler. Across all handler mappings:
     * actuator contributes a second one, so asking for the bean by type throws.
     */
    public static Map<String, HandlerMethod> operations(ApplicationContext context, List<String> pathsToMatch) {
        Map<String, HandlerMethod> operations = new LinkedHashMap<>();
        AntPathMatcher matcher = new AntPathMatcher();

        context.getBeansOfType(RequestMappingHandlerMapping.class).values().forEach(handlerMapping ->
                handlerMapping.getHandlerMethods().forEach((mapping, handler) -> {
                    if (mapping.getPathPatternsCondition() == null) {
                        return;
                    }
                    mapping.getPathPatternsCondition().getPatterns().forEach(pattern -> {
                        String path = pattern.getPatternString();
                        if (pathsToMatch.stream().noneMatch(filter -> matcher.match(filter.strip(), path))) {
                            return;
                        }
                        mapping.getMethodsCondition().getMethods().forEach(method ->
                                operations.put(path + " " + method.name().toLowerCase(Locale.ROOT), handler));
                    });
                }));

        assertThat(operations).as("no operation matched %s — the invariant would pass vacuously", pathsToMatch)
                .isNotEmpty();
        return operations;
    }

    /**
     * Each operation called with no token: a public one reaches its handler, any other is
     * refused by the entry point. The status cannot tell them apart — a public handler may
     * answer 401 itself — but the {@code WWW-Authenticate} challenge can: only the entry point sets it.
     */
    public static void assertChainOpensExactlyThePublicEndpoints(MockMvc mvc, Map<String, HandlerMethod> operations)
            throws Exception {
        for (Map.Entry<String, HandlerMethod> operation : operations.entrySet()) {
            String[] id = operation.getKey().split(" ");
            MvcResult result = mvc.perform(request(HttpMethod.valueOf(id[1].toUpperCase(Locale.ROOT)), concreteUri(id[0])))
                    .andReturn();
            String challenge = result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE);

            if (PublicEndpoints.isPublic(operation.getValue())) {
                assertThat(challenge).as("%s is @PublicEndpoint and must reach its handler", operation.getKey())
                        .isNull();
            } else {
                assertThat(result.getResponse().getStatus())
                        .as("%s is not @PublicEndpoint and must be refused", operation.getKey())
                        .isEqualTo(401);
                assertThat(challenge).isNotNull();
            }
        }
    }

    /**
     * The document asks for the bearer token on an operation exactly when its handler is
     * not public. Silent when wrong: every request still works, only the docs lie.
     */
    public static void assertDocumentAgreesWithTheChain(MockMvc mvc, Map<String, HandlerMethod> operations)
            throws Exception {
        String document = Responses.body(mvc.perform(get("/v3/api-docs")).andReturn());

        Map<String, Map<String, Map<String, Object>>> paths = JsonPath.read(document, "$.paths");

        operations.forEach((id, handler) -> {
            String[] parts = id.split(" ");
            Map<String, Object> documented = paths.getOrDefault(parts[0], Map.of()).get(parts[1]);
            assertThat(documented).as("%s is a handler but is missing from the document", id).isNotNull();
            Object security = documented.get("security");

            assertThat(security != null && security.toString().contains(MugenApiDocs.BEARER_SCHEME))
                    .as("%s is%s @PublicEndpoint", id, PublicEndpoints.isPublic(handler) ? "" : " not")
                    .isEqualTo(!PublicEndpoints.isPublic(handler));
        });
    }

    /** A path template made into something a request can be sent to; the value is never read. */
    private static String concreteUri(String pathPattern) {
        return pathPattern.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
    }
}
