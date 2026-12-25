# Move identity's rules into its domain and split the idempotency keys Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following `docs/agents/ticket-flow.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `UserService` only loads, asks the domain, saves and holds the transaction, and the idempotency keys are a `Repository` and a `Worker`.

**Architecture:** The user rules move onto domain types in `com.niskora.identity`: `User` decides who may reset, change or disable it, and refuses by itself when a caller forgets to ask, `NewUser` holds the creation rules, and `NewPassword` holds the length and the wrong-current-password rule. `IdempotencyKeyService` becomes a concrete JDBC class, `IdempotencyKeyRepository`, and its hourly clean-up becomes `IdempotencyKeyWorker`. This is a refactor: no caller of the API sees a difference.

**Tech Stack:** Java 25, Spring Boot 4.1, Spring Framework 7.0, Hibernate, JdbcClient, JUnit, AssertJ, Testcontainers with PostgreSQL 18.

**Spec:** GitHub issue byanto/niskora#103 and its comment "Settled before planning". Rules: ENG-17, ENG-32 to ENG-35, ENG-82, ENG-85 to ENG-87, ENG-95 to ENG-97, PLT-16 to PLT-20, ADR 0002 and ADR 0006.

## Settled before planning

- The rules go on the domain types, not into one `UserRules` class.
- `IdempotencyKeyRepository` is a concrete JDBC class. ENG-97 gains that exception for a technical table with no entity.
- Two users disabling each other at the same moment (a gap in PLT-20) is a bug of its own, byanto/niskora#113. Nothing here changes the lock or the disable rule.
- `LoginService` is out of scope. Refusing a disabled account only after its password is right is Spring Security configuration, and that order hides which accounts are disabled. The slow-down rule already lives in `LoginThrottle`.

## Global Constraints

- Every implementer follows `source-driven-development` against Spring Framework 7.0 and Spring Boot 4.1 docs, never Boot 3 patterns (ENG-7).
- Behaviour stays the same: status codes, error codes, message texts, field names and `docs/api/openapi.yaml`. No migration and no frontend change.
- The order of checks stays as it is: unknown user, then the own-account rule, then the version, then (changing your own password only) the throttle, then every field error at once.
- Checks run before the password is hashed, because Argon2 is slow on purpose.
- Domain classes sit in `com.niskora.identity`, are package-private, and import no `org.springframework` (`NamingRulesTest`). Their tests are plain JUnit: no Spring context, no database, no mock.
- The SQL of the idempotency keys moves character for character (ENG-86): the advisory lock, the single insert, and the transaction it shares with the request.
- Test names follow ENG-95. No `@DisplayName`, no `@Nested`. Invented names only.
- `./mvnw spotless:apply` before each commit. Run Maven in `backend/`, with Docker running. No em dash anywhere, and no agent named in a commit.

## Review Focus

1. **Someone else's login slowed down.** If the throttle runs before the own-account rule, any user can lock another out by posting wrong passwords to their `change-password`. Pinned in Task 1.
2. **A stale page answered with the wrong refusal.** A moved version check would turn a 412 into a 422, or the reverse. Pinned in Task 1.
3. **The clean-up silently stops.** A worker that is not a bean, or lost its `@Scheduled`, fails no test today, because claiming a key handles expiry by itself. Pinned in Task 2.
4. **A password in a log line.** A record prints its fields, so a domain record that holds a password must hide it. Pinned in Task 3.
5. **A redundant disable that raises the version.** It would send the next change a false 412. Pinned in Task 4 and by `disablingADisabledAccountChangesNothing`.

---

### Task 1: Pin the behaviour the move could break

**Files:**
- Test: `backend/src/test/java/com/niskora/identity/AccountChangesApiTest.java`
- Test: `backend/src/test/java/com/niskora/identity/UserServiceTest.java:52-64`

These tests describe today's code, so they pass at once. Step 3 proves that they can fail.

- [ ] **Step 1: Add four tests to `AccountChangesApiTest`.** Version `"\"7\""` is stale in all of them.
  - `theOwnAccountRulesAnswerBeforeTheVersionIsCompared`: as rina, with the stale version, `reset(rina)` is 422 `CANNOT_RESET_OWN_PASSWORD`, `disable(rina)` is 422 `CANNOT_DISABLE_OWN_ACCOUNT`, and `changePassword(bayu)` is 422 `CAN_ONLY_CHANGE_OWN_PASSWORD`.
  - `aStaleVersionAnswersBeforeAnythingElseIsChecked`: with the stale version, `reset(bayu)` with `password("short")` is 412 `VERSION_MISMATCH`. After bayu is disabled with version 0, disabling bayu again with version 0 is 412 too.
  - `tryingToChangeAnotherUsersPasswordNeverSlowsDownTheirLogin`: create `citra` ("Citra Lestari"). Rina posts `changePassword(citra)` `LoginThrottle.FREE_FAILURES` times, each 422. Then `logIn("citra", PASSWORD)` succeeds.
  - `aPasswordChangeOnAStaleVersionIsNotCountedAsAFailedLogin`: create `eka` ("Eka Putri"), logged in. Eka posts their own `changePassword` with a wrong current password and the stale version `FREE_FAILURES` times, each 412. Then the right one with version 0 is 200.
