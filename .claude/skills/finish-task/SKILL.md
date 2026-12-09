---
name: finish-task
description: Use when a Mugen task or docs/dev/tasks.md item is done and its work is not yet committed and pushed, or when a whole service's work is complete.
---

# Finish a task

Standing rule from the user: every finished task is committed **and pushed** without
asking. This replaces the option menu in superpowers:finishing-a-development-branch —
the answer is already given (push the feature branch; fast-forward main per service).

1. **Verify** with the `verify` skill — this run's output, not an earlier one. A finished
   *service* also needs the quality gate: run for real against `docker compose` infra,
   endpoints exercised, Swagger working (`docs/dev/tasks.md` 2.11 has its shape).
2. **Record** in `docs/dev/context.md` only what code and git do not already say: a
   `## Status (<date>) — <what>` entry at the top, decisions with their *why*, traps worth
   not rediscovering. Mark superseded entries as superseded; never rewrite history. Tick
   the item in `docs/dev/tasks.md`.
3. **Stage narrowly** — the files this task touched, by path. Never `git add -A` over
   unrelated in-flight work. Check `git status` for strays, and that no secret is staged
   (`.env`, `**/keys/private.pem`; `public.pem` *is* committed).
4. **Commit** — conventional prefix and scope (`feat(user):`, `refactor(web):`, `test:`,
   `docs:`), a subject saying what changed, a body saying why, the session's attribution
   line last. One commit per logical change.
5. **Push** the current branch: `git push origin <branch>`. Never push to `main` directly.
6. **A whole service done:** merge, then re-verify *the merged result* before pushing it —
   ```
   git checkout main && git merge --ff-only feat/<x>
   ./mvnw -o verify        # on main, before the push
   git push origin main && git checkout -b feat/<next> && git push -u origin feat/<next>
   ```
   If `--ff-only` refuses, stop and report: main moved, and that needs the user.
