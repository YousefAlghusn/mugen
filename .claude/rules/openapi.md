---
paths:
  - "**/config/OpenApiConfig.java"
  - "**/config/SecurityConfig.java"
  - "**/controller/**/*.java"
  - "shared/mugen-web/src/main/java/com/mugen/web/openapi/**"
---

# API docs (OpenAPI / Swagger)

springdoc **3.x** — the Boot 4 line (2.x targets Boot 3 and does not work here). Version
from `springdoc-openapi-bom` in the root pom; a service declares
`springdoc-openapi-starter-webmvc-ui` with no version. `mugen-auth` is the reference.

- **Build the document from configuration, never literals.** Cookie names, TTLs and limits
  come from the `@ConfigurationProperties` the service runs on, via a `@Bean OpenAPI`.
  `MugenApiDocs.version(...)` and `bearerScheme(...)` do the shared parts.
- **No global security requirement** — it marks token-issuing endpoints as needing one.
  `@SecurityRequirement` on the classes that need it; test both directions.
- Endpoints are documented by **javadoc** (springdoc reads it via therapi), never javadoc
  *and* `@Operation`.
- `@CookieValue` parameters are `@Parameter(hidden = true)`: springdoc publishes the raw
  `${...}`. Describe the cookie as a security scheme.
- `paths-to-match` limits the document to the service's own `/api/**`.
- Permit the springdoc paths **explicitly** in SecurityConfig and pin it with a test —
  docs behind a 401 still look fine to a logged-in developer.
- `springdoc.api-docs.enabled` and `springdoc.swagger-ui.enabled` are both off in the
  `docker` profile, both env-overridable.
