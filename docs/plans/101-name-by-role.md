# Name backend classes and frontend files by their role Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following the ticket flow in `CLAUDE.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Write down how backend classes and frontend files are named and how a backend module is built, enforce the backend half with ArchUnit, and rename what breaks it.

**Architecture:** A suffix names a technical role, and a class with no suffix is domain, named in `GLOSSARY.md`'s words. One ArchUnit test, `NamingRulesTest`, fails the build when a class with no role suffix depends on Spring. Today five classes break it: `NiskoraApplication` is let through by adding `Application` to the Spring-role suffixes. `Problems`, `Sorting` and `PagedList` move to a new named interface, `com.niskora.common.api`, and `LoggedInUser` moves to `com.niskora.identity.security`. Three services get the `Service` suffix, and the two session records get the `Response` suffix, which renames two schemas in the OpenAPI document but not the JSON. Structure stays as it is: #103 moves identity's rules into its domain.

**Tech Stack:** Java 25, Spring Boot 4.1, Spring Modulith 2.1, ArchUnit (already used by `TimeRulesTest` and `StorageRulesTest`), oasdiff, React with TypeScript.

**Spec:** GitHub issue byanto/niskora#101 and its comment "Settled before planning". The comment wins where it departs from the issue body: `common.api`, `identity.security`, the `Application` suffix, the scope (names only), where the rules go, what the test checks, and the frontend components with no suffix. The rules it cites are in `docs/spec/`: ENG-11, ENG-16, ENG-17, ENG-34, ENG-43, ENG-45, ENG-49, ENG-89 to ENG-91, ENG-95, FE-41, FE-44, FE-49, FE-50, and ADR 0002.

## Global Constraints

- Every implementer follows `source-driven-development`. Check against the docs for Spring Modulith 2.1 (named interfaces, `allowedDependencies`) and the ArchUnit version in `backend/pom.xml`. Never use Spring Boot 3 or Modulith 1.x patterns (ENG-7).
- Behaviour does not change. The JSON on the wire stays byte for byte the same. Only class names, packages, schema names and docs change.
- The role suffixes, exactly: `Controller`, `Request`, `Response`, `Service`, `Repository`, `Worker`, `Reader`, `Command`, `Application`, `Configuration`, `Properties`, `Filter`, `Interceptor`, `Resolver`, `Handler`, `Exception`.
- The renames, exactly: `identity.Users` to `identity.UserService`, `identity.Logins` to `identity.LoginService`, `common.web.IdempotencyKeys` to `common.web.IdempotencyKeyService`, `SessionController.Session` to `SessionController.SessionResponse`, and `SessionController.SessionUser` to `SessionController.SessionUserResponse`. `FirstUserCommand` keeps its name. No frontend file or name is renamed.
- Test names follow ENG-95: a camelCase sentence about the behaviour, with no `@DisplayName` and no `@Nested`. A test class named after a renamed class is renamed with it.
- Rule numbers: the backend naming rule is ENG-96 in section 9 of `docs/spec/engineering.md`, how a module is built is ENG-97 in section 2 after ENG-17, and the frontend naming rule is FE-112 in `docs/spec/frontend.md` after FE-50.
- No em dash anywhere. Use "-".
- `./mvnw spotless:apply` before each backend commit. Error Prone and NullAway fail the build.
- The local gate before the push (`CLAUDE.md`, "Before pushing"): `./mvnw verify` in `backend/` and `pnpm check` in `frontend/`. Commit the regenerated `docs/modules/`, `docs/api/openapi.yaml` and `frontend/src/lib/api/schema.d.ts`.

## Review Focus

1. **The schema rename is breaking for oasdiff.** The breaking-change check (ENG-91) compares the document on `main` with this branch's version. If it calls the renamed `Session` schema an error, the pull request fails without the `planned-removal` label. Task 4 runs oasdiff locally against `main`'s document and must show no `ERR`.
2. **A nested type judged by the wrong name.** `UserService.Refusal` and `UsersController.UserResponse` must pass, because they take their enclosing class's role. `PagedList.Pagination` must be checked as part of `PagedList`. Task 5's red run must list exactly the four classes in its Step 2, which shows the predicate reads the outermost class's name.
3. **A module reaching `common.api` is refused by Modulith.** `identity` declares `allowedDependencies = {}`, and a named interface may need to be named there. Task 5 runs `ModularityTest`, which must pass.
4. **The frontend breaks quietly on the schema rename.** No source file names the `Session` schema today, but `pnpm check` is the proof. Task 4 runs it.
5. **The rule passes because it checks nothing:** for example, the wrong package was imported, or the predicate matched no class. Task 5 sees it fail first on the real offenders before any move.

