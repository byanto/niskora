# Upload a Merchant SKU list and read its report Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task, following the ticket flow in `CLAUDE.md`. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The operator drops a Merchant SKU list on Imports. niskora stores the original, imports its Single SKUs in the background in one transaction, and shows a report of the Merchant SKUs it added.

**Architecture:** Two new modules. `catalogue` owns the Merchant SKUs and offers one command in its own words: add these Single SKUs. `imports` owns everything about BigSeller's file. It stores the original in Object Storage before anything else, records the import as `PROCESSING` and answers 202. A worker inside the backend then claims the row, reads the original back, translates its rows and calls `catalogue`'s command in the same transaction that marks the import `ACCEPTED`. The `PROCESSING` row is the queue, so a restart only means the import runs again, and a technical error ends it `FAILED`. The frontend adds the `imports` feature: the Imports screen with its drop zone and list, the Import report, and a running indicator in the sidebar.

**Tech Stack:** Java 25, Spring Boot 4.1.2, Spring Modulith 2.1.2, PostgreSQL 18 with Flyway, fastexcel-reader 0.20.3 (`org.dhatim:fastexcel-reader`), React with TanStack Query and Router, openapi-fetch, MSW, Vitest, Playwright.

**Spec:** GitHub issue byanto/niskora#84 and its comment "Settled before planning" (the `FAILED` status and the queue, no record when storing fails, no `Idempotency-Key` on the upload, 200 MB streamed, the export's shape). The rules it cites are in `docs/spec/`: FND-6, FND-7, FND-9, FND-11, FND-12 (the hash only), FND-14, FND-15, FND-16 (adding only), FND-18, FND-19, FND-78, FND-81, FND-94, ENG-16, ENG-36, ENG-40, ENG-71, FE-2, FE-6, FE-7, FE-12, FE-13, FE-51 to FE-55, FE-76, FE-79.

## Global Constraints

- Every behaviour is written test first (ENG-32), following `mattpocock-skills:tdd`. Every implementer follows `source-driven-development`: check against the docs for Spring Boot 4.1, Spring Modulith 2.1, Jackson 3, springdoc for Boot 4, fastexcel-reader 0.20.3, TanStack Query 5 and Router 1, MSW 3 and Playwright 1.65. Never Spring Boot 3 patterns (ENG-7).
- Contract first (ENG-90): Task 3 writes the endpoints' signatures and types and regenerates `docs/api/openapi.yaml` and `frontend/src/lib/api/schema.d.ts` before any behaviour behind them.
- Module dependencies (ENG-10, ENG-13): `catalogue` declares `allowedDependencies = {}`, `imports` declares `{"catalogue"}`. `common` is the shared module. `imports` never depends on `identity`.
- Only `imports` knows BigSeller's column names, sheet names and spellings (ENG-16). No BigSeller word (`SKU Name`, `SKU Type`, `Single SKU`) appears in `catalogue`.
- Each module's SQL touches only its own schema, with no foreign key across schemas (ENG-19). Migrations are plain SQL under `db/migration/<module>/`, named `V<yyyyMMdd_HHmm>__<what>.sql` (ENG-59, ENG-60).
- Repositories are never faked. Object Storage is faked only with `FakeObjectStorageConfiguration` (ENG-34). Every test class that imports it calls `storage.clear()` in a `@BeforeEach`, because the one bean is shared by every test in the cached context (issue comment, point 6).
- Test names follow ENG-95: a camelCase sentence about the behaviour, no `@DisplayName`, no `@Nested`, `@ParameterizedTest(name = ...)` for each case.
- Class names follow byanto/niskora#101, which merges before this plan runs: a suffix names a technical role (`Controller`, `Request` and `Response` nested in their controller, `Service`, `Repository`, `Worker`, `Reader`), and a class with no suffix is a domain concept in the glossary's words (`MerchantSku`, `MerchantSkuCode`, `SingleSkuDetails`, `SingleSkuAdditions`, `Import`).
- The statuses, exactly: `PROCESSING`, `ACCEPTED`, `REJECTED`, `FAILED`. The one data set so far: `MERCHANT_SKU_LIST`. `REJECTED` is in the contract and set by nothing until #89.
- The upload takes no `Idempotency-Key`: it is marked `@WithoutIdempotencyKey` (issue comment, point 3).
- Uploads up to 200 MB, streamed to a temporary file and on to Object Storage, never held whole in memory (issue comment, point 4).
- Every endpoint is under `/api/imports/imports` (ENG-68). An import is addressed by a UUID (ENG-71).
- Test data is synthetic, with invented codes using the invented prefixes of FND-21 (`KRN`, `KC`, `BDL`, `LM`, `SJ` ...). No data from `samples/` and no real business name goes into code, tests, docs or the pull request.
- Never "store" as a noun for Object Storage (`GLOSSARY.md`). Use the glossary's terms: import, export, export time, Merchant SKU, Single SKU, Combination SKU.
- Frontend: every string through i18next in `src/lib/i18n/en/imports.ts`, enums mapped to translation keys (FE-57), the look from `docs/design.md`, screens judged at 1280 px (FE-106). A feature is used only through its `index.ts` (FE-50).
- `./mvnw spotless:apply` before each backend commit. Error Prone and NullAway fail the build. `pnpm check` must pass after each frontend task.

## Review Focus

1. **An import cut off by a restart, or one that brings the backend down every time it runs** (a 200 MB file that runs it out of memory). The first runs again from the stored original. The second must not loop forever: after 3 attempts it ends `FAILED`. Covered by Task 5.
2. **An upload over 200 MB, or a large one on a slow line.** Over the limit it is refused with 413 before anything is stored or recorded. Below it, it streams through and is never held in memory, also not by the idempotency filter. Covered by Task 4.
3. **Object Storage is down when the operator uploads.** They get a 503 with a translated message next to the drop zone, and no import appears in the list. Covered by Tasks 4 and 6.
4. **An original removed by the 1-year lifecycle rule** (PLT-22). The report still opens, and its download link answers 404 `ORIGINAL_NOT_KEPT` rather than a 500. Covered by Task 4.
5. **File names as they really come.** BigSeller's split files end in `(1)`, a renamed file has no 17 digits, the digits can make an impossible date, and a name can hold spaces, quotes or non-ASCII letters, which the download's `Content-Disposition` must carry intact. Covered by Tasks 2 and 4.

