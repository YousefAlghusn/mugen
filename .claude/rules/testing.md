---
paths:
  - "**/src/test/**"
  - "shared/mugen-test/**"
---

# Testing

Three tiers. **A test belongs to the lowest tier that can see the failure it is written
for** — that is the whole rule, and the tiers exist so "lowest" has an answer.

The tier is the **directory**, and the directory picks the runner, so the two cannot
disagree by forgetting to rename a class:

| Tier | `src/test/java/<base>/…` | Annotation | Runner | Sees |
|---|---|---|---|---|
| unit | `unit/` | `@UnitTest` | surefire | decisions — a rule, a mapping, a state machine. No Spring. |
| slice | `slice/` | `@SliceTest(Controller.class)` | surefire | the HTTP contract: status, headers, cookie attributes, problem bodies |
| integration | `integration/` | `@IntegrationTest` | failsafe | proxies, transactions, real database semantics |

## What a test has to earn
A test earns its place by **failing when behaviour breaks, and only then**. Coverage is
not the bar: a suite that goes red on a rename gets ignored on the one day it is right.
We do not test every little thing.

**Worth a test**, at the lowest tier that can see it:
- **Security decisions** — who is refused, what is never disclosed. Both directions: the
  refusal *and* the case that must still pass.
- **Rules and state machines** — rotation, replay, linking, backoff, counters.
- **Silent failure modes** — a wrong answer that still returns 200: an event nobody
  publishes, a validation that never runs, a document promising what the chain does not do.
- **Anything a proxy implements** — `@Transactional`, `@Async`, `@Cacheable`,
  `@PreAuthorize`: integration tier, no exceptions. A subject built with `new` has no
  proxy, so the annotation is inert and the test cannot tell you.
- **Concurrency the database decides** — races on a unique key or a row count.
- **A bug that reached a running service**, pinned at the tier that could have seen it.

**Not worth one**: configuration literals, framework behaviour, getters, Lombok, javadoc
prose, that a bean exists, a constant equal to itself, a mock returning what it was told.

Four ways to fail the bar while looking like coverage:
- **Restatement** — a literal copied from the source; it cannot fail for a reason that matters.
- **Brittle** — an incidental detail: prose, a title, an order nothing depends on.
- **Hand-listed** — enumerating what exists today; it cannot fail when something is *added*.
- **Mock choreography** — `verify(x).save(...)` on every collaborator. Assert the
  outcome a caller can observe; verify an interaction only when the interaction *is* the
  behaviour (an event published, a key revoked).

Against them, the **invariant**: state the rule, and derive its *subjects* from where
production derives them (`ErrorCode.values()`, the handler mappings). One test then holds
for every endpoint mugen will ever have. *Expected values* are the opposite: a literal or
a hand-checked fixture, never computed by the code under test.

## Writing one — superpowers:test-driven-development, under this bar
- **Name the break first.** Before the body, say which realistic production change makes
  it fail. If the only answer is "someone edited the source", do not write it.
- **Watch it fail.** A test never seen red may not test anything. Write it before the
  code, or break the code on purpose and watch it go red, then restore. The bar decides
  *which* tests exist — not "every new method has one".
- **Mutation check before finishing:** wrong branch, missing side effect, default
  return, missing validation. A realistic mutation no test catches is an unprotected
  behaviour or a tautological test.
- A finished suite gets the `test-auditor` agent's review.

- **URL paths stay literal.** `/api/v1/auth/login` is a public contract; a test reading
  it from the controller's constant could never notice the contract changing.
- **One reason to fail.** A test red for two unrelated changes gets "fixed" by deleting
  whichever assertion is inconvenient that day.

## Reliability — a test that fails must mean something
- **No sleeps.** Wait for a condition (Awaitility, a latch), never for a duration.
- **No wall clock in a decision.** Inject a `Clock`; a test that passes at 23:59 and
  fails at 00:00 is a test nobody trusts again.
- **No shared mutable state between tests.** Each test makes its own users with fresh
  ids from the fixture; never depend on another test's rows or on method order.
- **Assert on the observable result** — status, body, row, event — not on log lines.
- **Name the behaviour**: `refreshWithAnOldVersionRevokesTheSession`, not `testRefresh2`.
  `@Nested` groups by situation when a class has more than one.

## Infrastructure (mugen-test)
- **`shared/mugen-test` owns the tiers.** A service declares it once at test scope and
  gets JUnit, AssertJ, Mockito, spring-test, spring-security-test and Testcontainers. Tier
  definitions live in its `package-info.java`.
- **A service declares nothing** — no annotation composed over the three, no container, no
  property preamble.
- **Containers follow the classpath.** `MugenContainers` starts SQL Server when the
  service has `org.testcontainers:mssqlserver` *and* the JDBC driver, Redis with Spring Data
  Redis, MinIO with the SDK and `org.testcontainers:minio`. Override with
  `mugen.test.containers.<technology>.{enabled,image}`.
- **Container beans are user configuration, not auto-configuration** — auto-config
  registers too late and `DataSourceAutoConfiguration` has already resolved localhost.
- **Test config goes in `src/test/resources/application-test.yml`**, never `properties` on
  a class: each distinct configuration is another cached context *and another database*.
  Never a test `application.yml` — it shadows the real one.
- **Mocking, one tool per tier.** unit: Mockito `@Mock`. slice: `@MockitoBean` freely.
  integration: as little as possible — switch the external system off in
  `application-test.yml` instead.
- **Tokens for a resource server** come from `TokenSigner`: `@Fixture class Tokens extends
  TokenSigner` in `support/`.
- **Fixtures are the service's own**, in `support/`, `@Fixture`, autowired, written as an
  object mother returning a fluent builder. Never shared across services — a fixture is a
  bounded context.
- `@ServiceConnection` factories are split per technology in Boot 4 (`spring-boot-jdbc`,
  `spring-boot-data-redis`), not in `spring-boot-testcontainers`.
- `shared/mugen-web` cannot use `@UnitTest` (mugen-test depends on it); its tests are
  plain JUnit in `unit/`.