---

### Task 1: The backend rules and ADR 0006

**Files:**
- Modify: `docs/spec/engineering.md` (section 2 after ENG-17, section 7 ENG-45, section 9 after ENG-51)
- Create: `docs/adr/0006-modules-expose-concrete-services.md`

**Interfaces:**
- Produces: ENG-96 (naming) and ENG-97 (how a module is built), which Tasks 3 to 6 cite in Javadoc and commit messages.

- [ ] **Step 1: Write ENG-96 in section 9.** Write the rule sentence from #101 ("a suffix names a technical role; a class with no suffix is a domain concept, named in `GLOSSARY.md`'s words"). Add the issue's table, with `Application` added to the Spring-role row and one more line: "an implementation of an interface for an outside system is named after its technology and the interface, `S3ObjectStorage`, and lives in a sub-package". Keep the issue's paragraph that separates an HTTP `Request` from the input of a service operation (ENG-16). A nested type takes the role of its enclosing class. End with "`NamingRulesTest` fails the build when a class with no role suffix depends on Spring."
- [ ] **Step 2: Write ENG-97 in section 2 after ENG-17.** Copy the five bullets of "How a module is built" from #101: domain, application, adapters, what other modules see, and interfaces. Name the shared helpers in `common.api` as part of what other modules see, and link ADR 0006. Change ENG-45 to: "Rules inside a module are enforced with ArchUnit: `NamingRulesTest` (ENG-96), `TimeRulesTest` (ENG-64) and `StorageRulesTest`."
- [ ] **Step 3: Write ADR 0006** in the shape of ADR 0002: a title, a decision paragraph, "Considered options" and "Consequences". The decision: modules expose concrete public `Service` classes and domain types, and Spring Modulith guards the boundary. Entities are the persistence model, with `jakarta.persistence` annotations. An interface exists only where there is more than one implementation (`ObjectStorage`, the AI provider). Considered and rejected: the strict hexagonal layout (incoming use case interfaces, outgoing repository ports, a separate persistence model with mappers). The reasons are the two shortcuts from #101, and it links ADR 0002 for why repositories are never faked. Consequences: jMolecules is a later option, once aggregates with references between them arrive. A rule that leaks into a `Service` is fixed by moving it into the domain, as #103 does for `identity`.
- [ ] **Step 4: Check the links.** Every relative link in the changed sections and in the ADR resolves to a file that exists: `ls` each target.
- [ ] **Step 5: Commit.** `git commit -m "docs: name backend classes by their role and record how a module is built"`

### Task 2: The frontend rule

**Files:**
- Modify: `docs/spec/frontend.md` (after FE-50)
- Modify: `frontend/CLAUDE.md`

**Interfaces:**
- Consumes: nothing.
- Produces: FE-112.

- [ ] **Step 1: Write FE-112 after FE-50.** Use the sentence and the table from #101's "Frontend names", unchanged. Say that "no suffix" means a domain type only for names in a `.ts` file. A `.tsx` component may have no role suffix, like `Shell`, `Sidebar` or `ChangeProblem`. Point at FE-49 for what `app/`, `routes/`, `lib/` and `test/` hold. Keep the `lib/i18n/en/<module>.ts` line.
- [ ] **Step 2: Point `frontend/CLAUDE.md` at it.** Add one line to "niskora rules that win over any skill": "**Names say the role.** Files, components, queries and types are named as FE-112 says."
- [ ] **Step 3: Check every name in `frontend/src` against FE-112.** List the files (`git ls-files frontend/src`) and the exported names (`grep -rn "^export" frontend/src --include=*.ts --include=*.tsx`, leaving out `schema.d.ts` and `routeTree.gen.ts`). Expected: nothing breaks the rule. If something does, stop and report it: the issue says no frontend rename, so a break is a question for the maintainer, not a rename.
- [ ] **Step 4: Commit.** `git commit -m "docs: name frontend files by their role"`

### Task 3: Give the three services the Service suffix

**Files:**
- Rename: `backend/src/main/java/com/niskora/identity/Users.java` to `UserService.java`
- Rename: `backend/src/main/java/com/niskora/identity/Logins.java` to `LoginService.java`
- Rename: `backend/src/main/java/com/niskora/common/web/IdempotencyKeys.java` to `IdempotencyKeyService.java`
- Rename: `backend/src/test/java/com/niskora/identity/UsersTest.java` to `UserServiceTest.java`
- Modify: every file that names them (today `FirstUserCommand`, `SessionController`, `UsersController`, `package-info.java` in `identity`, `IdempotencyConfiguration`, `IdempotencyInterceptor`, and the tests `AccountChangesApiTest`, `FirstUserCommandTest`, `SessionCookieTest`, `SessionTest`, `UsersApiTest`)

