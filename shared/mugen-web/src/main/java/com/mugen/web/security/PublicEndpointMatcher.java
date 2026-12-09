package com.mugen.web.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.condition.PathPatternsRequestCondition;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.pattern.PathPattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Matches requests whose handler is annotated {@link PublicEndpoint}.
 * <p>
 * Decided by path and verb, not by resolving the handler per request, which would run
 * the handler mapping and its interceptors before security had decided anything. But
 * over <em>every</em> mapping, with the most specific match deciding as it does in MVC:
 * a public {@code /{userId}} must not open the secured {@code /me} beside it.
 */
public final class PublicEndpointMatcher implements RequestMatcher {

    private final ObjectProvider<RequestMappingHandlerMapping> handlerMappings;

    /**
     * Built on first use rather than in the constructor. This matcher is injected
     * into the {@code SecurityFilterChain} bean, and reading the handler mapping
     * there would force Spring MVC's infrastructure to initialise in the middle of
     * security configuration.
     */
    private volatile List<Route> routes;

    public PublicEndpointMatcher(ObjectProvider<RequestMappingHandlerMapping> handlerMappings) {
        this.handlerMappings = handlerMappings;
    }

    @Override
    public boolean matches(HttpServletRequest request) {
        PathContainer path = PathContainer.parsePath(request.getRequestURI().substring(request.getContextPath().length()));
        RequestMethod method = RequestMethod.resolve(HttpMethod.valueOf(request.getMethod()));

        return routes().stream()
                .filter(route -> route.matches(method, path))
                .min(Comparator.comparing(Route::pattern, PathPattern.SPECIFICITY_COMPARATOR))
                .map(Route::isPublic)
                .orElse(false);
    }

    private List<Route> routes() {
        List<Route> resolved = this.routes;
        if (resolved == null) {
            synchronized (this) {
                resolved = this.routes;
                if (resolved == null) {
                    resolved = scan();
                    this.routes = resolved;
                }
            }
        }
        return resolved;
    }

    private List<Route> scan() {
        List<Route> routes = new ArrayList<>();
        for (RequestMappingHandlerMapping handlerMapping : handlerMappings) {
            handlerMapping.getHandlerMethods().forEach((mapping, handler) -> {
                PathPatternsRequestCondition paths = mapping.getPathPatternsCondition();
                if (paths == null) {
                    return;
                }
                Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
                boolean isPublic = PublicEndpoints.isPublic(handler);
                paths.getPatterns().forEach(pattern -> routes.add(new Route(pattern, methods, isPublic)));
            });
        }
        return List.copyOf(routes);
    }

    /** One mapping's pattern, the verbs it accepts (none means every verb), and whether its handler is public. */
    private record Route(PathPattern pattern, Set<RequestMethod> methods, boolean isPublic) {

        boolean matches(RequestMethod method, PathContainer path) {
            return (methods.isEmpty() || methods.contains(method)) && pattern.matches(path);
        }
    }
}
