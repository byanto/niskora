# Two users can no longer disable each other at the same moment - Implementation Plan

## In plain words

### The problem

To disable an account means to switch it off: its user can no longer log in, but nothing they did is deleted. Any other user can switch it back on.

Say Rina and Bayu are the only two users who can log in, and each clicks to disable the other at the same moment. niskora checks at the door that the person who clicked is still enabled. After that it never checks again. If Rina's click switches Bayu off while Bayu's click is already inside, Bayu's click still goes through. Both accounts are then off, and only a change made by hand in the database brings one back.

### What will change

- Before niskora switches an account off, it locks both accounts, checks again that the person who clicked is still enabled, and only then makes the change. While one request holds the locks, the other waits.
- So of two such clicks only one succeeds. The other user is sent to the login page.
- A user who has just been disabled can no longer switch their own account back on with a request that was already on its way.

Resetting passwords, creating users and the screens stay as they are.

### What we decided, and why

- **The person who clicks must still be enabled.** The alternative was to count whether another enabled account is left. That means locking every user, and with three users it still lets a disabled one act.
- **The lock comes before the check.** A check made before the lock can be out of date by the time the lock is taken.
- **Both requests take the locks in the same order.** Otherwise each could hold one and wait for the other. That is a deadlock.
- **The loser goes to the login page,** as after any ended session. A message of its own would need new text for something that almost never happens.
- **Password resets and new users get no second check.** Had the user done it a moment before being disabled, the result would be the same, so there is nothing to protect.
- **Switching your own account back on is fixed here too.** It needs one small check and no new lock, far less than a ticket of its own.

### What could go wrong

- **The test passes by luck.** Two clicks sent together usually do not collide. So the test holds both at the locks until both are waiting, and it must fail on the old code first.
- **The bug is not what we think.** Nobody has reproduced it yet. If the first test fails in another way than expected, the work stops and the maintainer decides.
- **The locks are taken in the wrong order.** One of the two requests would end with an error. We try this on purpose, to see that the test can notice it.

### The steps

1. Write a test that shows the bug, and see it fail.
2. Add the locks and the second check, and see the test pass.
3. Stop a disabled user from switching their own account back on.
4. Write the new rule into the spec, and run every check.