**Interfaces:**
- Produces: `identity.UserService` (with its nested `Refusal`, `UserRefusedException`, `SlowedDownException`, `NoSuchUserException` and `VersionMismatchException`, unchanged), `identity.LoginService`, and `common.web.IdempotencyKeyService` (with its nested `Claim` types and `StoredAnswer`, unchanged). Visibility and annotations stay as they are.

This is a pure rename, so the existing tests are its proof. It adds no new test.

- [ ] **Step 1: Rename the classes and every reference.** Rename fields and parameters that hold them only where the type name was the whole name (`Users users` stays `users`). Update Javadoc and comments that name the old classes. Leave the domain word "users" in prose alone. "Users screen" is a screen name.
- [ ] **Step 2: Check nothing names the old classes.** `grep -rnw "Users\|Logins\|IdempotencyKeys" backend/src --include=*.java`. Expected: only prose, such as "the Users screen", and no type reference.
- [ ] **Step 3: Run the tests.** `./mvnw spotless:apply` then `./mvnw test -Dtest='UserServiceTest,UsersApiTest,AccountChangesApiTest,SessionTest,SessionCookieTest,FirstUserCommandTest,IdempotencyTest,ModularityTest'` in `backend/`. Expected: PASS.
- [ ] **Step 4: Commit.** `git commit -m "refactor: give the identity and idempotency services the Service suffix (ENG-96)"`

### Task 4: Give the session records the Response suffix

**Files:**
- Modify: `backend/src/main/java/com/niskora/identity/SessionController.java:66-76`
- Regenerate: `docs/api/openapi.yaml`, `frontend/src/lib/api/schema.d.ts`

**Interfaces:**
- Produces: `SessionController.SessionResponse(SessionUserResponse user)` with `static SessionResponse of(LoggedInUser user)`, and `SessionController.SessionUserResponse(UUID id, String loginName, String fullName)`. The schemas in the document become `SessionResponse` and `SessionUserResponse`.

The contract order (ENG-90) holds even though nothing on the wire changes.

- [ ] **Step 1: Rename the two records and their uses** in `SessionController`.
- [ ] **Step 2: Regenerate the OpenAPI document.** `./mvnw test -Dtest=OpenApiDocumentTest` in `backend/`. Expected: PASS. `git diff docs/api/openapi.yaml` renames the two schemas and the two `$ref`s and changes nothing else.
- [ ] **Step 3: Check the rename is not breaking.** Run `git show origin/main:docs/api/openapi.yaml > "$TEMP/base.yaml"`, then `docker run --rm -v "$TEMP:/base" -v "$PWD/docs/api:/rev" tufin/oasdiff breaking /base/base.yaml /rev/openapi.yaml --fail-on ERR` from the repo root. Expected: exit 0 and no `error` line. If oasdiff reports an error, stop and report it. Do not add the `planned-removal` label.
- [ ] **Step 4: Regenerate the client types and check the frontend.** `pnpm api:generate`, then `pnpm check` in `frontend/`. Expected: PASS, and `git diff frontend/src/lib/api/schema.d.ts` changes only the two schema names.
- [ ] **Step 5: Run the session tests.** `./mvnw test -Dtest='SessionTest,SessionCookieTest'`. Expected: PASS.
- [ ] **Step 6: Commit** the controller, the document and the generated types. `git commit -m "refactor: name the session records as responses (ENG-96)"`

### Task 5: Fail the build when a class with no role suffix uses Spring

**Files:**
- Create: `backend/src/test/java/com/niskora/NamingRulesTest.java`
- Create: `backend/src/main/java/com/niskora/common/api/package-info.java`
- Move: `common/Problems.java`, `common/Sorting.java`, `common/PagedList.java` to `common/api/`
- Move: `identity/LoggedInUser.java` to `identity/security/LoggedInUser.java`
- Modify: every file that imports them, and `SecurityConfiguration` for the mapping from `User`
- Possibly modify: `identity/package-info.java` (see Step 6)

