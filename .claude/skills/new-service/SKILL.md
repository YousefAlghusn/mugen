---
name: new-service
description: Use when starting a Mugen service listed in CLAUDE.md that has no module under services/ yet (mugen-post, mugen-feed, mugen-notification, mugen-payment, mugen-video, mugen-transcode, mugen-search).
argument-hint: "<service name, e.g. mugen-feed>"
---

# New service: $ARGUMENTS

`services/mugen-user` is the reference — copy its shape, not its domain. Read its files
before writing yours; everything below is what it already does.

Plan the service first with superpowers:writing-plans (its tasks are in `docs/dev/tasks.md`;
that is the spec, so skip brainstorming unless the task leaves a real design choice open),
then build each behaviour test-first with superpowers:test-driven-development under the
bar in `.claude/rules/testing.md`.

## 1. Module
- `services/<name>/pom.xml`, parent `mugen-parent`; add `<module>` to the root pom.
- Starters for the job, no versions (the root pom's BOMs pin them). Always:
  `mugen-shared`, `mugen-web`, web + security + validation + oauth2-resource-server,
  actuator, `micrometer-registry-prometheus`, tracing (otel bridge + otlp exporter),
  eureka client, `spring-cloud-starter-config`, `springdoc-openapi-starter-webmvc-ui` +
  `therapi-runtime-javadoc`. Test scope: `mugen-test` plus the Testcontainers module for
  each store (`org.testcontainers:postgresql`, `mongodb`, `minio`, ...).
- Add `mugen-outbox` when a Kafka publish must be atomic with a JPA write;
  `mugen-storage` for MinIO. Shared pieces that exist are used, not rewritten.

## 2. Main code — `com.mugen.<short>`
- `<Short>Application` with `@SpringBootApplication`.
- `config/SecurityConfig` — `resourceServerSecurity.configure(http).build()`, nothing
  more unless the service adds a filter.
- `config/OpenApiConfig` — `@Bean OpenAPI` built from the service's own properties, with
  `MugenApiDocs.version(...)` and `MugenApiDocs.bearerScheme(...)`.
- `exception/<Short>Exceptions` — nested subclasses of mugen-web's typed exceptions, each
  `@ApiError(code = ErrorCode.X, ...)` (new codes go in mugen-shared's `ErrorCode`); the
  handler is mugen-web's, never a second one.
- Topic names from `com.mugen.shared.event.Topics`; claims from `TokenClaims`. If a topic
  is new, add it there *and* to `config/kafka/init-topics.sh`.
- Pagination through `CursorPages` / `Cursor.decodeOrStart`.
- `src/main/resources/keys/public.pem` copied from mugen-auth (only the public key).

## 3. Configuration
- `application.yml`: port `${<SHORT>_SERVICE_PORT:80xx}`, graceful shutdown,
  `include-stacktrace/message: never`, `optional:configserver:` import, virtual threads,
  every value `${MUGEN_X:localhost-default}`, `spring.mvc.problemdetails.enabled: true`,
  JPA `ddl-auto: validate` + `open-in-view: false` where JPA is used.
- `application-docker.yml` swapping hostnames; Swagger off there.
- `config-repo/<name>.yml` if central config applies; new env vars in `.env.example`
  Section B.
- Flyway `V1__...sql` for every relational table; outbox DDL location if used.

## 4. Tests — at least these, each earning its place
- `integration/ResourceServerTest` — the chain: no token 401, refresh/wrong-type token
  refused, valid token passes, docs paths public.
- `integration/<Flow>Test` per business flow, against real containers, including any
  `@Transactional` or race the service relies on.
- `unit/` only for real decisions (a rule, a mapping); `slice/` for an HTTP contract
  that is not already covered end to end.
- `support/Tokens extends TokenSigner` (`@Fixture`), object-mother fixtures.
- `src/test/resources/application-test.yml` switches external systems off.

## 5. Deployment
`Dockerfile` + `Dockerfile.dockerignore` copied from mugen-user (layered jar, non-root,
`MaxRAMPercentage`). The gateway route usually exists already in `mugen-gateway`'s
`application.yml`; give it the circuit breaker and fallback mugen-user's route has.

## 6. Close
Run the `verify` skill, run the service for real through the gateway, have the
`test-auditor` agent review the suite, then `finish-task`.