---

### Task 1: The catalogue adds Single SKUs

**Files:**
- Create: `backend/src/main/java/com/niskora/catalogue/package-info.java`
- Create: `backend/src/main/java/com/niskora/catalogue/MerchantSkuCode.java`
- Create: `backend/src/main/java/com/niskora/catalogue/SingleSkuDetails.java`
- Create: `backend/src/main/java/com/niskora/catalogue/SingleSkuAdditions.java` (domain rule, package-private)
- Create: `backend/src/main/java/com/niskora/catalogue/MerchantSkuService.java`
- Create: `backend/src/main/java/com/niskora/catalogue/MerchantSku.java` (entity, package-private), `MerchantSkuRepository.java` (package-private)
- Create: `backend/src/main/resources/db/migration/catalogue/V20261206_0900__create_merchant_skus.sql`
- Test: `backend/src/test/java/com/niskora/catalogue/MerchantSkuCodeTest.java`
- Test: `backend/src/test/java/com/niskora/catalogue/SingleSkuDetailsTest.java`
- Test: `backend/src/test/java/com/niskora/catalogue/SingleSkuAdditionsTest.java`
- Test: `backend/src/test/java/com/niskora/catalogue/MerchantSkuServiceTest.java`

**Interfaces:**
- Produces (public, `com.niskora.catalogue`):
  - `public record MerchantSkuCode(String value)`. The compact constructor trims (FND-18) and refuses a blank code with `IllegalArgumentException`. After trimming the code is kept and compared exactly: no case folding. `toString()` returns `value`.
  - `public record SingleSkuDetails(MerchantSkuCode code, String title)`: what a source says about one Single SKU. The compact constructor trims `title` and refuses a blank one with `IllegalArgumentException` naming the code: BigSeller requires a title on every Merchant SKU. #88 uses the same type to update a known Single SKU, so the name says nothing about whether it is new.
  - `@Service public class MerchantSkuService` with `@Transactional public int addSingleSkus(List<SingleSkuDetails> skus)`. It loads the known codes among those given, asks `SingleSkuAdditions` which to add, saves them and returns how many. It joins the caller's transaction (FND-9) and holds no rule of its own (ENG-17, byanto/niskora#101).
  - `public long count()` on `MerchantSkuService`, for tests and later screens.
- Produces (package-private, pure Java, no Spring import):
  - `final class SingleSkuAdditions` with `static List<SingleSkuDetails> of(List<SingleSkuDetails> given, Set<MerchantSkuCode> known)`. It returns the given Single SKUs whose code is not known, in the given order. A code given twice throws `IllegalArgumentException` naming the code. A known code is left out: updating it is #88.
- Schema `catalogue`, table `merchant_skus`: `code text primary key check (btrim(code) <> '')`, `title text not null check (btrim(title) <> '')`, `added_at timestamptz not null`. `added_at` comes from the injected `Clock` (ENG-64).

- [ ] **Step 1: Write the failing domain tests** (plain JUnit, no Spring, no database):
  - `MerchantSkuCodeTest`:
    - `aCodeIsTrimmed`: `new MerchantSkuCode("  KRN0001-RED \t").value()` is `"KRN0001-RED"`.
    - `aCodeKeepsItsCase`: `new MerchantSkuCode("krn0001")` is not equal to `new MerchantSkuCode("KRN0001")`.
    - `aBlankCodeIsRefused`, `@ParameterizedTest(name = "\"{0}\" is refused")` over `""`, `" "`, `"\t"`.
  - `SingleSkuDetailsTest`:
    - `aTitleIsTrimmed`: the title `"  Kirana Teapot Red "` is kept as `"Kirana Teapot Red"`.
    - `aBlankTitleIsRefused`, `@ParameterizedTest(name = "\"{0}\" is refused")` over `""`, `" "`, `"\t"`. The message names the code.
  - `SingleSkuAdditionsTest`:
    - `unknownCodesAreAddedInTheGivenOrder`: `KRN0001-RED`, `LM0002`, `SJ0003-L` with nothing known gives all three, in that order.
    - `aKnownCodeIsLeftOut`: the same with `LM0002` known gives `KRN0001-RED` and `SJ0003-L`.
    - `aCodeGivenTwiceIsRefused`: `KRN0001-RED`, `LM0002`, `KRN0001-RED` throws `IllegalArgumentException` whose message contains `KRN0001-RED`.
    - `aCodeGivenTwiceIsRefusedEvenWhenKnown`: the same list with `KRN0001-RED` known still throws.
- [ ] **Step 2: Run them to see them fail.** `./mvnw test -Dtest='MerchantSkuCodeTest,SingleSkuDetailsTest,SingleSkuAdditionsTest'` in `backend/`. Expected: compilation failure.
- [ ] **Step 3: Implement `MerchantSkuCode`, `SingleSkuDetails` and `SingleSkuAdditions`.**
- [ ] **Step 4: Write the failing use case tests** in `MerchantSkuServiceTest` (`@SpringBootTest`, `@DatabaseTest`, the same annotations as `UsersTest` so they share a context). They prove only what needs the database: the saving, and that a refusal saves nothing.
  - `newCodesAreSaved`: `addSingleSkus` with `KRN0001-RED`, `LM0002`, `SJ0003-L` returns `3`, and `count()` is `3`.
  - `aKnownCodeKeepsItsFirstTitle`: add `KRN0001-RED`, then add `KRN0001-RED` (another title) and `LM0002`. The second call returns `1`, and the stored title of `KRN0001-RED` is the first.
  - `aRefusedListSavesNothing`: a list with `KRN0001-RED` twice throws, and `count()` is `0`.