**Interfaces:**
- Consumes: the class names from Tasks 3 and 4.
- Produces: `com.niskora.common.api.Problems`, `com.niskora.common.api.Sorting` (with `SortField`) and `com.niskora.common.api.PagedList` (with `Pagination`). They are public, their members are unchanged, and the package carries `@org.springframework.modulith.NamedInterface("api")`. #84's plan uses these by simple name, so it only needs the new imports.
- Produces: `public final class com.niskora.identity.security.LoggedInUser`, with a public constructor `LoggedInUser(UUID id, String loginName, String fullName, boolean enabled, @Nullable String passwordHash)` and public `id()`, `loginName()` and `fullName()`. `static LoggedInUser of(User)` leaves the class, because `User` stays package-private in `identity`. In its place, `SecurityConfiguration.userDetailsService` builds it from the `User` with the same five values.

- [ ] **Step 1: Write the failing test.** `NamingRulesTest.aClassWithNoRoleSuffixDependsOnNoSpring`, in the style of `TimeRulesTest`: production classes under `com.niskora`, tests left out. The test uses `noClasses().that(<no role suffix>).should().dependOnClassesThat().resideInAPackage("org.springframework..")`, with a `because` that cites ENG-96. `<no role suffix>` is a `DescribedPredicate<JavaClass>` with three conditions:
  - The class is not `package-info`.
  - It takes the name of its outermost enclosing class, or its own name if it is top-level.
  - That name ends with none of the role suffixes in Global Constraints.
- [ ] **Step 2: Run it to see it fail for the right reason.** `./mvnw test -Dtest=NamingRulesTest` in `backend/`. Expected: FAIL. The report names `common.Problems`, `common.Sorting`, `common.PagedList` and `identity.LoggedInUser`, and no other class. `NiskoraApplication` passes through the `Application` suffix.
- [ ] **Step 3: Move the three common helpers to `common.api`.** Write `package-info.java` with a Javadoc that names them as the API conventions every module's controllers share (ENG-76 to ENG-79, Problem Details) and cites ENG-96. Update every import.
- [ ] **Step 4: Move `LoggedInUser` to `identity.security`** as in Interfaces. Update `DisabledAccountFilter`, `LoginService`, `SessionController`, `UsersController`, `SecurityConfiguration` and `FirstUserCommandTest`.
- [ ] **Step 5: Run the rule.** `./mvnw spotless:apply` then `./mvnw test -Dtest=NamingRulesTest`. Expected: PASS.
- [ ] **Step 6: Run the module check.** `./mvnw test -Dtest=ModularityTest`. Expected: PASS, and `docs/modules/` regenerated. If it refuses `identity`'s use of `common.api`, add `"common :: api"` to `identity`'s `allowedDependencies`, as Modulith 2.1's docs spell it, and run it again.
- [ ] **Step 7: Run the whole backend gate.** `./mvnw verify` in `backend/`, with Docker running. Expected: BUILD SUCCESS.
- [ ] **Step 8: Commit** the test, the moves and any regenerated `docs/modules/`. `git commit -m "refactor: keep Spring out of classes with no role suffix (ENG-96)"`

### Task 6: Check every class against its rule and run both gates

**Files:**
- None expected. If the check finds a break, fix it in the class that breaks the rule and name it in the commit.

**Interfaces:**
- Consumes: everything above.

- [ ] **Step 1: Check every backend name against ENG-96.** List `backend/src/main/java` with `find backend/src/main/java -name "*.java"`. For each class with no suffix, confirm that it is one of these:
  - a domain concept in `GLOSSARY.md`'s words;
  - a value such as `BusinessDay`;
  - a port such as `ObjectStorage`;
  - a port's implementation named after its technology, such as `S3ObjectStorage` in a sub-package.

  Each class with a suffix must do what its row says. Expected: nothing breaks a name rule. `UserService` holding rules and `IdempotencyKeyService` holding JDBC access and the cleanup are known, and #103 handles them. They are not breaks for this ticket.
- [ ] **Step 2: Check no doc names an old class.** `grep -rnw "Users\|Logins\|IdempotencyKeys\|LoggedInUser\|PagedList\|Sorting\|Problems" docs CLAUDE.md frontend/CLAUDE.md --include=*.md`, leaving out `docs/plans/`. Expected: no reference to an old class name or an old package. Prose such as "Users screen" is fine.
- [ ] **Step 3: Run both gates.** `./mvnw verify` in `backend/` and `pnpm check` in `frontend/`. Expected: both green, and `git status` clean after them.
- [ ] **Step 4: Commit** only if Steps 1 to 3 changed something. `git commit -m "refactor: <what was fixed> (ENG-96)"`
