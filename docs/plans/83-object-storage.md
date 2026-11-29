# Object Storage for uploaded files Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following the ticket flow in `CLAUDE.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the backend one way to put a file under a key in an S3-compatible bucket and read it back, with a fake for use case tests and RustFS in the local stack.

**Architecture:** A port, `ObjectStorage`, and its key type sit in the public package of the technical module `common`, so both `catalogue` (photos) and `imports` (originals) can use it under ENG-10 and ENG-13. One adapter, `S3ObjectStorage` in `com.niskora.common.storage`, speaks plain S3 through the AWS SDK for Java v2, so it works against OCI Object Storage in production and RustFS locally. The backend reads five settings from its environment and refuses to start when one is missing or blank. The local Object Storage is RustFS: it is Apache-2.0, it publishes `linux/arm64` and `linux/amd64` images, and it releases every week or two (1.0.7 came out on 2026-11-26). It runs as one container, set up with a few environment variables. MinIO's community edition is archived, and SeaweedFS takes more setup for a local stand-in.

**Tech Stack:** Java 25, Spring Boot 4.1.2, Spring Modulith 2, AWS SDK for Java v2 (`software.amazon.awssdk:s3`), Testcontainers, RustFS 1.0.7, Docker Compose.

**Spec:** GitHub issue byanto/niskora#83 and its comment "Settled before planning" (key scheme, where the local Object Storage runs, which one, module). The rules it cites are in `docs/spec/`: PLT-5, PLT-10, PLT-11, PLT-21, PLT-22, PLT-23, PLT-25, FND-11, FND-25, ENG-11, ENG-13, ENG-34.

## Global Constraints

