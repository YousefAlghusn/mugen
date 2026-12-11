# Multi-agent service build — design

**Status:** approved (pilot first, then Paperclip) · 2026-12-11

## Intent
Build Mugen's remaining services in parallel, one agent per service, each step reviewed by
other agents so review stays small and easy. Run non-stop **only** once the flow has proved
it keeps the bar on a real service. Quality comes from hard gates (exit codes), with agent
review on top, never instead.

## Goals, non-goals, anti-goals
- **Goals:** a service built task by task from `docs/dev/tasks.md`; every task reviewed
  before the next starts; services built side by side without touching each other.
- **Non-goals:** the Angular client; mugen-post (stays on `feat/post` as in-progress work).
- **Anti-goals:** a merged service that only an agent ever read; a reviewer whose
  opinion is the only gate; two agents editing one file.

## Approaches (chosen: C)
- **A. Claude app sessions** — one session per service in its own worktree, reporting to
  an orchestrator session. Visible and steerable; stops when the app closes.
- **B. Paperclip** — tickets per task, builder and reviewer agents on heartbeats,
  approval stages, budget caps. Truly non-stop; another platform to configure.
- **C. Pilot on A, then B** — prove the loop on one service, measure what escaped
  review, then give Paperclip the loop that passed. Chosen: it is the only way to
  *know* the flow keeps the bar before letting it run unattended.

## Roles
| Role | Who | Does | Never does |
|---|---|---|---|
| Orchestrator | the lead session | scaffolds, refreshes a phase in `tasks.md`, starts builders, merges | writes service code |
| Builder | one session per service, own worktree, branch `feat/<service>` | one `tasks.md` item at a time, test first, one commit per task | edits outside `services/<service>/` and `config-repo/<service>.yml` |
| Task reviewer | fresh subagent per task (`service-reviewer`, `test-auditor`, `silent-failure-hunter` when a catch or fallback changed) | reviews that one commit against its task and CLAUDE.md | edits code |
| Branch reviewer | `pr-review-toolkit:code-reviewer` on the most capable model | whole-branch review before merge | — |

## The loop, per task
1. Builder picks the next unticked item of its phase (the branch's commit log is the
   progress record; `tasks.md` is ticked by the orchestrator at merge).
2. Test first, under `.claude/rules/testing.md`; one commit, subject `task(<service>): <item>`.
3. **Gate** — `bash scripts/agent-gate.sh <service>`: the diff stays in the service's
   files, no test is disabled, `./mvnw -pl services/<service> -am verify` is green.
4. **Review** — the reviewers above, in fresh context, on that commit only.
5. Findings marked important are fixed in a follow-up commit and go back to step 3.
6. Three failed rounds on one task, a needed `shared/` change, or a design choice the task
   leaves open → the builder **stops and reports**; it never guesses past one.

## Merge, per service
Branch review → orchestrator merges `feat/<service>` into `main` → full `./mvnw verify`
on `main` → push → tick `tasks.md`, log the service in `context.md`.

## What is done once, before any builder
- Contracts on `main` (events, `Topics`, the rules) — the architecture decisions.
- **Module scaffold**: an empty `pom.xml` per planned service and its `<module>` line, on
  `main`, so no builder edits the root pom. Gateway routes and databases already exist.
- The service's phase in `tasks.md` brought up to date with what `shared/` now provides.

## Capacity
6 cores, 32 GB, each verify starts its own containers: at most **3 builders at once**.

## Pilot and the bar for going non-stop
Pilot: **mugen-payment** — depends on no other service, exercises Postgres, Flyway, the
JPA outbox, Redis idempotency and a saga. Done when merged through the full loop.
Then an independent audit of the merged service (`test-auditor` + `/code-review` at
high effort). **Go non-stop only if no important finding escaped the per-task gates.**
Anything that escaped becomes a new gate or reviewer instruction, and the pilot measure
repeats on the next service.

## After the pilot (phase B)
Paperclip company "Mugen": one project per service, one issue per `tasks.md` item;
builder agents on the Claude Code adapter with the same skill; review as an approval
stage run by reviewer agents; budget cap per agent; at most 3 active builders.

## Left to the builder
Everything inside its service that its task, CLAUDE.md and the reference service
(`services/mugen-user`) leave open.