- [ ] **Step 2: Tighten `aLoginNameTakenAtTheSameMomentIsRefused`** in `UserServiceTest`: the refused outcome also has exactly one refusal, with field `loginName` and code `LOGIN_NAME_TAKEN`.
- [ ] **Step 3: See them fail once.** In `UserService.changeOwnPassword`, move the own-account check below `throttle.attempt`. In `resetPassword`, move `checkVersion` above the own-account check. Run `./mvnw test -Dtest='AccountChangesApiTest,UserServiceTest'`. Expected: the first and third new tests FAIL. Undo both edits: `git diff backend/src/main` is empty.
- [ ] **Step 4: Run them on today's code.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "test: pin the order an account change is checked in"`

### Task 2: Split the idempotency keys into a repository and a worker

**Files:**
- Rename: `backend/src/main/java/com/niskora/common/web/IdempotencyKeyService.java` to `IdempotencyKeyRepository.java`
- Create: `backend/src/main/java/com/niskora/common/web/IdempotencyKeyWorker.java`
- Modify: `IdempotencyConfiguration.java`, `IdempotencyInterceptor.java` (same package)
- Modify: `docs/spec/engineering.md` (ENG-97 at line 64, the `Repository` row of ENG-96)
- Test: `backend/src/test/java/com/niskora/common/web/IdempotencyTest.java`

**Interfaces:**
- Produces: `class IdempotencyKeyRepository`, constructor `(JdbcClient jdbc, JsonMapper json, Clock clock)`, with `Claim claim(String owner, UUID key, byte[] requestHash)`, `void answer(String owner, UUID key, StoredAnswer answer)`, `void deleteExpired()`, and the nested `Claim` types, `StoredAnswer` and `KEPT` unchanged.
- Produces: `class IdempotencyKeyWorker`, constructor `(IdempotencyKeyRepository keys)`, with `void forgetExpired()`.

- [ ] **Step 1: Write two failing tests in `IdempotencyTest`,** with the registered `IdempotencyKeyWorker`, a `JdbcClient` and the context's `ScheduledTaskHolder`s autowired.
  - `theCleanUpForgetsOnlyTheKeysWhose24HoursHavePassed`: one key is sent at `START`, a second an hour later. At `START` plus 24 hours, `worker.forgetExpired()` runs. `SELECT key FROM common.idempotency_keys` gives only the second key.
  - `theCleanUpRunsEveryHour`: exactly one scheduled task's `toString()` contains `IdempotencyKeyWorker.forgetExpired`. It is a `FixedDelayTask` whose `getIntervalDuration()` and `getInitialDelayDuration()` are both 1 hour.
- [ ] **Step 2: Run them.** `./mvnw test -Dtest=IdempotencyTest`. Expected: does not compile, `IdempotencyKeyWorker` is missing.
- [ ] **Step 3: Split the class.** The `DELETE` becomes `deleteExpired()`. Write the worker without `@Scheduled` first. In `IdempotencyConfiguration` the worker replaces the service as the `@Bean`. The configuration keeps `@EnableScheduling` and its servlet-only condition, and still builds the repository itself. Update the Javadoc that calls the class a store with a clean-up.
- [ ] **Step 4: Run them again.** Expected: only `theCleanUpRunsEveryHour` FAILS. Move `@Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.HOURS)` onto `forgetExpired()` and run once more. Expected: PASS, every older test in the class included.
- [ ] **Step 5: Check that the SQL did not change.** `git diff -M main -- backend/src/main/java/com/niskora/common/web` shows no edit inside a text block or the advisory lock statement.
- [ ] **Step 6: Update the spec.** After "A repository is one package-private interface extending `JpaRepository`." in ENG-97, add: "The one exception is a technical table with no entity, such as the stored `Idempotency-Key`s (ENG-86): its repository is a package-private class that uses `JdbcClient`." The `Repository` row in ENG-96 becomes "database access for one entity, or for one technical table with no entity (ENG-97)".
- [ ] **Step 7: Commit.** `git commit -m "refactor: split the idempotency keys into a repository and a worker (ENG-97)"`