- Every behaviour is written test first (ENG-32). Every implementer follows `source-driven-development`: check against the docs for Spring Boot 4.1, Spring Modulith 2, the AWS SDK for Java v2 at the version added, RustFS 1.0.7 and OCI's Amazon S3 Compatibility API. Never use Spring Boot 3 patterns (ENG-7).
- Repositories are never faked. Object Storage is one of the three things that may be (ENG-34).
- Docker images are pinned by digest (ENG-53). The RustFS image in the test is the same reference, with the same digest, as in `compose.override.yaml`, the way `PostgresTestConfiguration` mirrors `compose.yaml`.
- `compose.yaml` names neither the local Object Storage nor any of its settings (PLT-11, issue comment point 2). Local passwords live only in `compose.override.yaml`.
- The settings, read from the environment (PLT-10): `NISKORA_STORAGE_ENDPOINT`, `NISKORA_STORAGE_REGION`, `NISKORA_STORAGE_BUCKET`, `NISKORA_STORAGE_ACCESS_KEY`, `NISKORA_STORAGE_SECRET_KEY`. They bind to `niskora.storage.endpoint`, `.region`, `.bucket`, `.access-key` and `.secret-key`.
- The three prefixes, exactly: `imports/daily/`, `imports/history/`, `photos/`.
- The secret key appears in no log line, no exception message and no `toString()`.
- No AWS SDK type crosses the port. Callers see only `ObjectStorage`, `ObjectKey`, `StorageArea`, `StoredObject` and `ObjectStorageException`.
- Test names follow ENG-95 (byanto/niskora#94): a camelCase sentence about the behaviour, no `@DisplayName`, no `@Nested`, and `@ParameterizedTest(name = ...)` for each case.
- Never use "store" as a noun for Object Storage or RustFS, in code, comments, test names or docs. A Store is a sales channel account (`GLOSSARY.md`). Say "Object Storage", or name RustFS or OCI. "Store" as a verb ("store a file") is fine.
- No data from `samples/` and no real business name goes into code, tests or docs.
- `./mvnw spotless:apply` before each commit. Error Prone and NullAway fail the build.

## Review Focus

1. **A key name that escapes its prefix** (`..`, a leading `/`, `//`, a backslash, an over-long name). It must be refused when the `ObjectKey` is made, never sent to Object Storage. Covered by Task 1.
2. **Object Storage is unreachable, the bucket is missing or the credentials are wrong.** The caller must get an `ObjectStorageException`, never an empty result and never an AWS type, so an import fails as a whole (FND-11). Covered by Task 3.
3. **A large file, such as a 90-day order export.** It must stream through and come back byte for byte. Covered by Task 2's contract, which Task 3 runs against RustFS.
4. **A setting that is present but blank** (`NISKORA_STORAGE_BUCKET=` in an installation's file). It must stop the start like a missing one. Covered by Task 4.
5. **The secret key leaking through a failed start**, which Spring's failure report prints. Covered by Task 4.

---

### Task 1: The object key and its three areas

**Files:**
- Create: `backend/src/main/java/com/niskora/common/StorageArea.java`
- Create: `backend/src/main/java/com/niskora/common/ObjectKey.java`
- Test: `backend/src/test/java/com/niskora/common/ObjectKeyTest.java`

**Interfaces:**
- Produces: `public enum StorageArea { DAILY_IMPORTS, HISTORY_IMPORTS, PHOTOS; public String prefix() }` with prefixes `imports/daily/`, `imports/history/` and `photos/`. The Javadoc cites PLT-22, PLT-23 and PLT-25 for the first two and FND-25 for photos, and says that only `DAILY_IMPORTS` is covered by the lifecycle rule.
- Produces: `public record ObjectKey(StorageArea area, String name)` with `public String value()`, which returns `area.prefix() + name`.

- [ ] **Step 1: Write the failing tests** (plain JUnit, a domain test under ENG-33)
  - `valueIsTheAreaPrefixFollowedByTheName`: `new ObjectKey(DAILY_IMPORTS, "0193a7f2/orders.xlsx").value()` is `"imports/daily/0193a7f2/orders.xlsx"`. `HISTORY_IMPORTS` gives `"imports/history/..."` and `PHOTOS` gives `"photos/..."`.
  - `acceptsLettersDigitsDotsDashesAndUnderscoresInSegments`: `"a"`, `"A-1_b.2"` and `"x/y/z.jpg"` are accepted.
  - `refusesANameThatCouldEscapeItsArea`, `@ParameterizedTest(name = "\"{0}\" is refused")`. Each of these throws `IllegalArgumentException`:
    - `""`, `" "`, `"/a"`, `"a/"`, `"a//b"`;
    - `".."`, `"a/../b"`, `"."`, `".hidden"`;
    - `"a\\b"`, `"a b"`, `"ä.xlsx"`, `"a?b"`.
  - `refusesANameLongerThan512Characters`: 512 characters of `"a"` pass and 513 throw.
- [ ] **Step 2: Run them to see them fail.** Run `./mvnw test -Dtest=ObjectKeyTest` in `backend/`. Expected: compilation failure (no `ObjectKey`).
- [ ] **Step 3: Implement the two types.** The name rule goes in the compact constructor: one or more segments joined by `/`, each matching `[A-Za-z0-9][A-Za-z0-9._-]*`, at most 512 characters in all. The exception message states the rule and quotes the name. Reject a null area or name too (NullAway).
- [ ] **Step 4: Run the tests to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Add the object key and its three storage areas"`

### Task 2: The port, its fake and the contract both adapters keep

**Files:**
- Create: `backend/src/main/java/com/niskora/common/ObjectStorage.java`
- Create: `backend/src/main/java/com/niskora/common/StoredObject.java`
- Create: `backend/src/main/java/com/niskora/common/ObjectStorageException.java`
- Create: `backend/src/test/java/com/niskora/common/ObjectStorageContract.java`
- Create: `backend/src/test/java/com/niskora/common/InMemoryObjectStorage.java`
- Create: `backend/src/test/java/com/niskora/common/FakeObjectStorageConfiguration.java`
- Test: `backend/src/test/java/com/niskora/common/InMemoryObjectStorageTest.java`
- Modify: `docs/spec/engineering.md` (ENG-11)

**Interfaces:**
- Consumes: `ObjectKey`, `StorageArea` (Task 1).
- Produces:
  - `public interface ObjectStorage`, with two methods:
    - `void put(ObjectKey key, InputStream content, long length, String contentType)`. It replaces whatever the key held and throws `ObjectStorageException` when the file is not stored.
    - `Optional<StoredObject> get(ObjectKey key)`. It is empty only when nothing is stored under the key, and throws `ObjectStorageException` for any other failure.
  - `public record StoredObject(InputStream content, long length, String contentType) implements AutoCloseable`. `close()` closes `content`, and the caller closes it.
  - `public class ObjectStorageException extends RuntimeException` with `(String message, Throwable cause)`. The message names `key.value()` and never a credential.
  - Test sources: `public abstract class ObjectStorageContract { protected abstract ObjectStorage storage(); }`, `public class InMemoryObjectStorage implements ObjectStorage`, and `@TestConfiguration(proxyBeanMethods = false) public class FakeObjectStorageConfiguration`, whose `@Bean @Primary InMemoryObjectStorage` a use case test imports (ENG-34). The first user of `FakeObjectStorageConfiguration` is byanto/niskora#84.

- [ ] **Step 1: Write the contract as failing tests**, in `ObjectStorageContract`:
  - `getReturnsWhatWasPut`: put the 5 bytes `"hello"` as `"text/plain"` under `DAILY_IMPORTS/"a/hello.txt"`. `get` returns those bytes, length `5` and content type `"text/plain"`.
  - `getOfAKeyNeverPutIsEmpty`.
  - `putOnAnExistingKeyReplacesIt`: put `"one"`, then `"two"` under the same key. `get` returns `"two"`.
  - `theSameNameInTwoAreasIsTwoObjects`: put `"daily"` under `DAILY_IMPORTS/"x.xlsx"` and `"photo"` under `PHOTOS/"x.xlsx"`. Each `get` returns its own content.
  - `aLargeFileComesBackIntact`: 20 MiB of bytes from `new Random(83)`. `get` returns content equal to them, and length `20 * 1024 * 1024`.

  `InMemoryObjectStorageTest extends ObjectStorageContract` returns a new `InMemoryObjectStorage` per test.
- [ ] **Step 2: Run them to see them fail.** Run `./mvnw test -Dtest=InMemoryObjectStorageTest`. Expected: compilation failure.
- [ ] **Step 3: Implement the port types and `InMemoryObjectStorage`.** The fake keeps the bytes and the content type in a `ConcurrentHashMap<String, ...>` keyed by `key.value()`. It reads exactly `length` bytes, and `get` hands out a fresh `ByteArrayInputStream` each time. `FakeObjectStorageConfiguration` declares the one `@Primary` bean.
- [ ] **Step 4: Run the tests to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Name the port in ENG-11.** In `docs/spec/engineering.md`, add to ENG-11's list of what `common` holds: "the port to Object Storage, with its keys under the three prefixes of PLT-11 (PLT-5)".
- [ ] **Step 6: Commit.** `git commit -m "Add the object storage port, its fake and the contract both keep"`

### Task 3: The S3 adapter, proven against RustFS

**Files:**
- Modify: `backend/pom.xml` (the AWS SDK BOM in `dependencyManagement`; `software.amazon.awssdk:s3` without `netty-nio-client`, since only the sync client is used)
- Create: `backend/src/main/java/com/niskora/common/storage/ObjectStorageProperties.java`
- Create: `backend/src/main/java/com/niskora/common/storage/S3ObjectStorage.java`
- Create: `backend/src/test/java/com/niskora/common/storage/RustFsContainer.java`
- Test: `backend/src/test/java/com/niskora/common/storage/S3ObjectStorageTest.java`
- Test: `backend/src/test/java/com/niskora/StorageRulesTest.java`

**Interfaces:**
- Consumes: the port types (Task 2), `ObjectStorageContract` (Task 2).
- Produces:
  - `record ObjectStorageProperties(URI endpoint, String region, String bucket, String accessKey, String secretKey)`. Its `toString()` shows `secretKey` as `"***"`. Task 4 adds binding and validation.
  - `final class S3ObjectStorage implements ObjectStorage, AutoCloseable`, with `static S3ObjectStorage create(ObjectStorageProperties properties)`. The factory builds the one `S3Client` the application uses, so the test proves the production client settings, and `close()` closes that client.

- [ ] **Step 1: Write the failing tests.**
  - `S3ObjectStorageTest extends ObjectStorageContract` runs the whole contract against one RustFS container, started once for the class. Before the tests, it creates the bucket `niskora-test` with its own `S3Client`.
  - `RustFsContainer` is a `GenericContainer` on the image `rustfs/rustfs:1.0.7@sha256:<digest of the 1.0.7 index>`. It sets the access key `niskora` and the secret key `niskora-test-secret` through RustFS's environment variables, and waits on the S3 port being ready (check RustFS's docs for the variable names and a readiness path).
  - The test class adds these tests:
    - `putToAMissingBucketFailsWithAnObjectStorageException` and `getFromAMissingBucketFailsWithAnObjectStorageException`, with bucket `no-such-bucket`. The exception's message contains the key's value and its cause is the SDK exception.
    - `wrongCredentialsFailWithAnObjectStorageException`, with the secret key `wrong-secret`. The exception's message and its causes' messages do not contain `wrong-secret`.
    - `anUnreachableObjectStorageFailsWithAnObjectStorageException`, with the endpoint `http://localhost:1`.
  - `StorageRulesTest.onlyTheStorageAdapterUsesTheAwsSdk` is an ArchUnit rule, in the style of `TimeRulesTest`. No class outside `com.niskora.common.storage..` depends on `software.amazon.awssdk..`.
- [ ] **Step 2: Run them to see them fail.** Run `./mvnw test -Dtest='S3ObjectStorageTest,StorageRulesTest'` with Docker running. Expected: compilation failure.
- [ ] **Step 3: Implement `S3ObjectStorage`.**
  - Build the client with:
    - `endpointOverride(endpoint)`;
    - `Region.of(region)`;
    - `StaticCredentialsProvider`;
    - `forcePathStyle(true)`;
    - `requestChecksumCalculation(WHEN_REQUIRED)` and `responseChecksumValidation(WHEN_REQUIRED)`.
  - Why these settings: OCI's S3 Compatibility API needs path-style requests, and SDK releases since 2.30 send checksum headers by default that some S3-compatible services reject. Check both against OCI's and the SDK's current docs and cite them in a code comment.
  - `put` uses `RequestBody.fromInputStream(content, length)`.
  - `get` uses `getObject` as a `ResponseInputStream`, and maps `NoSuchKeyException` to `Optional.empty()`.
  - Any other `SdkException` becomes an `ObjectStorageException("Could not store|read " + key.value(), e)`.
- [ ] **Step 4: Run the tests to see them pass.** Same command. Expected: PASS, including the five contract tests.
- [ ] **Step 5: Commit.** `git commit -m "Add the S3 adapter and prove it against RustFS"`

### Task 4: The settings, and a backend that will not start without them

**Files:**
- Modify: `backend/src/main/java/com/niskora/common/storage/ObjectStorageProperties.java` (`@ConfigurationProperties("niskora.storage")`, `@Validated`)
- Create: `backend/src/main/java/com/niskora/common/storage/ObjectStorageConfiguration.java`
- Modify: `backend/src/main/resources/application.yaml`
- Create: `backend/src/test/resources/config/application.yaml`
- Test: `backend/src/test/java/com/niskora/common/storage/ObjectStorageConfigurationTest.java`
- Modify: `backend/src/test/java/com/niskora/BackendStartsTest.java`
- Modify: `docs/spec/platform.md` (PLT-11)

**Interfaces:**
- Consumes: `ObjectStorageProperties`, `S3ObjectStorage.create` (Task 3).
- Produces: `@Configuration(proxyBeanMethods = false) class ObjectStorageConfiguration`, with `@EnableConfigurationProperties(ObjectStorageProperties.class)` and `@Bean ObjectStorage objectStorage(ObjectStorageProperties properties)`. The bean is closed with the context.

- [ ] **Step 1: Write the failing tests.**
  - In `ObjectStorageConfigurationTest`, an `ApplicationContextRunner` with `ObjectStorageConfiguration` and validation runs these:
    - `startsWithEverySettingAndOffersTheObjectStorage`: with all five set, the context has one `ObjectStorage`, and it is an `S3ObjectStorage`.
    - `aMissingSettingStopsTheStart`, `@ParameterizedTest(name = "without {0}")` over the five property names: the context has failed and the failure text names `niskora.storage.<name>`.
    - `aBlankSettingStopsTheStart`, `@ParameterizedTest(name = "{0} blank")`, with value `"  "`: the same assertions.
    - `anEndpointThatIsNotAnHttpUrlStopsTheStart`: the values `"rustfs:9000"` and `"ftp://host"` fail and name `niskora.storage.endpoint`.
    - `theSecretKeyIsInNoFailure`: with the bucket blank and the secret `s3cr3t-value`, the failure's full stack trace text does not contain `s3cr3t-value`.
  - In `BackendStartsTest`, `offersTheObjectStorage`: the whole backend autowires an `ObjectStorage`, and it is not an `InMemoryObjectStorage`.
- [ ] **Step 2: Run them to see them fail.** Run `./mvnw test -Dtest='ObjectStorageConfigurationTest,BackendStartsTest'`. Expected: failures, because no configuration exists yet.
- [ ] **Step 3: Implement the configuration.**
  - Add the bean validation: `@NotBlank` on the strings and `@NotNull` on the endpoint, plus a check that the endpoint is absolute with an `http` or `https` scheme.
  - In `application.yaml`, under `niskora:`, map each property from its variable with an empty default, so that a missing variable reaches validation rather than a placeholder error: `storage.endpoint: ${NISKORA_STORAGE_ENDPOINT:}` and so on for the five. Add a comment citing PLT-10 and PLT-11.
  - `src/test/resources/config/application.yaml` sets harmless values for every Spring test: endpoint `http://localhost:1`, region `us-east-1`, bucket `niskora-test`, and keys `test` and `test-secret`. Its comment says:
    - Spring Boot loads it on top of the main file;
    - nothing listens at that endpoint;
    - a use case test that stores files imports `FakeObjectStorageConfiguration`.
- [ ] **Step 4: Run the tests to see them pass.** Same command, then `./mvnw test` for the whole suite. Expected: PASS. Every existing Spring test starts with the test settings.
- [ ] **Step 5: Add PLT-11's row.** In `docs/spec/platform.md`, add a row to PLT-11's table:

  | What | Contract |
  | --- | --- |
  | Object Storage | An S3-compatible bucket (OCI Object Storage, PLT-5), reached with path-style requests through `NISKORA_STORAGE_ENDPOINT`, `NISKORA_STORAGE_REGION`, `NISKORA_STORAGE_BUCKET`, `NISKORA_STORAGE_ACCESS_KEY` and `NISKORA_STORAGE_SECRET_KEY`. One left out or blank stops the backend from starting. Keys live under three prefixes: `imports/daily/` (deleted after 1 year by the lifecycle rule, PLT-22), `imports/history/` (kept forever, PLT-23, PLT-25) and `photos/` (FND-25). The lifecycle rule covers `imports/daily/` only. |

  Remove "the Object Storage credentials (PLT-5)" from the sentence under the table that lists rows still to come.
- [ ] **Step 6: Commit.** `git commit -m "Read the object storage settings and refuse to start without them"`

### Task 5: RustFS in the local stack

**Files:**
- Modify: `compose.override.yaml`
- Modify: `README.md` (where it describes the local stack)

**Interfaces:**
- Consumes: the five settings (Task 4).
- Produces: the local services `rustfs` and `rustfs-bucket`, and the local bucket `niskora-uploads`.

- [ ] **Step 1: Add RustFS to `compose.override.yaml`.**
  - `rustfs`:
    - image: the same pinned reference as `RustFsContainer`;
    - credentials: the access key `niskora` and the secret key `niskora-local-secret`, under the file's "Development passwords" comment;
    - a named volume `rustfs-data`;
    - ports: `127.0.0.1:9000:9000` (S3) and `127.0.0.1:9001:9001` (RustFS's console), each with a comment saying what it is for.
  - `rustfs-bucket`: a one-shot service on `amazon/aws-cli` pinned by digest, with `linux/arm64` and `linux/amd64` images. It retries until RustFS answers, then creates `niskora-uploads` if the bucket is missing, and exits 0. Running it again must also exit 0.
  - `backend`:
    - the five `NISKORA_STORAGE_*` variables: endpoint `http://rustfs:9000`, region `us-east-1`, bucket `niskora-uploads`, and the two keys above;
    - `depends_on: rustfs-bucket: condition: service_completed_successfully`.
  - Leave `compose.yaml` untouched.
- [ ] **Step 2: Start the stack the way CI does, and check that it comes up.** From the repo root, run `docker compose build`, then `docker compose up --detach --no-build --wait`, the journeys' exact command. Expected: it exits 0.
  - Then `curl --fail http://localhost:8000/api/health` answers `{"status":"UP"}` through Caddy. That shows the backend started, and it could not start without the settings.
  - Then `docker compose run --rm rustfs-bucket` exits 0 a second time.
  - If `--wait` fails because `rustfs-bucket` has exited, stop and report it rather than changing CI.
- [ ] **Step 3: Check that the backend refuses a stack without the Object Storage settings.** Comment out `NISKORA_STORAGE_BUCKET` in the override. `docker compose up --detach backend` leaves the backend exited, and `docker compose logs backend` names `niskora.storage.bucket`. Restore the line.
- [ ] **Step 4: Update `README.md`** wherever it describes what `docker compose up` starts: it now also starts RustFS, with its console on http://localhost:9001.
- [ ] **Step 5: Tear down and commit.** Run `docker compose down`, then `git commit -m "Run RustFS in the local stack for object storage"`.

## After the last task

The run session's finishing steps apply (`CLAUDE.md`, Ticket flow). The pull request description must say:

- Deploying this commit to production needs byanto/niskora-ops#16 done first, because from here on the backend does not start without the five settings.
- The change adds a row to PLT-11, which makes it a change to that rule.
