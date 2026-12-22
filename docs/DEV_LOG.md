# Dev Log

## Session 1 — Phase 0 (setup, complete)

Decisions:

- Backend: stay on Spring Boot 4.2.1 (already scaffolded). Set Java target to 21 and added `spring-boot-starter-web` so controllers are reachable.
- LLM provider: DeepSeek (OpenAI-compatible Chat Completions API), called with `java.net.http.HttpClient` + Jackson 3 (no new dependency). Model default: `deepseek-flash`.
- Creative extra: A — smart prioritisation was defaulted earlier; confirm before Phase 3.
- Storage: JSON file (`data/notes.json`, gitignored).
- Secrets: local `application.properties` is used for the DeepSeek key and is gitignored/untracked (no `.env`).

Working state:

- Phase 0 complete. The project package was renamed from `com.mini.ai` to `com.innoverse.organiser` during Phase 1.

## Session 1 — Phase 1 (note parser)

**Provider change (2026-12-22):**

- Switched from Gemini to DeepSeek because the Gemini API was not working
  in my environment.
- DeepSeek is OpenAI-compatible and supports JSON mode via
  response_format={"type":"json_object"} (json_object only, not
  json_schema — schema enforcement stays in NoteService).
- Model: deepseek-flash. Legacy aliases deepseek-chat / deepseek-reasoner
  are deprecated/retired as of July 2026.
- Trade-off: DeepSeek requires a small paid balance; Gemini's free tier
  was the original reason for choosing it. The abstraction in LlmClient
  means switching providers is a one-file change.
- AI failure observed: (capture the first bad JSON or hallucinated date
  from DeepSeek here when you test the samples)

Added:

- `POST /notes` -> `NoteController` -> `NoteService` -> `LlmClient` / `PromptTemplates`, with JSON persistence via `NoteStore` (`data/notes.json`, gitignored).
- `PromptTemplates` holds the system prompt and strict retry instruction.
- `NoteService` validates LLM output: retries once on invalid JSON, then fails gracefully; drops invented owners and due dates; normalises priority; stores the raw note even when the LLM call fails.
- 3 invented messy samples in `samples/` (no real notes were available yet; replace with real ones if possible).
- Tests: `NoteServiceTest` (validation, retry, failure storage), `LlmClientTest` (request shape, response parsing), plus an optional live DeepSeek hello test.

AI failure observed — Jackson 3 boolean record field:

- I wrote `ActionItem.done` as a primitive `boolean`. Jackson 3 in Spring Boot 4 refused to deserialize the LLM JSON when `done` was absent (`FAIL_ON_NULL_FOR_PRIMITIVES`), so every LLM extraction failed on the first parse and triggered a retry.
- Fix: made `done` a `Boolean` and defaulted it to `false` in the record constructor. Unit tests caught this before any live call.

Open items:

- Put the DeepSeek key in local `src/main/resources/application.properties` (`deepseek.api.key=...`, file is gitignored), then run `./mvnw test -Dtest=LlmClientTest`.
- Run the 3 samples through `POST /notes` with the key set (`./mvnw test -Peval`) and record the real extraction results in this log.
- Create the first commit (repo structure was renamed from `com.mini.ai` to `com.innoverse.organiser`).


## Phase 2 — Organiser (2026-12-22)

**What changed:** GET /actions (5 filters) and PATCH /actions/{id} to
toggle done. Added GET /notes and GET /notes/{id} for debugging and the
upcoming frontend.

**Decisions made:**
- Filter vocabulary: all / pending / due / overdue / done.
  - pending = not done
  - due = not done AND has dueDate
  - overdue = due AND dueDate < today
  - done = done
- PATCH body uses Boolean (boxed) so "field omitted" ≠ "field false".
  Request with no `done` is rejected with 400 rather than silently
  no-op'd — a client bug should be loud.
- No sorting in Phase 2. Deliberate — leaves room for creative extra A
  (smart prioritisation) to be a real addition in Phase 3, not a
  refactor.
- Store kept in a JSON file; no concurrency library. Synchronized
  methods are enough for a single-user dev app.
- `overdue` computed at request time, not stored — avoids stale state
  when the clock moves past a due date.
- `ActionItem` is an immutable record, so `NoteStore.updateActionDone`
  replaces the item with a new record and writes JSON. This replaces the
  pasted `findAction` + `persistAll` mutation approach; `findAction` is
  still available for reads.

**Verification (2026-12-22):** `./mvnw clean test` -> 19 tests, 0 failures,
2 skipped (live DeepSeek tests need the key). Manual curl checks covered all
5 filters, 400 on a bad filter, 404 on unknown action/note, 400 on missing
`done`, and confirmed a marked-done action survived an app restart.