### Task 3: Move the rules for a new user into the domain

**Files:**
- Create in `backend/src/main/java/com/niskora/identity/`: `Refusal.java`, `UserRefusedException.java` (both moved out of `UserService`), `NewPassword.java`, `NewUser.java`
- Modify: `UserService.java` (`createFirstUser`, `create`), and the imports in `FirstUserCommand.java`, `UsersController.java`, `UserServiceTest.java`
- Test: create `NewPasswordTest.java` and `NewUserTest.java` in `backend/src/test/java/com/niskora/identity/`

**Interfaces:**
- Produces: `record Refusal(String field, String code, String message)` and `final class UserRefusedException`, members unchanged.
- Produces: `record NewPassword(String text)` with `static final int SHORTEST = 8`, `List<Refusal> refusals(String field)`, and a `toString()` of `NewPassword[hidden]`.
- Produces: `record NewUser(String loginName, String fullName, NewPassword password)`. Its compact constructor strips both names. It has `void check(boolean loginNameTaken)`, which throws one `UserRefusedException` with every refusal, `UserRefusedException loginNameTaken()`, and `static void checkFirst(long existingUsers)`.
- `UserService.create(String, String, String)` and `createFirstUser(String, String, String)` keep their signatures.

- [ ] **Step 1: Write the failing `NewPasswordTest`.**
  - `aPasswordOfEightCharactersIsLongEnough`: `refusals("password")` is empty.
  - `aShorterPasswordIsRefusedUnderTheFieldItCameIn`: seven characters under `"newPassword"` gives exactly `new Refusal("newPassword", "TOO_SHORT", "The password must be at least 8 characters long.")`.
  - `aPasswordIsNeverPrinted`: neither `NewPassword.toString()` nor `NewUser.toString()` contains the text.
- [ ] **Step 2: Write the failing `NewUserTest`.**
  - `namesAreKeptWithoutTheSpacesAroundThem`: `" rina "` and `" Rina Wulandari "` are stripped.
  - `aBlankLoginNameIsRefused`: `loginName`, `REQUIRED`, "The login name must not be blank."
  - `aLoginNameOfTwoWordsIsRefused`, parameterized over a space, a tab and a line break: `loginName`, `MUST_BE_ONE_WORD`, "The login name must be one word."
  - `aTakenLoginNameIsRefused`: `loginName`, `LOGIN_NAME_TAKEN`, "The login name rina is taken.", and `loginNameTaken()` carries the same refusal.
  - `aLoginNameThatIsNotOneWordIsNotAlsoCalledTaken`: `check(true)` gives only `MUST_BE_ONE_WORD`.
  - `aBlankFullNameIsRefused`: `fullName`, `REQUIRED`, "The full name must not be blank."
  - `everyBrokenRuleIsRefusedAtOnce`: codes in the order login name, full name, password.
  - `aUserThatBreaksNoRuleIsAccepted`.
  - `onlyTheFirstUserIsTheFirst`: `checkFirst(0)` passes. `checkFirst(1)` throws code `FIRST_USER_EXISTS`, "A user already exists, so this is not the first one."
- [ ] **Step 3: Run them.** `./mvnw test -Dtest='NewPasswordTest,NewUserTest'`. Expected: does not compile.
- [ ] **Step 4: Implement the four types** and run again. Expected: PASS.
- [ ] **Step 5: Make `UserService` ask them.** `create` builds the `NewUser`, looks the login name up, calls `check`, hashes and saves. The unique-index violation throws `newUser.loginNameTaken()`. `createFirstUser` still takes the table lock before it counts. `SHORTEST_PASSWORD` goes. `resetPassword` and `changeOwnPassword` use `NewPassword.refusals(field)` until Task 4.
- [ ] **Step 6: Run identity's tests.** `./mvnw test -Dtest='com.niskora.identity.*Test,NamingRulesTest'`. Expected: PASS.
- [ ] **Step 7: Commit.** `git commit -m "refactor: move the rules for a new user into the domain (ENG-17)"`

### Task 4: Move the rules for changing an account into the domain

**Files:**
- Modify: `User.java`, `NewPassword.java`, `UserService.java` in `backend/src/main/java/com/niskora/identity/`
- Test: create `UserTest.java`, extend `NewPasswordTest.java`

