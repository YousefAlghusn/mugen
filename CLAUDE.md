# Mugen

Infinite content. Infinite community. Reddit + YouTube platform, built as an enterprise
learning project on Java 21 + Spring Boot 4.1.x. This repo is meant to be the reference
for good code: readable, simple, SOLID.

Area rules load on their own when you touch matching files (`.claude/rules/`): testing,
API docs, deployment. Decisions and their reasoning live in `docs/dev/context.md`; the
checklist in `docs/dev/tasks.md`.

## How to work
The superpowers skills are the process; these project choices override their defaults.

| When | Use | Project override |
|---|---|---|
| Starting work on something touched before | claude-mem:mem-search | Memory only — see below |
| Starting a service or a multi-step task | superpowers:writing-plans, then `/new-service` | `tasks.md` is the spec — brainstorm only an open design choice; work through it without pausing to ask |
| Writing any behaviour | superpowers:test-driven-development | The bar in `.claude/rules/testing.md` decides which tests exist; every test is still seen red first |
| A failure, bug or unexpected behaviour | superpowers:systematic-debugging | Pin the bug at the lowest tier that could have seen it |
| A schema change | `/add-migration` | — |
| About to say it works | `/verify` (superpowers:verification-before-completion) | A tier that did not run is "not run" |
| Tests added or a suite finished | the `test-auditor` agent | — |
| Reviewing a change / acting on review | `/code-review`, the pr-review-toolkit agents, superpowers:receiving-code-review | `silent-failure-hunter` on any catch or fallback; `archify-pr` only for a material diff |
| Explaining or auditing the architecture | archify, claude-mem:pathfinder | Output lands in `.archify/`, never committed; decisions go to `docs/dev/context.md` |
| Building services in parallel | `/orchestrate-services` (lead), `/build-service` (one per service) | Design in `docs/superpowers/specs/2026-12-11-multi-agent-flow-design.md`; `scripts/agent-gate.sh` gates every task |
| Task done | `/finish-task` | Commit and push unasked; replaces finishing-a-development-branch's menu |
| Editing a skill, rule or this file | superpowers:writing-skills | Skill descriptions say *when*, never the workflow |

Service builds run one worktree and branch per service, reviewed by subagents per task;
other work stays on one branch without worktrees. claude-mem is memory, not process: its
`make-plan`, `do`, `build` and work-state lists stay unused, so there is one plan, superpowers'.

## Commands
Always `./mvnw` (`.\mvnw.cmd` on Windows), never a bare `mvn` — the wrapper pins Maven
3.9.9 and there may be no Maven installed. JDK 21 is enforced by maven-enforcer.

- Unit + slice tiers, no Docker: `./mvnw test`
- All three tiers (needs Docker for Testcontainers): `./mvnw verify`
- One module and what it needs: `./mvnw -pl services/mugen-user -am verify`
- Build: `./mvnw clean package -DskipTests`
- Infra: `docker compose up -d` / `docker compose down` (`-v` wipes volumes)
- Run a service on the host: `cd services/mugen-auth && ../../mvnw spring-boot:run`

## Architecture rules
- Services NEVER share data or call each other's DB directly. One Redis, Kafka or MinIO
  is shared *infrastructure*; a key, topic or bucket two services touch is a contract in
  mugen-shared (`RevocationKeys`), every other key is prefixed by its owner (`feed:`)
- Another service's data is a local read model fed by its events. HTTP only where stale
  is wrong, not merely old — behind a Resilience4j circuit breaker with a stated fallback
- All async communication via Kafka; outbox for any publish atomic with a DB write
- An event is a record in `com.mugen.shared.event`, on main before either side is
  built. Fields are add-only; removing one means a new topic. No PII on Kafka — ids only
- REST everywhere; GraphQL in mugen-post only, a deliberate exception
- `shared/` changes on its own branch, merged before the service that needs it starts. A
  service's work never edits `shared/`; it stops and asks for the contract
- Gateway is the ONLY entry point — clients never call services directly
- Cursor pagination everywhere (`CursorPages`, `{ items, nextCursor }`) — never OFFSET
- Presigned URLs for all MinIO file serving — never stream files through a service
- All schemas managed by Flyway migrations
- A name two services must agree on is defined once in mugen-shared — `Topics`,
  `TokenClaims`, `RevocationKeys` — never retyped as a local constant or property
- Shared *infrastructure* goes in `shared/`; shared *domain* never does

## Modules
`shared/`: mugen-shared (cross-service contracts), mugen-web (error contract, resource
server chain, OpenAPI, pagination), mugen-test (the test tiers), mugen-outbox (JPA
outbox), mugen-storage (MinIO + presigned URL cache).

