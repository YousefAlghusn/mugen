---
name: finish-task
description: Close out a completed Mugen task — verify, record decisions in docs/dev/context.md, tick docs/dev/tasks.md, commit and push to the current branch. Use whenever a task or tasks.md item is done; the user wants this done unprompted.
---

# Finish a task

The standing rule: every finished task is committed **and pushed**, without asking.

1. **Verify** with the `verify` skill. A tier that did not run is reported as not run.
   A finished *service* also needs the quality gate: run for real against `docker compose`
   infra, endpoints exercised, Swagger working (see `docs/dev/tasks.md` 2.11 for its shape).
2. **Record** in `docs/dev/context.md` only what code and git history do not already say:
   a new `## Status (<date>) — <what>` entry at the top, decisions with their *why*, and
   traps worth not rediscovering. Mark superseded entries as superseded instead of
   rewriting history. Tick the item in `docs/dev/tasks.md`.
3. **Stage narrowly** — the files this task touched, by path. Never `git add -A` over
   unrelated in-flight work. Check `git status` for stray files and that no secret is
   staged (`.env`, `**/keys/private.pem`; `public.pem` *is* committed).
4. **Commit** — conventional prefix and scope (`feat(user):`, `refactor(web):`, `test:`,
   `docs:`), a subject that says what changed, a body that says why. End with the
   attribution line the session gives.
5. **Push** to the current branch (`git push origin <branch>`), never to `main` directly.
6. When a whole **service** is done: fast-forward it into main and branch for the next —
   `git checkout main && git merge --ff-only feat/<x> && git push && git checkout -b feat/<next> && git push -u origin feat/<next>`.
