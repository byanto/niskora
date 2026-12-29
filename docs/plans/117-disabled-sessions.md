# Enabling an account no longer brings its old sessions back - Implementation Plan

## In plain words

### The problem

Bayu is logged in on a laptop he left in the warehouse. Rina disables his account, so whoever picks up the laptop cannot use niskora. The next morning she enables it again, because Bayu needs it on his own computer. The laptop is now logged in again too, without a password.

It happens because niskora ends a session only when the session asks for something. If the laptop asks while Bayu's account is off, its session ends. If it stays idle until the account is back on, niskora sees an enabled account and lets it in. Nothing tells it that the account was off in between.

### What will change

- Disabling an account ends all of its open sessions for good, idle ones included. Enabling the account does not bring them back.
- After the account is enabled, Bayu logs in with his password as usual, and that session works.

The screens stay as they are, and nobody else's session is touched. Changing or resetting a password still ends no session.

### How it works

Every account gets a number that starts at 0. Each disable raises it by one. A session remembers the number the account had at login, and niskora compares the two on every request:

```text
                          account    the laptop's session
Bayu logs in              0          0
Rina disables Bayu        1          0
Rina enables Bayu         1          0
the laptop asks           1          0   different: log in again
Bayu logs in              1          1   the same: welcome
```

This is called a session version. niskora already looks the account up on every request to see whether it is enabled, so the comparison costs no extra lookup.

One moment needs care. Checking a password takes a while on purpose. If Rina disables and enables the account during that check, the login began before the disable, so its session must not count as a new one. niskora therefore reads the number together with the password, before the check starts. Such a login seems to succeed, and the next request asks Bayu to log in again.

### What we decided, and why

- **A number on the account.** The alternative was to find the account's open sessions and end them when it is disabled. niskora cannot look sessions up by user today, and with more than one machine it would first need a shared place to keep them. The number works however many machines there are.
- **A number of its own.** Accounts already have one that rises on every change. Using that would log Bayu out whenever he changes his own password.
- **Passwords are a separate ticket, #118.** Resetting a password leaves old sessions open too, and whether it should is a rule of its own. The number can be used for that later.
- **Nothing special for sessions open during the deployment.** Sessions live in the backend's memory, so every restart already logs everyone out.

### What could go wrong

- **The number is read too late.** A login that overlaps a disable would then pass as a new one. One test disables and enables the account in the middle of a password check, and we also break the code on purpose to see that test fail.
- **Going back to the previous release.** It does not know the number, so the database fills in 0 for new users. The old bug is back until the next release, and nothing else breaks.

A request that is already being handled when its user is disabled still finishes, as today.

### The steps

1. Write tests that show the bug, and see them fail.
2. Give the account its number, raised by every disable.
3. Let each session remember the number, and compare it on every request.
4. Write the rule into the spec, and run every check.

