# Architecture Rules Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the five approved architecture decisions true in code and in CLAUDE.md.

**Architecture:** Contracts live in mugen-shared; this changes one event, adds one, and writes the rules down.

**Tech Stack:** Java 21, Spring Boot 4.1, Jackson 3, Kafka.

**Spec:** `docs/superpowers/specs/2026-12-11-architecture-rules-design.md`

## Global Constraints
- No PII on Kafka; event fields are add-only; a removed field is breaking.
- Every shared change runs the full `./mvnw verify`.

## Review Focus
- An auth still running old code publishes `email`: consumers must still parse it (`ignoreUnknown` covers it; `unknownFieldsAreIgnored` keeps the email in its JSON as the "old producer" field).
- A consumer must never see `email` from a new producer: the round-trip test fails to compile if the record still has it.

---

### Task 1: Drop `email` from `UserRegisteredEvent`

**Files:**
- Modify: `shared/mugen-shared/src/main/java/com/mugen/shared/event/UserRegisteredEvent.java`
- Modify: `services/mugen-auth/src/main/java/com/mugen/auth/service/UserEventPublisher.java:33`
- Test: `shared/mugen-shared/src/test/java/com/mugen/shared/unit/DomainEventContractTest.java`,
  `services/mugen-user/src/test/java/com/mugen/user/integration/UserRegisteredConsumerTest.java`

**Interfaces:**
- Produces: `record UserRegisteredEvent(UUID eventId, UUID userId, String username, Instant occurredAt)`

- [ ] Step 1: Add `aRegistrationCarriesNoEmail` to `DomainEventContractTest`: serialise a registration, assert the JSON has no `"email"` key. Run `./mvnw -o -pl shared/mugen-shared test` — FAIL (compiles today with the 5-arg record only after Step 2; until then assert via the existing constructor and see it fail on the key).
- [ ] Step 2: Remove the `email` component; fix the three constructor calls. `unknownFieldsAreIgnored` keeps `"email"` in its JSON as an old producer's field.
- [ ] Step 3: Delete `UserRegisteredConsumerTest.keepsNoEmail` — the event no longer carries one, so it cannot fail.
- [ ] Step 4: `./mvnw -o verify` — green on all modules.

### Task 2: Add `UserProfileUpdatedEvent`

**Files:**
- Create: `shared/mugen-shared/src/main/java/com/mugen/shared/event/UserProfileUpdatedEvent.java`
- Modify: `Topics.java` (`USER_PROFILE_UPDATED = "mugen.user.profile-updated"`), `config/kafka/init-topics.sh`
- Test: `DomainEventContractTest.allEventTypes`

**Interfaces:**
- Produces: `record UserProfileUpdatedEvent(UUID eventId, UUID userId, String displayName, String avatarKey, Instant occurredAt) implements DomainEvent`, `@JsonIgnoreProperties(ignoreUnknown = true)`; `avatarKey` nullable.

- [ ] Step 1: Add the event to `allEventTypes` — compile failure is the red.
- [ ] Step 2: Create the record, the constant, the topic line.
- [ ] Step 3: `./mvnw -o -pl shared/mugen-shared test` — green.

### Task 3: Write the rules down
- [ ] CLAUDE.md "Architecture rules" and the Kafka topics table; `docs/dev/context.md` entry; `docs/dev/tasks.md` item for mugen-user to publish the new event.
- [ ] `/finish-task`: verify, commit, push.