- [ ] **Step 5: Run them to see them fail.** `./mvnw test -Dtest=MerchantSkuServiceTest`. Expected: compilation failure.
- [ ] **Step 6: Implement the module.** The package Javadoc names what `catalogue` owns per ENG-10, and `@ApplicationModule(allowedDependencies = {})`. Find the known codes with one query over the given codes, not one per code. Insert the rest in batches.
- [ ] **Step 7: Run the four test classes and `ModularityTest` to see them pass**, then commit `docs/modules/` if the diagram changed. `./mvnw test -Dtest='MerchantSkuCodeTest,SingleSkuDetailsTest,SingleSkuAdditionsTest,MerchantSkuServiceTest,ModularityTest'`. Expected: PASS.
- [ ] **Step 8: Commit.** `git commit -m "Add the catalogue module, which adds Single SKUs"`

### Task 2: Reading a Merchant SKU list

**Files:**
- Modify: `backend/pom.xml` (`org.dhatim:fastexcel-reader:0.20.3`, version in a property)
- Create: `backend/src/main/java/com/niskora/imports/package-info.java`
- Create: `backend/src/main/java/com/niskora/imports/DataSet.java`
- Create: `backend/src/main/java/com/niskora/imports/ExportTime.java`
- Create: `backend/src/main/java/com/niskora/imports/bigseller/MerchantSkuListReader.java`
- Create: `backend/src/main/java/com/niskora/imports/bigseller/MerchantSkuListRow.java`
- Create: `backend/src/main/java/com/niskora/imports/bigseller/UnrecognisedExportException.java`
- Create: `backend/src/test/resources/exports/Merchant_SKU20261116110200674.xlsx` and `backend/src/test/resources/exports/README.md`
- Test: `backend/src/test/java/com/niskora/imports/ExportTimeTest.java`
- Test: `backend/src/test/java/com/niskora/imports/bigseller/MerchantSkuListReaderTest.java`
- Test: `backend/src/test/java/com/niskora/imports/bigseller/MerchantSkuListSamplesTest.java`
- Modify: `docs/spec/engineering.md` (ENG-6)

**Interfaces:**
- Produces:
  - `public enum DataSet { MERCHANT_SKU_LIST }` in `com.niskora.imports`.
  - `final class ExportTime` with `static Optional<Instant> fromFileName(String fileName)`. The 17 digits of FND-94, in Jakarta time, directly before the extension, optionally followed by a `(n)` suffix as BigSeller names a split export (issue comment, point 5). Anything else, or digits that make no real moment, gives empty.
  - `public record MerchantSkuListRow(String code, String title)` in `com.niskora.imports.bigseller`: cells trimmed, as the file holds them.
  - `public final class MerchantSkuListReader` with `public static boolean recognises(Path xlsx)` and `public static List<MerchantSkuListRow> singleSkus(Path xlsx)`. Neither depends on Spring (ENG-6). `singleSkus` throws `UnrecognisedExportException` (a `RuntimeException` with a message saying what is missing) when `recognises` would be false.
