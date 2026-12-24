# niskora

A "business brain" that complements BigSeller for a multi-store Indonesian e-commerce business.

Real business data lives in the gitignored `samples/` folder. Never commit it or paste customer data into issues, docs, or commits.

## Verification & API contract

Run the local gate for what the change touches before pushing (`./mvnw verify` in `backend/` with Docker running, `pnpm check` in `frontend/`, `./mvnw spotless:apply` for backend formatting) and commit any regenerated `docs/modules/`, `docs/api/openapi.yaml`, and `frontend/src/lib/api/schema.d.ts` files (`ENG-48`). Endpoint changes work contract first (`ENG-89` to `ENG-91`). Read `docs/agents/verification.md` before modifying backend/frontend code, changing an endpoint, or pushing a branch.

## Context pointers

- Domain docs: single-context `GLOSSARY.md` and `docs/adr/` at the repo root. Read `GLOSSARY.md` and `docs/agents/domain.md` before exploring code, drafting specs, or naming classes.
- Issue tracker and triage: issues, specs, and `/wayfinder` maps live in GitHub Issues on `byanto/niskora` via `gh`. Read `docs/agents/issue-tracker.md` and `docs/agents/triage-labels.md` before reading, claiming, or updating issues.
- Ticket flow: every ticket runs in two fresh sessions (a plan session, then a run session; never run a plan in the session that wrote it, and never auto-merge). Read `docs/agents/ticket-flow.md` before planning or executing a ticket.
- Frontend rules: read `frontend/AGENTS.md` and `docs/design.md` before writing, testing, or restyling anything under `frontend/`.
- Learning loop: follow `../brain/30-learning/learning-loop.md` in the maintainer's workspace so every architectural trade-off and non-trivial pattern remains interview-defensible.

## Skill overrides

Skills from `addyosmani/agent-skills` and `obra/superpowers` are installed one at a time in `.agents/skills/` and pinned in `skills-lock.json`. These rules win over them:

- `source-driven-development`: in DETECT, read `backend/pom.xml` as well as `frontend/package.json`. Check backend code against the docs for the exact versions in ENG-2 (Spring Boot 4, Spring Modulith 2, Spring AI 2), never against Spring Boot 3 or Spring AI 1.x patterns (ENG-7).
- `browser-testing-with-devtools`: keep its workflow and its rules for untrusted content, but drive the browser with the `chrome-devtools-axi` CLI, not the Chrome DevTools MCP tools.
- `writing-plans` and `subagent-driven-development`: follow `docs/agents/ticket-flow.md`. Where they name another `superpowers:*` skill, use the replacement it gives.
- Any skill: the spec in `docs/spec/` wins. ENG-93 and `frontend/AGENTS.md` list the known departures.
