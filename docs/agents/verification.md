# Verification & API Contract (`byanto/niskora`)

## Before pushing

Run the local gate for what the change touches, and push only when it is green: `./mvnw verify` in `backend/` when anything under `backend/` changes (it needs Docker for Testcontainers), and `pnpm check` in `frontend/` when anything under `frontend/` or `docs/api/` changes. A change to neither, such as documentation only, needs neither; CI still runs every check. `./mvnw spotless:apply` fixes backend formatting. The gate regenerates the `docs/modules/` diagram, `docs/api/openapi.yaml` and `frontend/src/lib/api/schema.d.ts`; commit any change to them, since CI fails when a build leaves the tree different. Nothing runs the gate for you: there are no git hooks, and CI in `.github/workflows/` is the only gate (ENG-48).

## API contract

The backend is the source of truth for the API (ENG-89). A ticket that adds or changes an endpoint works contract first (ENG-90), in this order:

1. Write the controller signature and the request and response types, with no behaviour yet.
2. Regenerate the OpenAPI document: `./mvnw test -Dtest=OpenApiDocumentTest` in `backend/` writes `docs/api/openapi.yaml`.
3. Regenerate the client types: `pnpm api:generate` in `frontend/` writes `src/lib/api/schema.d.ts`.
4. Only then write the behaviour, test first.

A removal or a rename takes two releases (ENG-91). CI fails a pull request whose document breaks the one on `main`, unless it carries the `planned-removal` label.