| Service | Owns | Store |
|---|---|---|
| mugen-auth | JWT, SSO, sessions | SQL Server, Redis |
| mugen-gateway | routing, rate limiting, token check | Redis |
| mugen-user | profiles, follows, avatars | Postgres, MinIO |
| mugen-post | posts (GraphQL), outbox | MongoDB |
| mugen-feed | cache-aside feed | Redis + MongoDB |
| mugen-notification | WebSocket fan-out | Redis + MongoDB |
| mugen-payment | idempotency, saga | Postgres |
| mugen-video | chunked upload, HLS | MongoDB + MinIO |
| mugen-transcode | FFmpeg worker | — |
| mugen-search | bulk indexing | Elasticsearch |

Stack: Spring Cloud 2025.1.x (gateway on `spring-cloud-gateway-server-webflux`), Kafka in
KRaft mode, Eureka, Config Server (`config-repo/` served by `config-server/`, imported
`optional:`), Jaeger + Prometheus + Grafana + Loki.

## Auth / token design
- Access token: RS256, 15 min, claims {userId, sessionId, roles}; Angular memory only
- Refresh token: RS256, 30 days, claims {sessionId, version}; HttpOnly; Secure;
  SameSite=Strict; Path=/api/v1/auth
- Rotation = `token_version++`; a version mismatch on refresh is a replay → revoke the session
- Gateway verifies with public.pem — zero DB calls; revoked sessions are a Redis key
  (15 min TTL) it checks on every request

## Kafka topics and buckets
| Topic | Producer | Consumers |
|---|---|---|
| mugen.user.registered | auth | user, search |
| mugen.user.profile-updated | user | feed, notification, search |
| mugen.user.followed | user | feed, notification |
| mugen.user.unfollowed | user | feed, notification |
| mugen.post.created | post | feed, search, notification |
| mugen.post.liked | post | notification, feed |
| mugen.video.transcode.jobs | video | transcode |
| mugen.video.progress.events | transcode | video, notification |
| mugen.payment.completed | payment | notification |

Buckets `mugen-avatars`, `mugen-raw`, `mugen-hls`, `mugen-media` — never public; presigned
GET URLs live 60 min and are cached in Redis for 50.

## Errors
Exception hierarchy and RFC 9457 handler after https://github.com/Dancan254/exception-handling:
`AppException` → typed subclasses, one `GlobalExceptionHandler` (mugen-web), every body
`application/problem+json` with `code` and `traceId` (and `errors[]` on validation), built
by `Problems`. Never expose a raw exception message. `spring.mvc.problemdetails.enabled:
true` everywhere except the gateway, whose reactive `GatewayExceptionHandler` renders alone.

## Naming — injected dependencies
- **Default: camelCase of the type** — `sessionService`, `jwtProperties`. Never bare
  `properties`.
- **Repositories: the plural entity** — `users`, `sessions`, `outboxEvents`. So a service
  keeps its suffix: `sessions` is the repository, `sessionService` the service.
- **Infrastructure clients: the technology** — `redis`, `kafka`, `json`, `restClient`.
- Two beans of one type each take a qualifier: `refreshTokenDecoder`.
- Packages: `com.mugen.<service>`.

## Logging
Logs are read during an incident by someone who is not you.
- ERROR: the service cannot do its job. WARN: one request failed in a way worth noticing.
  INFO: a state change worth one production line. DEBUG: per-request diagnosis.
- **Every error response has a matching log line** carrying its traceId — including the
  4xx paths Spring handles for you.
- On 4xx log a framework exception's **type, not its message**: Spring builds those from
  the input, so the message can quote a password.
- `key={}` for every identifier (`userId={}`); one capitalised sentence, no full stop,
  `{}` placeholders, no component prefix.
- **Never log PII or secrets** — emails, passwords, tokens, OAuth state, PKCE verifiers,
  cookies, Authorization headers. Log the id.
- Pass the throwable as the trailing argument when the stack matters.

## Comments
- A comment answers **why**; if it restates the line, delete it.
- One claim, three lines at most. Longer is a design decision: put it in
  `docs/dev/context.md` and leave a pointer.
- Type javadoc is one sentence. Never javadoc *and* `@Operation` — springdoc reads javadoc.
- Keep, compressed: framework traps, security reasoning, non-obvious constraints.
- No banners or section dividers.

## Testing, in one paragraph
Three tiers picked by directory — `unit/` (`@UnitTest`, no Spring), `slice/`
(`@SliceTest`, the HTTP contract), `integration/` (`@IntegrationTest`, Testcontainers,
anything a proxy implements). A test belongs to the lowest tier that can see its failure,
and earns its place by **failing when behaviour breaks, and only then**. Full rules load
from `.claude/rules/testing.md` when you open a test.

## Dev vs deploy
Root `compose.yml` is infrastructure only; services run on the host in development and
reach infra at `localhost:<port>`. Each service's own `Dockerfile` is for deployment.
Details in `.claude/rules/deployment.md`.