## For the agents

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following `docs/agents/ticket-flow.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A disable goes through only while its caller is still enabled, so at least one account can always log in, and nobody switches their own disabled account back on.

**Architecture:** `UserService.disable` locks the caller's and the target's rows with one query in id order, then `User` checks the caller. Two opposite disables queue for the same first row, and the second one finds its caller disabled. `UsersController` answers that with the existing 401.

**Tech Stack:** Java 25, Spring Boot 4.1, Hibernate 7.4, PostgreSQL 18 in Testcontainers, MockMvc, Awaitility.

**Spec:** byanto/niskora#113 and its settled decisions. Rules: PLT-16, PLT-20, ENG-17, ENG-32 to ENG-35, ENG-82, ENG-86, ENG-87, ENG-95 to ENG-97.

Four tasks, below the usual five: the fix for disable is one change, and splitting it would leave a half-guarded disable between commits.

## Settled before planning

- **Rule:** the caller must still be enabled. Counting the enabled accounts was rejected: it must lock every enabled user, and it still lets a disabled caller act while a third user exists.
- **Answer:** 401 `UNAUTHORIZED`, as for any ended session. The frontend already goes to Login on it, so nothing changes there.
- **Session:** `disable` ends no session itself. `DisabledAccountFilter` does that on the loser's next request.
- **Scope:** disable, and a user enabling their own disabled account. That second gap needs no new lock: caller and target are one account, whose row `enable` already locks.
- **Out of scope:** resetting a password, creating a user and enabling somebody else. "B resets a password, then A disables B" is a legal order without any race, and the same holds for the other two.

## Global Constraints

- Every implementer follows `source-driven-development` against the Spring Boot 4.1, Hibernate 7.4 and PostgreSQL 18 docs (ENG-7).
- Checks of a disable run in this order: unknown target 404, own account 422, disabled caller 401, stale version 412. The 404 stays first, as today. An enable runs 404, 401, 412.
- Lock with `LockModeType.PESSIMISTIC_WRITE`, which Hibernate renders as `FOR NO KEY UPDATE`. Never a native `FOR UPDATE`: it conflicts with the lock the `changed_by` foreign key takes on the caller's row, so a password reset could then deadlock with a disable.
- `resetPassword` and `changeOwnPassword` keep their behaviour. They and `enable` keep `findForChange`.
- No migration, no frontend change, and no change to `docs/api/openapi.yaml`.
- Domain classes import no `org.springframework`. No test hook in production code.
- `./mvnw spotless:apply` before each commit. Run Maven in `backend/`, with Docker running. Invented names only, no em dash, no agent named in a commit.

## Review Focus

1. **A disabled caller while a third user is enabled.** Must be refused too, not only when it would lock everyone out. Pinned in Task 2 (`aDisabledUserDisablesNobodyElse`).
2. **Locks taken in the wrong order.** Two opposite disables would deadlock and one would answer 500. Pinned by Task 1's test and proven in Task 2, Step 6.
3. **Disabling yourself.** Caller and target are then one id, and `Set.of(id, id)` throws. Pinned by the existing `nobodyDisablesTheirOwnAccount`.
4. **Disabling an unknown account.** The query now returns one row, the caller's, which must not be taken for the target. Pinned in Task 2 (`disablingAnUnknownAccountIsNotFound`).
5. **The loser's key.** A refused disable must store no `Idempotency-Key`, or a retry after being enabled again replays the 401. Pinned in Task 1.

---

### Task 1: Reproduce the race

**Files:**
- Test: `backend/src/test/java/com/niskora/identity/AccountChangesApiTest.java`

**Interfaces:**
- Produces: the test `ofTwoUsersWhoDisableEachOtherAtTheSameMomentOneStaysEnabled`, which Task 2 turns green.

Starting two requests together proves nothing: if one finishes first, the filter refuses the other and the test passes without a fix. So the test holds both rows itself. The filter's plain read is not blocked by a row lock, so both requests get past it and then wait.

- [ ] **Step 1: Write the test.** Autowire `JdbcClient` and `PlatformTransactionManager`.
  - Log bayu in too. In a `TransactionTemplate`, run `SELECT id FROM identity.users ORDER BY id FOR UPDATE`.
  - Still inside it, start rina's `change(disable(bayu), null, "\"0\"")` and bayu's `change(disable(rina), null, "\"0\"")` on two threads, each with its own key.
  - Still inside it, wait at most 10 seconds with Awaitility until `SELECT count(*) FROM pg_locks WHERE NOT granted` is 2. Not `pg_stat_activity`, which PostgreSQL caches within a transaction. Then let the transaction end.
  - Assert, in this order: exactly one of the two accounts is enabled; the statuses are 200 and 401 in any order; the 401 has the code `UNAUTHORIZED`; the loser's target still has version 0; `common.idempotency_keys` holds exactly one row.
  - Then: the winner's `GET` of `SessionController.PATH` is 200, the loser's is 401, and the loser's login answers `ACCOUNT_DISABLED`.
- [ ] **Step 2: Run it five times.** `./mvnw test -Dtest=AccountChangesApiTest`. Expected each time: only the new test FAILS, on the first assertion, with 0 enabled accounts. **If it fails in any other way, such as a 500 or a timeout, stop and tell the maintainer:** the plan's reading of the bug is then wrong.
- [ ] **Step 3: Commit, with the failure output in the task report.** The branch stays red until Task 2. `git commit -m "test: reproduce two users disabling each other at the same moment"`

### Task 2: Refuse a caller who has been disabled

**Files:**
- Create: `backend/src/main/java/com/niskora/identity/CallerDisabledException.java`
- Modify: `User.java`, `UserRepository.java`, `UserService.java`, `UsersController.java` (same package)
- Test: `UserTest.java`, `UserServiceTest.java`, `AccountChangesApiTest.java` in `backend/src/test/java/com/niskora/identity/`

**Interfaces:**
- Consumes: the race test from Task 1.
- Produces: `final class CallerDisabledException extends RuntimeException`, package-private, message "The account that asks for this change is disabled."
- Produces on `User`: `void checkDisablingBy(User by)` and `void disable(User by, Instant at)`, in place of the `UUID` versions.
- Produces on `UserRepository`: `List<User> findAllForChange(Collection<UUID> ids)`.
- `UserService.disable(UUID id, ExpectedVersion version, UUID by)` keeps its signature.

- [ ] **Step 1: Write the failing domain tests in `UserTest`.** The existing calls of `disable` and `checkDisablingBy` now pass a `User`.
  - `aDisabledUserDisablesNobody`: with a disabled caller, `checkDisablingBy` and `disable` each throw `CallerDisabledException`, and the target's `isDisabled()`, `changedBy()` and `changedAt()` stay as they were.
  - `disablingYourOwnAccountIsRefusedAsThatEvenOnceDisabled`: a disabled user disabling themselves gets `CANNOT_DISABLE_OWN_ACCOUNT`.
- [ ] **Step 2: Write the other failing tests.**
  - `UserServiceTest`, `aDisabledUserDisablesNobodyElse`: with rina, bayu and sari, rina disables bayu. Then `users.disable(sari, version 0, bayu)` throws `CallerDisabledException`, and sari is still enabled at version 0.
  - `AccountChangesApiTest`, `disablingAnUnknownAccountIsNotFound`: 404 with code `NOT_FOUND`. This one passes on today's code.
- [ ] **Step 3: Implement the domain rule.** `checkDisablingBy` asks the own-account rule first, then `by.isDisabled()`. `disable` calls it before anything else and records `by.id()`. Run `./mvnw test -Dtest=UserTest` once Step 4 compiles. Expected: PASS.
- [ ] **Step 4: Lock both rows.** `findAllForChange` is `SELECT u FROM User u WHERE u.id IN (:ids) ORDER BY u.id` with `PESSIMISTIC_WRITE`. Its Javadoc says why the order matters. `UserService.disable` calls it with `List.of(id, by)`, picks each user by id, and throws `NoSuchUserException` for a missing target. A missing caller is an `IllegalStateException`, since accounts are never deleted. Load neither user before the lock: the check must read what the lock returned.
- [ ] **Step 5: Answer the 401.** `UsersController.answerChange` maps `CallerDisabledException` to an `ErrorResponseException` with `HttpStatus.UNAUTHORIZED` and `Problems.of(HttpStatus.UNAUTHORIZED)`. Without that mapping, `ProblemDetailsHandler` answers 500. Run `./mvnw test -Dtest='com.niskora.identity.*Test,NamingRulesTest'`. Expected: PASS, the race test included.
- [ ] **Step 6: Prove that the race test guards both halves.** Make each edit, run the race test five times, then undo it. How the two requests interleave after the release varies with these edits, so a run may pass. Report how many of the five failed; if none did, say so on the pull request.
  - Lock the target with `findForChange`, then the caller with `findForChange`. Expected failure: a 500 from a deadlock.
  - Lock the target with `findForChange` and read the caller with `findById`. Expected failure: 0 enabled accounts.
  - Afterwards `git diff` shows neither edit. Run the race test five times. Expected: PASS each time.
- [ ] **Step 7: Commit.** `git commit -m "fix: refuse a disable whose caller was disabled a moment earlier (PLT-20)"`

### Task 3: Refuse a disabled user who enables their own account

**Files:**
- Modify: `User.java`, `UserService.java` in `backend/src/main/java/com/niskora/identity/`
- Test: `UserTest.java`, `UserServiceTest.java` in `backend/src/test/java/com/niskora/identity/`

**Interfaces:**
- Consumes: `CallerDisabledException` and its 401 from Task 2.
- Produces on `User`: `void checkEnablingBy(UUID by)`. `void enable(UUID by, Instant at)` keeps its signature and calls the check first.

No collision test is needed: the row lock that `enable` takes already makes it read the account as it is now. Only the check is missing.

- [ ] **Step 1: Write the failing tests.**
  - `UserTest`, `aDisabledUserNeverEnablesTheirOwnAccount`: on a disabled user, `checkEnablingBy(user.id())` and `enable(user.id(), LATEST)` each throw `CallerDisabledException`, and `isDisabled()`, `changedBy()` and `changedAt()` stay as they were. Another user's id passes the check.
  - `UserTest`, `enablingYourOwnEnabledAccountChangesNothing`: no exception, and `changedBy()` and `changedAt()` stay. This one passes on today's code.
  - `UserServiceTest`, `aUserDisabledAMomentEarlierDoesNotEnableThemselves`: rina disables bayu, then `users.enable(bayu, version 1, bayu)` throws `CallerDisabledException`, and bayu is still disabled at version 1.
- [ ] **Step 2: Run them.** `./mvnw test -Dtest='UserTest,UserServiceTest'`. Expected: does not compile, `checkEnablingBy` is missing.
- [ ] **Step 3: Implement.** `checkEnablingBy` throws when the account is disabled and `by` is its own id. `UserService.enable` calls it after loading the user and before the version check. Run `./mvnw test -Dtest='com.niskora.identity.*Test,NamingRulesTest'`. Expected: PASS.
- [ ] **Step 4: Commit.** `git commit -m "fix: refuse a disabled user who enables their own account (PLT-16)"`

### Task 4: Say what guarantees it, and run the gate

**Files:**
- Modify: `docs/spec/platform.md:52` (PLT-20)
- Modify: the Javadoc of `disableUser` and `answerChange` in `UsersController.java`

- [ ] **Step 1: Update PLT-20.** Replace its last sentence with: "Nobody can disable their own account, and a disable goes through only if the account asking for it is still enabled at the moment it is saved. So of two users who disable each other at the same moment only one succeeds, and at least one account can always log in. A disabled account is enabled by another user, never by its own."
- [ ] **Step 2: Update the Javadoc.** `disableUser` no longer says the own-account rule alone is enough. `enableUser` says that another user does it. `answerChange` names the 401.
- [ ] **Step 3: Run the gate.** `./mvnw verify` in `backend/`. Expected: BUILD SUCCESS, and `git status` shows no change to `docs/api/openapi.yaml`. Commit `docs/modules/` if it was regenerated.
- [ ] **Step 4: Commit.** `git commit -m "docs: say what keeps one account able to log in (PLT-20)"`