## Implementation details

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following `docs/agents/ticket-flow.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A session opened before its account was disabled stays ended after the account is enabled again.

**Architecture:** `identity.users` gets a `session_version` that `User.disable` raises. `LoggedInUser` carries the value read by the login's own user lookup, and `DisabledAccountFilter` asks the database for an enabled account with that id and that session version.

**Tech Stack:** Java 25, Spring Boot 4.1, Spring Security 7, Spring Data JPA, Flyway, PostgreSQL 18 in Testcontainers, MockMvc.

**Spec:** byanto/niskora#117 and its settled decisions. Rules: PLT-9, PLT-16, PLT-17, PLT-20, ENG-17, ENG-32 to ENG-35, ENG-60 to ENG-63, ENG-87, ENG-95 to ENG-97.

Four tasks, below the usual five: the fix is one column and one comparison.

Tried in a throwaway copy while planning, tests and fix together: the results that Task 1, Step 4 and Task 3, Steps 3 and 4 expect are the ones it gave.

## Global Constraints

- Every implementer follows `source-driven-development` against the Spring Boot 4.1, Spring Security 7 and Spring Data JPA docs (ENG-7).
- The column is `session_version bigint NOT NULL DEFAULT 0`. The default stays, so the previous image can still add a user (ENG-62).
- Only a disable that turns an enabled account off raises the number. Enabling, a repeated disable, a refused disable and both password changes leave it alone.
- `version` and its `ETag` behave as before: a disable still raises it by exactly one (ENG-87).
- The session version stays out of every API response. No change to `docs/api/openapi.yaml` or `frontend/`.
- `DisabledAccountFilter` keeps its name, its place in the chain, its single lookup and its check of the disabled flag.
- `serialVersionUID` in `LoggedInUser` stays 1. Sessions are never written to disk (`server.servlet.session.persistent` is false by default and unset). An older one would read as 0, which every later disable ends.
- `./mvnw spotless:apply` before each commit. Run Maven in `backend/`, with Docker running. The build fails on compiler warnings, tests included. Invented names only, no em dash, no agent named in a commit.

## Review Focus

1. **The first request after the enable is a write.** It must be refused before it changes anything. Pinned in Task 1 (`aSessionOpenedBeforeADisableChangesNothingOnceTheAccountIsEnabled`).
2. **A login that overlaps a disable and an enable.** Its session must not work. Pinned in Task 1 (`aLoginOvertakenByADisableAndAnEnableGivesNoSession`) and proven in Task 3, Step 4.
3. **A second disable and enable.** It must end the session opened after the first. Pinned in Task 1 (`aLoginAfterTheAccountIsEnabledLastsUntilTheNextDisable`).
4. **A disable that is refused.** The user must stay logged in. Pinned in Task 1 (`aRefusedDisableLeavesTheOpenSessionsAsTheyWere`) and Task 2.
5. **Changing your own password.** You must stay logged in. Pinned by the existing `aUserChangesTheirOwnPasswordAndStaysLoggedIn` and in Task 2.

---

### Task 1: Reproduce the bug

**Files:**
- Test: `backend/src/test/java/com/niskora/identity/AccountChangesApiTest.java`

**Interfaces:**
- Produces: four failing tests, which Task 3 turns green, and two that already pass.

In every test, "disabled and enabled" means rina's `change(disable(bayu), null, "\"0\"")` and then `change(enable(bayu), null, "\"1\"")`, both 200, with no request from bayu in between.

- [ ] **Step 1: Write the four tests that must fail.**
  - `aSessionOpenedBeforeADisableStaysEndedOnceTheAccountIsEnabled`: bayu logs in with two browsers, then is disabled and enabled. `GET` of `SessionController.PATH` answers 401 with code `UNAUTHORIZED` in each.
  - `aSessionOpenedBeforeADisableChangesNothingOnceTheAccountIsEnabled`: bayu logs in, then is disabled and enabled. Bayu's first request is `change(reset(rina), password(NEW_PASSWORD), "\"0\"")`: 401 with code `UNAUTHORIZED`. Rina's account still has the ETag `"0"`.
  - `aLoginAfterTheAccountIsEnabledLastsUntilTheNextDisable`: bayu is disabled and enabled, then logs in, and `GET` answers 200. After a second disable (`"2"`) and enable (`"3"`), it answers 401.
  - `aLoginOvertakenByADisableAndAnEnableGivesNoSession`: see Step 2.
- [ ] **Step 2: Write the overlapping login without threads.** Build a `LoginService` in the test from the autowired `UserDetailsService`, `LoginThrottle`, `SecurityContextRepository` and `CookieCsrfTokenRepository`, and a `PasswordEncoder` that wraps the autowired one.
  - Its `matches` calls `users.disable(bayu, new ExpectedVersion(0), rina)` and `users.enable(bayu, new ExpectedVersion(1), rina)`, then asks the real encoder. Leave `encode` alone: Spring Security calls it before it loads the user.
  - Call `logIn` with a `MockHttpServletRequest` and `MockHttpServletResponse`, and `SecurityContextHolder.clearContext()` in a `finally`, since `logIn` leaves the user on the test's thread. The login itself goes through.
  - Assert that `matches` ran once. Then `new Browser(mvc).withSession(...)`, with the request's session, gets 401 from `SessionController.PATH`.
- [ ] **Step 3: Write the two tests that pass today.**
  - `disablingAnAccountEndsNoOtherUsersSession`: with sari logged in too, rina disables bayu. `GET` of `SessionController.PATH` answers 200 for sari and for rina.
  - `aRefusedDisableLeavesTheOpenSessionsAsTheyWere`: bayu is logged in, and rina's `change(disable(bayu), null, STALE)` answers 412. Bayu's `GET` answers 200.
- [ ] **Step 4: Run them.** `./mvnw test -Dtest=AccountChangesApiTest`. Expected: exactly the four tests of Step 1 FAIL, each with `Status expected:<401> but was:<200>`. **If anything else fails, stop and tell the maintainer.**
- [ ] **Step 5: Commit, with the failure output in the task report.** The branch stays red until Task 3. `git commit -m "test: reproduce a session that outlives its account being disabled"`

### Task 2: Give the account a session version

**Files:**
- Create: `backend/src/main/resources/db/migration/identity/V20261229_1000__add_session_version.sql`
- Modify: `backend/src/main/java/com/niskora/identity/User.java`
- Test: `backend/src/test/java/com/niskora/identity/UserTest.java`

**Interfaces:**
- Produces on `User`: `long sessionVersion()`, mapped to `session_version`. `disable(User by, Instant at)` keeps its signature.

- [ ] **Step 1: Write the failing tests in `UserTest`.**
  - `everyDisableRaisesTheSessionVersion`: 0 for a new user, 1 after a disable, still 1 after an enable, 2 after the next disable.
  - `disablingADisabledAccountKeepsWhoDisabledItAndWhen` also asserts 1.
  - `aNewPasswordKeepsTheSessionVersion`: the user is disabled and enabled first, so the number is 1. It is still 1 after `resetPassword` and after `changePassword`. Starting from 0 would miss a password change that sets the number back and so revives ended sessions.
  - `aRefusedChangeLeavesTheAccountAsItWas` also asserts 0.
- [ ] **Step 2: Run them.** `./mvnw test -Dtest=UserTest`. Expected: does not compile, `sessionVersion` is missing.
- [ ] **Step 3: Implement.** Raise the field inside the existing `if (!disabled)` of `disable`. The migration adds the column from the Global Constraints, with a comment that says what the number is for and why the default stays. Run the command again. Expected: PASS.
- [ ] **Step 4: Check the mapping.** `./mvnw test -Dtest=UserServiceTest`. Expected: PASS. Hibernate validates the column against the migration when the context starts (ENG-63).
- [ ] **Step 5: Commit.** `git commit -m "feat: count how often an account was disabled (PLT-20)"`

### Task 3: End the sessions from before the latest disable

**Files:**
- Modify: `security/LoggedInUser.java`, `SecurityConfiguration.java`, `UserRepository.java`, `DisabledAccountFilter.java` in `backend/src/main/java/com/niskora/identity/`

**Interfaces:**
- Consumes: `User.sessionVersion()` from Task 2, the tests from Task 1.
- Produces: `LoggedInUser(UUID id, String loginName, String fullName, boolean enabled, long sessionVersion, @Nullable String passwordHash)` and `long sessionVersion()`.
- Produces on `UserRepository`: `boolean existsByIdAndDisabledFalseAndSessionVersion(UUID id, long sessionVersion)`, in place of `existsByIdAndDisabledFalse`.

- [ ] **Step 1: Carry the number.** `userDetailsService` passes `user.sessionVersion()` from the user it already loaded. Nothing reads the number again after the password check.
- [ ] **Step 2: Compare it.** The filter calls the new lookup with the principal's id and session version. What it does with a refused session stays the same.
- [ ] **Step 3: Run the tests.** `./mvnw test -Dtest='com.niskora.identity.*Test,NamingRulesTest,ModularityTest'`. Expected: PASS, all six from Task 1 included.
- [ ] **Step 4: Prove that the overlap test guards the login.** In `LoginService.logIn`, after `throttle.succeeded`, temporarily replace `authentication` with one whose principal comes from a second `loadUserByUsername`. Run `aLoginOvertakenByADisableAndAnEnableGivesNoSession`. Expected: FAIL, 200 instead of 401. Undo the edit and check that `git diff` no longer shows it.
- [ ] **Step 5: Commit.** `git commit -m "fix: keep old sessions ended once a disabled account is enabled (PLT-20)"`

### Task 4: Write the rule down, and run the gate

**Files:**
- Modify: `docs/spec/platform.md:52` (PLT-20)
- Modify: the Javadoc of `DisabledAccountFilter`, `LoggedInUser.isEnabled`, `User.disable` and `User.enable`

- [ ] **Step 1: Update PLT-20.** After its first sentence, add: "Enabling the account does not bring them back: its user logs in again."
- [ ] **Step 2: Update the Javadoc.** The filter's says that a session ends when its account is disabled or has been since the login, and that this is still one lookup by primary key. The others no longer suggest that only the current flag counts.
- [ ] **Step 3: Run the gate.** `./mvnw verify` in `backend/`. Expected: BUILD SUCCESS, and `git status` shows no change to `docs/api/openapi.yaml`. Commit `docs/modules/` if it was regenerated.
- [ ] **Step 4: Commit.** `git commit -m "docs: say that enabling an account brings no session back (PLT-20)"`