**Interfaces:**
- Consumes: `Refusal`, `UserRefusedException` and `NewPassword` from Task 3.
- Produces on `User`, the checks: `void checkPasswordResetBy(UUID by)`, `void checkPasswordChangeBy(UUID by)`, `void checkDisablingBy(UUID by)`.
- Produces on `User`, the changes: `void resetPassword(String newHash, UUID by, Instant at)`, `void changePassword(String newHash, UUID by, Instant at)`, `void disable(UUID by, Instant at)`, `void enable(UUID by, Instant at)`. The first three call their own check before anything else, so no caller can skip the rule. `disable` and `enable` change nothing when the account is already in that state. `setPasswordHash` and `setDisabled` go: `User` has no open setter left.
- Produces on `NewPassword`: `void checkForReset()` (field `password`) and `void checkForChange(boolean currentPasswordIsRight)` (fields `currentPassword`, then `newPassword`). Each throws one `UserRefusedException` with every refusal.

- [ ] **Step 1: Write the failing `UserTest`,** with users made by `new User(...)`.
  - `nobodyResetsTheirOwnPassword`: code `CANNOT_RESET_OWN_PASSWORD`, "A user changes their own password, giving the current one." Another user's id passes.
  - `aUserChangesOnlyTheirOwnPassword`: code `CAN_ONLY_CHANGE_OWN_PASSWORD`, "A user changes only their own password; another user's is reset." Their own id passes.
  - `nobodyDisablesTheirOwnAccount`: code `CANNOT_DISABLE_OWN_ACCOUNT`, "Nobody can disable their own account." Another user's id passes.
  - `disablingRecordsWhoDidItAndWhen`: `isDisabled()`, `changedBy()` and `changedAt()`.
  - `disablingADisabledAccountKeepsWhoDisabledItAndWhen`: a second `disable` by someone else, later, leaves `changedBy()` and `changedAt()` as they were.
  - `enablingAnEnabledAccountKeepsWhoChangedItAndWhen`: the same for `enable`.
  - `aNewPasswordRecordsWhoSetItAndWhen`: after `resetPassword` by another user, and after `changePassword` by the user, `passwordHash()`, `changedBy()` and `changedAt()` are the new ones.
  - `aRefusedChangeLeavesTheAccountAsItWas`: with no check called first, `resetPassword` and `disable` by the user, and `changePassword` by someone else, each throw the code of their rule. `passwordHash()`, `isDisabled()`, `changedBy()` and `changedAt()` stay as they were.
- [ ] **Step 2: Add the failing `NewPasswordTest` cases.**
  - `aWrongCurrentPasswordAndAShortNewOneAreRefusedAtOnce`: `WRONG_PASSWORD` on `currentPassword` ("The current password is wrong."), then `TOO_SHORT` on `newPassword`.
  - `aRightCurrentPasswordAndALongEnoughNewOneAreAccepted`.
  - `aResetToAShortPasswordIsRefused`: `TOO_SHORT` on `password`.
- [ ] **Step 3: Run them.** `./mvnw test -Dtest='UserTest,NewPasswordTest'`. Expected: does not compile.
- [ ] **Step 4: Implement the methods** and run again. Expected: PASS.
- [ ] **Step 5: Make `UserService` ask them,** in the order Global Constraints gives. `throttle.succeeded` still runs when the current password is right, even if the new one is too short. The service still calls each own-account check first, although the change checks it again: the refusal must come before the version, the throttle and the hashing. `disable` and `enable` always call `saveAndFlush`: Hibernate writes nothing for an unchanged user, so the version stays. The service's private `setDisabled` goes. `ExpectedVersion.matches` keeps deciding whether a version is stale, and the service keeps looking up who made the latest change. `refuseIfAny` and `checkLength` go.
- [ ] **Step 6: Run identity's tests.** `./mvnw test -Dtest='com.niskora.identity.*Test,NamingRulesTest'`. Expected: PASS, with no change to a test from Task 1.
- [ ] **Step 7: Commit.** `git commit -m "refactor: move the rules for changing an account into the domain (ENG-17)"`

### Task 5: Check every service and run the gate

**Files:** none expected.

- [ ] **Step 1: Read what is left in `UserService`.** Each `if` or `throw` is one of these: the user does not exist, the version does not match, the throttle says wait, the current password matched, or the unique index was violated. Anything else is a rule still to move.
- [ ] **Step 2: Check the names.** `grep -rn "IdempotencyKeyService\|SHORTEST_PASSWORD\|setPasswordHash\|setDisabled\|UserService.Refusal\|UserService.UserRefusedException" backend/src docs --include=*.java --include=*.md`, leaving out `docs/plans/`, finds nothing. `LoginService` is the only other `Service` in `identity`, and `common` has none.
- [ ] **Step 3: Run the gate.** `./mvnw verify` in `backend/`. Expected: BUILD SUCCESS, and `git status` shows no change to `docs/api/openapi.yaml`. Commit `docs/modules/` if it was regenerated.
