# Architecture rules — final decisions

**Status:** proposed, awaiting approval · 2026-12-11

## Why now
Parallel agents will each build a service at the same time. Anything two services must agree
on has to be fixed *before* they start, or each agent invents its own version. These five
decisions are the rules that were open; everything else in CLAUDE.md stays as written.

Diagram of the current system: `.archify/architecture-mugen-20261211-135404/mugen-architecture.html`
(local, not committed). Archify's code diagnosis found no structural problems.

## 1. Event contracts — keep, write down, tighten one thing
Already true in the code (`DomainEvent`, the records in `com.mugen.shared.event`):
- every payload is a record in mugen-shared, keyed by its `Topics` constant;
- `eventId` is stable across retries and consumers deduplicate on it;
- `@JsonIgnoreProperties(ignoreUnknown = true)`, so fields are **add-only**;
- removing or renaming a field is a breaking change and gets a new topic.

**Decision:** promote this to a CLAUDE.md rule, plus:
- **The record exists before either side is built.** A service agent consumes or produces
  only events already on main.
- **No PII on Kafka.** `UserRegisteredEvent.email` goes: mugen-user never reads it. Search
  indexes usernames, not emails. Removing a field is breaking, so this happens now, while
  the only consumer is ours and the topic has no history worth keeping.

*Alternative rejected:* a schema registry with Avro. It adds an infrastructure piece to
enforce what one module of records and a round-trip test already enforce.

## 2. Getting another service's data — events first, HTTP only for freshness
**Decision:** a service that needs another's data keeps its **own read model, fed by
events** (feed and notification keep the username and avatar key from `user.*` events).
HTTP enrichment is the exception, used only where stale data is wrong rather than merely
old, always behind a Resilience4j circuit breaker with a stated fallback.

*Why:* an agent building feed can build and test it without mugen-user running. With
HTTP-first, every service needs its neighbours up, and one slow service slows all of them.

*Consequence:* `user.registered` alone cannot keep a read model current. A
`mugen.user.profile-updated` event (display name, avatar key) joins `Topics` before feed or
notification start.

## 3. Shared infrastructure vs shared data
**Decision:** one Redis instance (and one Kafka, one MinIO) is fine; that is infrastructure.
A **key, topic or bucket two services touch is a contract**, defined once in mugen-shared,
as `RevocationKeys` already is. Every other key is prefixed by its owning service
(`auth:`, `gateway:`, `feed:`) and never read by another.

This replaces the ambiguity in "services never share databases": they never share *data*
except through a named contract.

## 4. REST and GraphQL
**Decision:** REST everywhere; GraphQL in mugen-post only, as a deliberate learning
exception. The gateway routes `/graphql` to post. No second GraphQL service without a new
decision here.

## 5. Changing `shared/`
**Decision:** contracts change on their own branch, merged to main **before** any service
agent that needs them starts. A service agent never edits `shared/`; if it needs a
contract, it stops and asks for one. Each shared change runs the full `./mvnw verify`, since
every service compiles against it.

*Why:* `shared/` is the only code all agents touch. One writer at a time is what keeps
parallel work from colliding there.

## What changes when approved
1. CLAUDE.md "Architecture rules": add the rules from decisions 1–5 (about 8 lines).
2. mugen-shared: drop `email` from `UserRegisteredEvent`; add `UserProfileUpdatedEvent` and
   its `Topics` constant; update auth's publisher and the event tests.
3. `docs/dev/context.md`: one entry pointing here.

## Left to the builder
Key prefixes for existing Redis keys, if any lack one; exact fields of
`UserProfileUpdatedEvent` beyond display name and avatar key.