- The recognised shape (issue comment, point 5): the first sheet is named `SKU`, and its first row holds at least `SKU Name`, `Title`, `SKU Type`, `SPU Number` and `Multi-Unit Management`. The last two are not in the inventory list, so they tell the two apart. A row whose `SKU Type` is `Combination SKU` is skipped (#87). A row whose every cell is blank is skipped. Columns are found by name, never by position.

- [ ] **Step 1: Write the synthetic export (ENG-36).** Write a one-off throwaway program, not committed, with the `fastexcel` writer that makes `Merchant_SKU20261116110200674.xlsx`. Sheet `SKU` gets BigSeller's 47 headers, in this order: `SKU Name`, `Title`, `Category`, `GTIN`, `Cost Currency`, `Reference Cost Price`, `Selling Price Currency`, `Reference Selling Price`, `Promo Price`, `Promo Price Currency`, `SKU Alias`, `Brand`, `Material`, `Usage`, `Tag`, `Total On Hand Stock`, `Date of Sale`, `Net Weight(g)`, `Gross Weight(g)`, `Length(cm)`, `Width(cm)`, `Height(cm)`, `Volume(cm3)`, `Image URL`, `Merchant SKU Note`, `SKU Type`, `Merchant Code`, `Creation time`, `SPU Number`, `Multi-Unit Management`, `Base Unit`, `Purchase Unit`, then `Conversion Unit<n>`, `Conversion Rule<n>`, `Barcode<n>` for n = 1 to 5. Its rows:

  | SKU Name | Title | SKU Type |
  | --- | --- | --- |
  | `KRN0001-RED` | Kirana Teapot Red | Single SKU |
  | `  LM0002  ` | Lumio Desk Lamp | Single SKU |
  | `SJ0003-L` | Senja Shirt L | Single SKU |
  | `BDL0001` | Kirana Tea Set | Combination SKU |

  Then one fully blank row. The second sheet is `Combination SKU Details`, with one row for `BDL0001` made of `KRN0001-RED` × 1 and `SJ0003-L` × 2. Its 28 headers are the first 15 of the `SKU` sheet (`SKU Name` to `Tag`), then `Image URL`, `Net Weight(g)`, `Gross Weight(g)`, `Length(cm)`, `Width(cm)`, `Height(cm)`, `Volume(cm3)`, `Merchant SKU Note`, `Single SKU 1`, `SKU1 Title`, `SKU 1 Qty`, `Cost price allocation ratio for SKU1`, `SKU 1: Reference Cost Price`, with the last five repeated for 2 when a Combination SKU has two components, so this row's sheet has 33 headers. Every other cell is blank. `README.md` lists every file in the folder, its rows and what each is for.
- [ ] **Step 2: Write the failing tests.**
  - `ExportTimeTest`, `@ParameterizedTest(name = "{0} gives {1}")`:
    - `Merchant_SKU20261116110200674.xlsx` → `2026-11-16T04:02:00.674Z`
    - `Merchant_SKU20261113101239344(1).xlsx` → `2026-11-13T03:12:39.344Z`
    - `Order-Goods-all20261116110200674.zip` → `2026-11-16T04:02:00.674Z`
  - `aFileNameWithoutAnExportTimeGivesNone`, `@ParameterizedTest`: `merchant skus.xlsx`, `Order-Goods-all_20240701-20260816.zip`, `Merchant_SKU20261316110200674.xlsx` (month 13), `Merchant_SKU2026111611020067.xlsx` (16 digits), `Merchant_SKU20261116110200674 copy.xlsx`.
  - `MerchantSkuListReaderTest`, reading the synthetic file from the classpath into a temporary path:
    - `theSyntheticListIsRecognised`.
    - `singleSkusAreReadTrimmedAndCombinationSkusSkipped`: exactly `KRN0001-RED`, `LM0002`, `SJ0003-L`, in that order, with their titles.
    - `anInventoryListIsNotRecognised`: a workbook written in the test with one sheet `Single SKU` holding `Image URL`, `SKU Name`, `Title`, `SKU Type`, `On Hand`.
    - `aWorkbookMissingAColumnIsNotRecognised`: the sheet `SKU` without `SPU Number`. `singleSkus` throws `UnrecognisedExportException` whose message names `SPU Number`.
    - `aFileThatIsNotAWorkbookIsNotRecognised`: the bytes `hello` saved as `.xlsx`. `recognises` is false, and nothing escapes but `UnrecognisedExportException` from `singleSkus`.
  - `MerchantSkuListSamplesTest` (ENG-37): `everyRealMerchantSkuListIsReadWhole`. It runs only when `../samples/bigseller/excel/inventory/merchant-skul-full` exists (`assumeTrue`). Each `.xlsx` there is recognised and gives at least one row, with no blank code. It prints nothing from the files.
- [ ] **Step 3: Run them to see them fail.** `./mvnw test -Dtest='ExportTimeTest,MerchantSkuList*Test'`. Expected: compilation failure.
- [ ] **Step 4: Implement.** Add the dependency. `package-info.java` for `imports` holds `@ApplicationModule(allowedDependencies = {"catalogue"})` and names what it owns per ENG-10. `fastexcel-reader` 0.20.3 reads with `ReadableWorkbook` and `Sheet.openStream()`. Check its docs for how it reports a file that is not a workbook, and wrap that in `UnrecognisedExportException`.
- [ ] **Step 5: Run the tests to see them pass**, `MerchantSkuListSamplesTest` included with the local `samples/` present. Same command. Expected: PASS, and the samples test not skipped on this machine.
- [ ] **Step 6: Record the choice in ENG-6.** In `docs/spec/engineering.md`, ENG-6 becomes: "The Excel reader is fastexcel-reader, chosen in #84: it streams rows and has a small footprint. The PDF writer is chosen in the build ticket that first needs it. Neither may depend on Spring."
- [ ] **Step 7: Commit.** `git commit -m "Read the Single SKUs of a Merchant SKU list"`

### Task 3: The imports API contract

**Files:**
- Create: `backend/src/main/java/com/niskora/imports/ImportsController.java`
- Create: `backend/src/main/java/com/niskora/imports/ImportStatus.java`
- Create: `backend/src/main/java/com/niskora/imports/ImportResponse.java` (with nested records)
- Create: `backend/src/main/java/com/niskora/identity/ChangedByResolver.java`
- Modify: the `WebMvcConfigurer` in `identity` that registers resolvers, or create `identity/IdentityWebConfiguration.java`
- Modify: `backend/src/main/java/com/niskora/common/web/OpenApiConfiguration.java` (ignore `ChangedBy` as a request parameter, as `ExpectedVersion` is)
- Modify: `backend/src/main/java/com/niskora/common/ChangedBy.java` (Javadoc: also who uploaded an import)
- Test: `backend/src/test/java/com/niskora/identity/ChangedByResolverTest.java`
- Generated: `docs/api/openapi.yaml`, `frontend/src/lib/api/schema.d.ts`

**Interfaces:**
- Consumes: `DataSet` (Task 2), `ChangedBy` (`common`).
- Produces, in `ImportsController` (`/api/imports/imports`). Each body throws `UnsupportedOperationException` until Tasks 4 and 5:
  - `@PostMapping(consumes = MULTIPART_FORM_DATA) @WithoutIdempotencyKey("A repeated file is caught by its SHA-256 (FND-12, ENG-86).") ResponseEntity<ImportResponse> uploadImport(@RequestPart("file") MultipartFile file, ChangedBy uploadedBy)`: 202 with `Location: /api/imports/imports/{id}`. Documented answers: 202, 400, 401, 403, 413, 503.
  - `@GetMapping PagedList<ImportResponse> listImports(@RequestParam(defaultValue = "1") @Min(1) int page, @RequestParam(required = false) @Nullable List<ImportStatus> status, @RequestParam(required = false) @Nullable String sort)`. `sort` takes `uploadedAt`, newest first when left out. `status` may repeat (ENG-78).
  - `@GetMapping("/{id}") ImportResponse getImport(@PathVariable UUID id)`: 200 or 404.
  - `@GetMapping("/{id}/original") ResponseEntity<StreamingResponseBody> downloadOriginal(@PathVariable UUID id)`: 200 with the original as stored and `Content-Disposition: attachment`, or 404 with code `NOT_FOUND` or `ORIGINAL_NOT_KEPT`.
  - `public enum ImportStatus { PROCESSING, ACCEPTED, REJECTED, FAILED }`.
  - `record ImportResponse(UUID id, String fileName, @Nullable DataSet dataSet, ImportStatus status, Instant uploadedAt, Uploader uploadedBy, @Nullable Instant exportedAt, @Nullable Instant finishedAt, @Nullable ImportReport report)`, with `record Uploader(UUID id, String fullName)`. Every field is always present, an empty one as `null` (ENG-74).
  - `sealed interface ImportReport` as a discriminated union on `type` (ENG-75), with one variant `MerchantSkuListReport(int merchantSkusAdded)` and `type` `MERCHANT_SKU_LIST`. #88 adds its changed and retired counts.
  - `ChangedByResolver` in `identity` (package-private) resolves a controller parameter of type `ChangedBy` to the logged-in user's id and full name. So `imports` learns who uploaded without depending on `identity` (ENG-10).

- [ ] **Step 1: Write the failing test** `ChangedByResolverTest` (MockMvc with a real login, as `SessionTest` does), against a test-only controller in the test sources:
  - `aChangedByParameterIsTheLoggedInUser`: logged in as `rina` ("Rina Wulandari"), the controller receives `ChangedBy(rina's id, "Rina Wulandari")`.
- [ ] **Step 2: Run it to see it fail.** `./mvnw test -Dtest=ChangedByResolverTest`. Expected: FAIL.
- [ ] **Step 3: Implement the resolver and its registration.** Then write the controller, the enum and the response types with no behaviour. The Javadoc of each endpoint cites its rules (FND-11, FND-15, FE-79, PLT-22).
- [ ] **Step 4: Run it to see it pass.** Same command. Expected: PASS.
- [ ] **Step 5: Regenerate the contract.** Run `./mvnw test -Dtest=OpenApiDocumentTest` in `backend/`, then `pnpm api:generate` in `frontend/`. Check in `docs/api/openapi.yaml` that the upload is `multipart/form-data` with one binary `file` part and no `Idempotency-Key` header, that `ChangedBy` appears nowhere as a parameter, that `report` is a `oneOf` with a `type` discriminator, and that every nullable field is nullable.
- [ ] **Step 6: Commit.** `git commit -m "Write the imports API contract"`

### Task 4: Uploading stores the original first and answers 202

**Files:**
- Create: `backend/src/main/java/com/niskora/imports/Import.java` (entity), `ImportRepository.java`
- Create: `backend/src/main/java/com/niskora/imports/UploadService.java`
- Create: `backend/src/main/resources/db/migration/imports/V20261206_1000__create_imports.sql`
- Modify: `backend/src/main/java/com/niskora/imports/ImportsController.java`
- Modify: `backend/src/main/resources/application.yaml` (multipart limits)
- Modify: `backend/src/main/java/com/niskora/common/web/IdempotencyFilter.java`, `IdempotencyInterceptor.java`
- Modify: `backend/src/main/java/com/niskora/common/web/ProblemDetailsHandler.java` (413)
- Modify: `backend/src/test/java/com/niskora/common/InMemoryObjectStorage.java` (`clear()`, `refusePuts()`, `remove(ObjectKey)`)
- Test: `backend/src/test/java/com/niskora/imports/UploadApiTest.java`
- Test: `backend/src/test/java/com/niskora/common/web/IdempotencyTest.java` (one more test)
- Modify: `docs/spec/engineering.md` (ENG-81, ENG-85)

**Interfaces:**
- Consumes: `ObjectStorage`, `ObjectKey`, `StorageArea.DAILY_IMPORTS` (`common`); `ExportTime` (Task 2); the contract (Task 3).
- Produces:
  - Schema `imports`, table `imports`: `id uuid primary key`, `file_name text not null`, `content_type text not null`, `size_bytes bigint not null`, `sha256 char(64) not null`, `storage_key text not null`, `data_set text null`, `status text not null`, `attempts int not null default 0`, `uploaded_at timestamptz not null`, `uploaded_by_id uuid not null`, `uploaded_by_name text not null`, `exported_at timestamptz null`, `finished_at timestamptz null`, `merchant_skus_added int null`. Plus an index on `uploaded_at`, and a partial index on `status` where `status = 'PROCESSING'`. The uploader's name is copied at upload time, because `imports` cannot ask `identity`.
  - `@Service class UploadService` with `Import upload(String fileName, String contentType, long size, InputStream content, ChangedBy uploadedBy)`. It makes the id, streams the content to `ObjectKey(DAILY_IMPORTS, id.toString())` while taking its SHA-256 (a `DigestInputStream`), and only then saves the row as `PROCESSING`. When `put` throws, nothing is saved and the `ObjectStorageException` goes up. The key holds only the id, because real file names hold characters `ObjectKey` refuses, such as `(1)`.
  - Answers: an `ObjectStorageException` at upload is 503 with code `OBJECT_STORAGE_UNAVAILABLE`. A file over 200 MB is 413 with code `FILE_TOO_LARGE`. A request without a `file` part, or with an empty file, is 400 with code `FILE_REQUIRED`.
  - `InMemoryObjectStorage`: `public void clear()` empties it and ends `refusePuts`. `public void refusePuts()` makes every `put` throw `ObjectStorageException` until `clear()`. `public void remove(ObjectKey key)` stands in for the lifecycle rule.

- [ ] **Step 1: Write the failing tests** in `UploadApiTest` (`@SpringBootTest`, `@DatabaseTest`, `@Import(FakeObjectStorageConfiguration.class)`, MockMvc with a real login, `storage.clear()` in `@BeforeEach`; the worker is off in tests, see Task 5):
  - `anUploadIsAnsweredWith202AndAProcessingImport`: post the synthetic file. The answer is 202, with `Location` ending in the id. The body has `status` `PROCESSING`, `fileName` `Merchant_SKU20261116110200674.xlsx`, `exportedAt` `2026-11-16T04:02:00.674Z`, `uploadedBy.fullName` the logged-in user's, `uploadedAt` from the fixed test clock, and `dataSet`, `finishedAt` and `report` present as `null`.
  - `theOriginalIsStoredAsReceivedWithItsSha256`: the bytes under `imports/daily/<id>` equal the file's, and the row's `sha256` is the file's SHA-256 in lowercase hex.
  - `whenStoringFailsNothingIsRecorded`: after `refusePuts()`, the answer is 503 `OBJECT_STORAGE_UNAVAILABLE`, and the list is empty.
  - `aFileOver200MegabytesIsRefusedWith413`: the multipart limits are bound from configuration, so set `spring.servlet.multipart.max-file-size` low with `@TestPropertySource` in a class of its own (`UploadLimitApiTest`, ENG-95), post a file over it, and expect 413 `FILE_TOO_LARGE` with nothing stored. A second test, `theUploadLimitIs200Megabytes`, reads the bound `MultipartProperties` in the normal context and expects `200MB` for file and request.
  - `anUploadWithoutAFileIsRefusedWith400`.
  - `anUploadWithoutAnIdempotencyKeyIsAccepted`.
  - `theListShowsTheNewestImportFirst`: upload two. The list's first `data` entry is the second upload. `status=PROCESSING` returns both, and `status=ACCEPTED` returns none.
  - `anUnknownSortFieldIsRefusedWith400`: `sort=fileName`.
  - `anUnknownImportIs404`.
  - `theOriginalDownloadsAsUploaded`: `GET .../original` gives the same bytes, its content type, and `Content-Disposition` `attachment` with the file name.
  - `aFileNameWithSpacesQuotesAndNonAsciiLettersSurvivesTheDownload`: upload as `Daftar "SKU" Ö.xlsx`. The `Content-Disposition` carries it intact in `filename*` (RFC 6266, use Spring's `ContentDisposition` builder).
  - `anOriginalNoLongerKeptIs404WithItsOwnCode`: after `storage.remove(key)`, `GET .../original` is 404 `ORIGINAL_NOT_KEPT`, and `GET /{id}` is still 200.
  - `IdempotencyTest.aMultipartPostIsNotBufferedByTheIdempotencyFilter`: a multipart `POST` reaches its handler with its body unread by the filter. A multipart `POST` to a handler that is not `@WithoutIdempotencyKey` fails with 500, since every such endpoint must be exempt.
- [ ] **Step 2: Run them to see them fail.** `./mvnw test -Dtest='UploadApiTest,UploadLimitApiTest,IdempotencyTest'`. Expected: FAIL.
- [ ] **Step 3: Implement.** `application.yaml`: `spring.servlet.multipart.max-file-size: 200MB` and `max-request-size: 201MB`, with `file-size-threshold` 0 so the file goes to a temporary file. `IdempotencyFilter.shouldNotFilter` is also true for `multipart/form-data`, and the interceptor refuses such a request unless the handler is exempt. `ProblemDetailsHandler` maps `MaxUploadSizeExceededException` to 413. The download streams from `ObjectStorage.get`. Sorting goes through `Sorting.parse`, as `UsersController` does.
- [ ] **Step 4: Run them to see them pass.** Same command. Expected: PASS.
- [ ] **Step 5: Update the spec.** In `docs/spec/engineering.md`: ENG-81 gains the row `| 413 | an upload larger than 200 MB |` and the 503 row `| 503 | Object Storage could not take an upload's original |`. ENG-85 names the upload as the second exception: "Uploading an export is the other: its body is a multipart file that changes its framing on every send, and a repeated file is caught by its SHA-256 (FND-12)."
- [ ] **Step 6: Commit.** `git commit -m "Store an upload's original first and answer 202"`

### Task 5: The import runs in the background

**Files:**
- Create: `backend/src/main/java/com/niskora/imports/ImportProcessingService.java`
- Create: `backend/src/main/java/com/niskora/imports/ImportWorker.java`
- Modify: `backend/src/main/java/com/niskora/imports/Import.java`
- Modify: `backend/src/main/resources/application.yaml` (`niskora.imports.worker.enabled: true`), `backend/src/test/resources/config/application.yaml` (`false`)
- Test: `backend/src/test/java/com/niskora/imports/ImportProcessingServiceTest.java`
- Test: `backend/src/test/java/com/niskora/imports/MerchantSkuListImportJourneyTest.java`
- Modify: `GLOSSARY.md` (Import), `docs/spec/foundation.md` (FND-9)

**Interfaces:**
- Consumes: `MerchantSkuService.addSingleSkus`, `SingleSkuDetails`, `MerchantSkuCode` (Task 1); `MerchantSkuListReader` (Task 2); `Import` and its table (Task 4).
- Produces:
  - `@Service class ImportProcessingService` with `boolean processNext()`. It takes the oldest `PROCESSING` import, or returns `false` when there is none. Three steps:
    1. In a transaction of its own, it claims the row with `SELECT ... FOR UPDATE SKIP LOCKED` and adds 1 to `attempts`, then commits. When `attempts` was already `MAX_ATTEMPTS = 3`, it marks the row `FAILED` instead.
    2. Outside any transaction, it copies the original from Object Storage to a temporary file and checks `recognises`.
    3. In one transaction, it re-locks the row, calls `addSingleSkus`, and sets `dataSet`, `merchantSkusAdded`, `finishedAt` and `ACCEPTED` (FND-9).

    Any exception in steps 2 or 3 rolls back step 3, and a new transaction marks the import `FAILED` with `finishedAt`. The exception is logged with the import's id, not the file's content. That includes an unrecognised file, and a row with a blank code or title, until #89 turns them into a rejection.
  - `@Component class ImportWorker`, active only when `niskora.imports.worker.enabled` is true. It calls `processNext()` until it returns `false`, from `@Scheduled(fixedDelay = 1000)`. Scheduling is switched on in the same configuration. One thread only.
  - The temporary file is deleted in a `finally`.

- [ ] **Step 1: Write the failing use case tests** in `ImportProcessingServiceTest` (`@SpringBootTest`, `@DatabaseTest`, the fake Object Storage cleared per test, worker off; it uploads through `UploadService.upload` to set up):
  - `aMerchantSkuListIsAppliedAndAccepted`: after `processNext()`, the import is `ACCEPTED`, `dataSet` `MERCHANT_SKU_LIST`, `merchantSkusAdded` `3`, `finishedAt` the clock's time, and `MerchantSkuService.count()` is `3`. `BDL0001` is not in the catalogue.
  - `knownMerchantSkusAreNotCountedAsAdded`: with `LM0002` already added, the report says `2`.
  - `nothingToProcessReturnsFalse`.
  - `aListThatCannotBeAppliedEndsFailedAndChangesNothing`: a list whose rows hold `KRN0001-RED` twice (a second synthetic file, `Merchant_SKU-duplicate-code.xlsx`, listed in the README). The import is `FAILED`, and the catalogue is empty.
  - `anUnrecognisedFileEndsFailed`: the bytes `hello` uploaded as `notes.xlsx`. The import is `FAILED`, with `dataSet` `null`.
  - `anImportWhoseOriginalIsGoneEndsFailed`: `storage.remove(key)` before `processNext()`.
  - `anImportCutOffMidwayRunsAgain`: set the row's `attempts` to `1` directly, as a restart leaves it. `processNext()` accepts it, with `attempts` `2`.
  - `anImportTriedThreeTimesEndsFailedWithoutRunning`: `attempts` `3`. `processNext()` marks it `FAILED`, and the catalogue is empty.
- [ ] **Step 2: Write the failing application test** `MerchantSkuListImportJourneyTest` (ENG-33 layer 4: the whole backend over HTTP on a random port, a real login, the fake Object Storage, the worker on with `@TestPropertySource`):
  - `anUploadedMerchantSkuListIsImportedInTheBackgroundAndReported`: post the synthetic file and get 202. Poll `GET /{id}` every 200 ms, for at most 10 s (Awaitility; add `org.awaitility:awaitility` in test scope if Spring Boot's test starter lacks it), until it is not `PROCESSING`. Then it is `ACCEPTED` with `report` `{ "type": "MERCHANT_SKU_LIST", "merchantSkusAdded": 3 }`, and the original downloads byte for byte.
- [ ] **Step 3: Run them to see them fail.** `./mvnw test -Dtest='ImportProcessingServiceTest,MerchantSkuListImportJourneyTest'`. Expected: FAIL.
- [ ] **Step 4: Implement `ImportProcessingService` and `ImportWorker`.** Use `TransactionTemplate` for the three transactions, so the boundaries are visible in the code. Map `ACCEPTED` imports to the report variant in `ImportResponse`.
- [ ] **Step 5: Run them, and the whole backend gate, to see them pass.** `./mvnw verify`. Expected: BUILD SUCCESS, with `docs/modules/` and `docs/api/openapi.yaml` unchanged or committed.
- [ ] **Step 6: Name the failed import.** In `GLOSSARY.md`, Import becomes: "One upload of one export, accepted or rejected as a whole, with a report of what it changed. An import that niskora could not process for a reason of its own, not the file's, is failed, and the same file can be uploaded again." Add "failed" to FND-9: "An import that cannot be processed for a technical reason is failed. Nothing changes, and it is tried at most three times."
- [ ] **Step 7: Commit.** `git commit -m "Import an uploaded Merchant SKU list in the background"`

### Task 6: The Imports screen

**Files:**
- Create: `frontend/src/features/imports/index.ts`
- Create: `frontend/src/features/imports/imports.ts` (types, queries, the upload)
- Create: `frontend/src/features/imports/ImportsScreen.tsx`, `UploadDropZone.tsx`, `ImportsRunning.tsx`, `ImportStatusBadge.tsx`
- Test: `frontend/src/features/imports/ImportsScreen.test.tsx`, `UploadDropZone.test.tsx`, `ImportsRunning.test.tsx`
- Modify: `frontend/src/routes/_shell/imports.tsx` (replaces the placeholder), `frontend/src/app/navigation.ts`, `frontend/src/app/Sidebar.tsx`, `frontend/src/lib/i18n/en/imports.ts`, `frontend/src/lib/i18n/en/common.ts` (`nav.screens.imports`)
- Modify: `frontend/src/app/PlaceholderScreen.tsx` and its translations, if `imports` was its last user

**Interfaces:**
- Consumes: the generated `components["schemas"]["ImportResponse"]` and the paths of Task 3.
- Produces (exported from `features/imports/index.ts`):
  - `type ImportId = Id<"Import">` and `type Import`, the response with its branded id (FE-44).
  - `importsQuery({ page })`, key `["imports", "imports", { page }]`, sorted `-uploadedAt`. While any listed import is `PROCESSING` it refetches every 2,000 ms (FE-76).
  - `runningImportsQuery`, key `["imports", "imports", "running"]`: `status=PROCESSING`. It refetches every 2,000 ms while one runs, and every 60,000 ms otherwise.
  - `allImportsKey = ["imports", "imports"]`, invalidated after an upload.
  - `uploadImport(file: File, onProgress: (fraction: number) => void): Promise<Import>`. It uses an `XMLHttpRequest`, because `fetch` reports no upload progress. It posts `FormData` with the part `file` to `/api/imports/imports`, sends the CSRF header as `client.ts` does, and rejects with the same problem type `dataOf` gives, so `ActionFailed` shows it (FE-55). Export the CSRF cookie reader from `client.ts` rather than copying it.
  - `ImportsScreen` (FE-12, this ticket's part): page header, then the drop zone, then the list.
  - `ImportsRunning`: shown in the sidebar under Imports while `runningImportsQuery` holds an import (FE-6). It has a spinning icon and the text "Importing", so the state is never colour alone (FE-58).
- The drop zone (FE-76): one area that takes a dropped file and has a "Choose file" button for an `<input type="file" accept=".xlsx">`. Only the first file is taken; several at once comes in #89. While uploading it shows a `progressbar` with the percentage and disables itself (FE-54). After the 202 it shows a toast, "Uploaded <file name>", and invalidates `allImportsKey`. A failure shows as an alert just above the drop zone's button until the next try (FE-55), translated from the problem's code: `OBJECT_STORAGE_UNAVAILABLE`, `FILE_TOO_LARGE`, `FILE_REQUIRED`, plus the generic one.
- The list (FE-12, this ticket's columns): when (`uploadedAt`, formatted with `lib/format`), file (a link to the Import report), data set (translated, "Detecting" while `null` and processing), status (`ImportStatusBadge`, translated with an icon for each of the four), what changed ("3 Merchant SKUs added", or a dash), and who uploaded it. It has a skeleton while loading (FE-51), an empty state that points at the drop zone (FE-52), and a failed load with retry (FE-53). The range column comes with the order import.
- The sidebar: `{ screen: "imports", to: "/imports", icon: FileUp }` after Home in the `daily` group (FE-2), with `ImportsRunning` beside its link.

- [ ] **Step 1: Write the failing screen tests** (Vitest, Testing Library, MSW, axe as the other screen tests do):
  - `ImportsScreen.test.tsx`:
    - `lists imports with when, file, data set, status, what changed and who` (one `ACCEPTED`, one `PROCESSING`).
    - `checks again every 2 seconds while an import is processing`: with fake timers, the second answer turns `PROCESSING` into `ACCEPTED`, and the row shows "Accepted" after 2 s.
    - `says what is missing and points at the drop zone when there are no imports`.
    - `shows the translated problem with a retry when the list fails to load`.
    - `has no axe violations`.
  - `UploadDropZone.test.tsx`:
    - `uploads a chosen file, shows progress, then a toast and the new row`: the MSW handler holds its answer until released, and a `progressbar` is shown meanwhile.
    - `uploads a dropped file`.
    - `shows a failed upload as an alert above the button until the next try` (503 `OBJECT_STORAGE_UNAVAILABLE`).
  - `ImportsRunning.test.tsx`: `shows Importing while an import runs and nothing once its report is ready`.
- [ ] **Step 2: Run them to see them fail.** `pnpm test src/features/imports` in `frontend/`. Expected: FAIL.
- [ ] **Step 3: Implement** the feature, the route (Imports replaces the placeholder) and the sidebar entry. Follow `docs/design.md` and the existing `UsersScreen` for the table, states and header. MSW in Node intercepts `XMLHttpRequest` too; check its docs if progress events do not fire, and test the progress bar's presence, not its value.
- [ ] **Step 4: Run them to see them pass, then the frontend gate.** `pnpm check`. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Add the Imports screen with its drop zone and list"`

### Task 7: The Import report

**Files:**
- Create: `frontend/src/features/imports/ImportReportScreen.tsx`
- Modify: `frontend/src/features/imports/imports.ts` (`importQuery`), `index.ts`, `frontend/src/lib/i18n/en/imports.ts`
- Create: `frontend/src/routes/_shell/imports_.$importId.tsx`, or the route layout TanStack Router's docs give for a detail page that is not nested in its list's component
- Test: `frontend/src/features/imports/ImportReportScreen.test.tsx`

**Interfaces:**
- Consumes: `Import`, `ImportId`, `ImportStatusBadge` (Task 6).
- Produces: `importQuery(id: ImportId)`, key `["imports", "imports", id]`, refetching every 2,000 ms while `PROCESSING` (FE-76). `ImportReportScreen({ id })`.
- The report (FE-13, FND-78, FND-81, this ticket's part), as a description list:
  - the file;
  - the data set;
  - who uploaded it and when;
  - the status;
  - the export time, or "None in the file name";
  - when it finished;
  - "Merchant SKUs added" with its number;
  - a plain link, "Download the original", to `/api/imports/imports/{id}/original` (FE-79).

  A `FAILED` import says "niskora could not process this file. Upload it again, and if it fails again, tell whoever runs niskora." A `PROCESSING` import says it is being imported. A way back to Imports sits above the title (FE-7).

- [ ] **Step 1: Write the failing tests:**
  - `shows the file, data set, who and when, the export time and the Merchant SKUs added`.
  - `says when the file name held no export time`.
  - `links to the original as a plain download`: an `<a>` with that `href`.
  - `checks again every 2 seconds until the report is ready`.
  - `explains a failed import`.
  - `leads back to Imports`.
  - `shows a skeleton while loading and a retry when loading fails`.
  - `has no axe violations`.
- [ ] **Step 2: Run them to see them fail.** `pnpm test src/features/imports/ImportReportScreen`. Expected: FAIL.
- [ ] **Step 3: Implement** the screen and the route.
- [ ] **Step 4: Run the frontend gate.** `pnpm check`. Expected: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Add the Import report"`

### Task 8: The journey, the browser check and the screenshots

**Files:**
- Create: `frontend/e2e/imports.spec.ts`
- Screenshots: saved outside the repository, for the pull request (ENG-40)

**Interfaces:**
- Consumes: the whole stack (`docker compose up`, which loads `compose.override.yaml` with RustFS, as CI does), and the synthetic file `backend/src/test/resources/exports/Merchant_SKU20261116110200674.xlsx`.

- [ ] **Step 1: Write the journey** `import a Merchant SKU list and read its report`:
  1. Log in. Home's empty state action leads to Imports.
  2. The sidebar lists Imports under Daily.
  3. Choose the synthetic file with `setInputFiles` on the drop zone's input.
  4. The new row shows Processing, the sidebar shows Importing, and then the row shows Accepted. Wait with the 15 s `expect` timeout, never a fixed sleep.
  5. Open the report. It shows `Merchant_SKU20261116110200674.xlsx`, the data set, the export time, and a "Merchant SKUs added" row. The exact count depends on what the stack already holds, and Task 5's application test pins it.
  6. Download the original through the link, and check its size equals the file's.
  7. No axe violations on Imports and on the report.
- [ ] **Step 2: Run it against the local stack.** `docker compose up --build --wait` at the root, make the journey account as `.github/workflows/ci.yml` does, then `pnpm e2e` in `frontend/`. Expected: every journey passes.
- [ ] **Step 3: Check the screens in a real browser with `chrome-devtools-axi`** at 1280 × 800: Home's empty state, Imports empty, Imports while uploading (a progress bar), Imports with a processing row and the sidebar's Importing, Imports with an accepted row, the Import report accepted, a failed one (stop RustFS with `docker compose stop rustfs`, upload, and the drop zone's alert), and Imports at 1024 px. Be picky: fix anything that looks off before taking the screenshots. Save one screenshot per state outside the repository and list their paths for the pull request.
- [ ] **Step 4: Import a real export on the local stack.** Upload `samples/bigseller/excel/inventory/merchant-skul-full/Merchant_SKU20261113101239344(3).xlsx` through the drop zone and confirm it ends Accepted with its export time read. Every CI test reads a file written by fastexcel itself, so this is the one check that BigSeller's own files go through end to end. Take no screenshot of it, and copy no code, title or count from it into the pull request: it is real business data. Then `docker compose down -v` so the stack holds no real data.
- [ ] **Step 5: Run both gates.** `./mvnw verify` in `backend/` and `pnpm check` in `frontend/`. Expected: both green, with no generated file left changed.
- [ ] **Step 6: Commit.** `git commit -m "Add the journey that imports a Merchant SKU list"`