**AI failures observed:** (none new this phase — validator in Phase 1
already handles the date hallucination case)

**Open questions:**
- Creative extra still undecided. A = smart prioritisation (trivial,
  uses existing priority field), B = project grouping (needs a new
  `project` field + a migration for existing notes), C = ask my notes
  (needs an LLM call over stored notes), D = something else.
  MUST decide before Phase 3.

## Phase 3a + Provenance (2026-12-22)

**What changed:**
- Every `ActionItem` now carries `taskEvidence`, `ownerEvidence`, `dueDateEvidence`, and `sourceNoteId`.
- Task evidence is mandatory: an item is dropped if its task quote cannot be verified in the source note.
- Owner and due-date fields are kept only when both the value AND its evidence quote are grounded in the source text.
- `PromptTemplates` now asks for an exact quote per field and explicitly forbids converting relative dates ("tomorrow", "next Monday") into ISO dates.
- `NoteResponse` now includes a `warnings` array explaining which fields were dropped.

**Decisions made:**
- Evidence verification is the trust layer: the LLM can hallucinate a field, but it cannot simultaneously produce a quote that appears in the source and supports that value.
- `quoteInSource` normalises whitespace and case so minor LLM formatting differences do not cause false rejections.
- Relative dates are rejected at the prompt level AND at the validator level. Any date that survives must explicitly appear in the note.
- Smart sort: overdue > due today > due within 7 days > high priority > medium priority > low priority; done items are excluded.
- `view=focus` = pending items that are overdue, due today, or high priority. It is deliberately narrow.
- `ActionItem` fields remain camelCase in REST (matching the pasted Phase 3 API shape) while the LLM prompt/schema uses snake_case.

**Verification (2026-12-22):** `./mvnw clean test` -> 25 tests, 0 failures, 2 skipped (live DeepSeek tests need the key). Manual curl checks confirmed evidence fields survive `PATCH`, `?sort=smart` ordering, `?view=focus`, and focus overriding sort.

**AI failure / limitation observed:** Live sample runs have not been executed because `deepseek.api.key` in the local ignored `application.properties` is still the environment placeholder. No warning counts yet; run `./mvnw test -Peval` after adding the key and fill the taxonomy below.

**Open questions / next:**
- Add B (project grouping) and C (ask my notes), or move on to the eval harness + Phase 4 frontend?
- Capture warning counts from the 3 samples after live run:
  - evidence quotes paraphrased -> item/field dropped: ___
  - relative dates dropped: ___
  - pure hallucinated date passing both checks: ___


## Move 2 — Eval harness (2026-12-22)

**What changed:** added two test layers.
- `NoteServiceValidationTest`: 7 deterministic mocked-`LlmClient` tests covering valid pass,
  hallucinated due date, hallucinated owner, unverifiable task evidence, malformed JSON with one
  retry, double failure storage, and priority normalisation. Runs on every `./mvnw test`.
- `EvalLiveTest`: opt-in live scoreboard against the 3 samples with golden expectations in
  `src/test/resources/golden/`. Tagged `eval`; run with `./mvnw test -Peval`. Writes
  `target/eval-report.txt`.
- `GoldenFilesTest`: non-LLM sanity check that golden JSON parses and references existing samples.
- `pom.xml`: Surefire excludes the `eval` tag by default; the `eval` profile clears the exclusion.
- `NoteStore` storage path is configurable through `organiser.storage.path`; live eval uses
  `target/eval-notes.json` so it never touches `data/notes.json`.
- Removed the older `SampleNotesLiveTest` because `EvalLiveTest` now covers the live sample run.

**Decisions made:**
- Fuzzy task matching (exact, substring, or >=2 shared content tokens) is documented; exact
  comparison is too brittle for LLM rephrasing. Owner/date/priority checks remain exact.
- Golden thresholds are per-sample: 75% structured, 60% voice transcript, 75% mixed.
- Golden fields are optional per item (omitting a field means "do not assert it").
- Relative dates are left out of golden expectations because the prompt forbids converting them.
- Live eval is a scoreboard, not a build gate; it is opt-in so normal tests stay fast and free.
- Key configuration follows the project decision: local ignored `application.properties` rather
  than `.env`. `EvalLiveTest` checks the configured property and skips when it is blank/placeholder.

**Verification:** `./mvnw test` -> deterministic suite passes with no live LLM calls.
`./mvnw test -Peval` -> eval profile enables tagged tests; both live tests skip when no key is set.

**Open items:**
- Add the real key to local `application.properties`, run `./mvnw test -Peval` twice, paste both
  reports below, and record variance.
- Adjust golden expectations only if the first real report shows a clear mismatch, and document
  the change.
