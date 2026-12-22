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


**Live eval — run 1 (2026-12-22):**
```
Sample: notes_01_standup.txt
  Expected actions: 5 | Matched: 5 | Rate: 100% (min 75%)
  Owner:    4/4
  Due date: 1/1
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

Sample: notes_02_voice_transcript.txt
  Expected actions: 5 | Matched: 4 | Rate: 80% (min 60%)
  Owner:    0/2
  Due date: 0/0
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

Sample: notes_03_mixed_dates.txt
  Expected actions: 4 | Matched: 4 | Rate: 100% (min 75%)
  Owner:    3/3
  Due date: 1/1
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

=== Summary ===
Samples passed: 3/3
```

**Live eval — run 2 (2026-12-22):**
```
Sample: notes_01_standup.txt
  Expected actions: 5 | Matched: 4 | Rate: 80% (min 75%)
  Owner:    3/3
  Due date: 1/1
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

Sample: notes_02_voice_transcript.txt
  Expected actions: 5 | Matched: 4 | Rate: 80% (min 60%)
  Owner:    0/2
  Due date: 0/0
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

Sample: notes_03_mixed_dates.txt
  Expected actions: 4 | Matched: 4 | Rate: 100% (min 75%)
  Owner:    3/3
  Due date: 1/1
  Priority: 1/1
  Validator warnings: 0
  Status: PASS

=== Summary ===
Samples passed: 3/3
```

**Variance between runs:** sample 1 varied between 5/5 and 4/5 matched (owner 4/4 vs 3/3);
samples 2 and 3 were stable. Sample 2 owners were 0/2 in both runs — the voice transcript's
speaker labels are not being chosen as owners, which is useful evidence for the README's
"what I would improve" section. No validator warnings were produced in either run.

## Phase 4 — Frontend (2026-12-22)

**What changed:** single-page HTML/CSS/JS frontend served from Spring
Boot static resources. Two panels: paste notes + actions. Evidence
panel appears when you click an action item and highlights the verified
quote in the source note.

**Decisions made:**
- No framework (no React, no build step). ~200 lines of vanilla JS.
  Rationale: matches the 6–8h budget; a reader can understand the whole
  file in minutes; no dependency surface.
- Warnings are rendered loudly in amber. If the validator dropped a
  hallucinated date, the user sees the reason. This is the visible face
  of the provenance work in Phase 3a.
- Evidence highlighting is done in the browser after fetching the note,
  not server-side. Keeps the API contract simple: the frontend fetches
  the raw note + the evidence string, does the highlight with a simple
  substring replace. No markdown/HTML sanitisation needed since we
  escape the source first.
- Two-column layout because the whole workflow is one loop: paste →
  see result → see actions update. Hiding either half behind a tab
  would break the flow.
- Focus view is one filter option (not a separate page). Cheap, and
  it's the feature users actually want.

**UI features:**
- Paste notes → POST /notes → summary + action items + warning count
- Actions list: all/pending/due/overdue/done/focus + smart sort toggle
- Checkbox to mark done (PATCH /actions/{id})
- Click action row → evidence panel with source note + highlighted quote
- Click same row → toggles panel off

**Not built (deliberate):**
- Mobile-first responsive: basic responsive breakpoint at 1000px, no
  further polish. Out of scope for the brief.
- Editing tasks in-place: PATCH currently only accepts `done`. Could
  add `task`/`owner`/`dueDate` editing later. Not needed to demonstrate
  the pipeline.
- Notes list page: GET /notes exists (Phase 2) but no UI. Would be a
  "what I'd improve" item.

**Implementation note:** the frontend uses the backend's actual JSON contract:
`action_items`, `due_date`, and `raw_text` are snake_case, while provenance fields
(`taskEvidence`, `ownerEvidence`, `dueDateEvidence`, `sourceNoteId`) are camelCase.
The action map keeps evidence available across filters, and every quote is escaped
before being wrapped in `<mark>`.

**Verification (2026-12-22):** served at `http://localhost:8080/` (HTTP 200); browser-tested
paste → Process → action list → checkbox done → filter change → click action → evidence panel
with source note and yellow highlights. Seeded test storage was removed afterwards.


**Configuration update (2026-12-22):** Fly.io deployment uses environment variables, not
files. `LlmClient` now reads `DEEPSEEK_API_KEY` and `DEEPSEEK_MODEL` first (standard
uppercase underscore names for `fly secrets set`) and falls back to the local gitignored
`deepseek.api.key` / `deepseek.model` properties. Local development still works unchanged;
production can set `fly secrets set DEEPSEEK_API_KEY=... DEEPSEEK_MODEL=deepseek-flash`.

## Deployment — Fly.io (2026-12-22)

**First launch failure:** deployment `2529848` failed during launch planning with
`Could not find a Dockerfile, nor detect a runtime or framework from source code`.
The repository had a Maven `pom.xml` but no Dockerfile and no `fly.toml`, so Fly.io's
planner could not select a builder.

**Fix:**
- Added a multi-stage `Dockerfile`: `maven:3.9-eclipse-temurin-21` builds the JAR, then
  `eclipse-temurin:21-jre` runs it as a non-root user.
- Added `fly.toml` for app `22122026` in region `fra`, forwarding HTTP to port `8080`.
- Added `.dockerignore` so `target/`, `data/`, `.env`, and local `application.properties`
  never enter the image.
- DeepSeek configuration is provided on Fly.io through `DEEPSEEK_API_KEY` and optionally
  `DEEPSEEK_MODEL`.

**UI redesign (2026-12-22):** replaced the dark utility-style page with a light,
Innoverse-inspired interface: gradient brand mark, soft lavender/teal ambient
background, airy glass panels, gradient primary actions, pill filters, custom
checkbox, styled action cards, evidence drawer, toast feedback and responsive
layout. Kept the same API contract and all existing behavior. During browser
testing I also fixed nested `<mark>` tags in evidence highlighting by matching
unique quotes in one longest-first regex pass.

**Phase 4 usability update (2026-12-22):** added a `DELETE /actions/completed` endpoint
and `Clear done` UI action, transcript file upload/drag-and-drop for `.txt`/`.srt`/`.vtt`
files, Ctrl/⌘+Enter extraction, auto-clear of the note box after a successful extraction,
a non-resizable textarea, and removed the external model name from the UI. Added README
with screenshots under `docs/images/`.

**Persistence + audio update (2026-12-22):**
- `NoteStore` now performs atomic temp-file + move writes and resolves storage from
  `ORGANISER_STORAGE_PATH` first (`organiser.storage.path` fallback).
- Fly config now mounts volume `organiser_data` at `/app/data` and sets
  `ORGANISER_STORAGE_PATH=/app/data/notes.json`. `docker-entrypoint.sh` fixes the mounted
  volume permissions and then drops to the app user. Create the volume with
  `fly volumes create organiser_data --region fra --size 1 -a 22122026` before deploy.
- Added OpenAI audio transcription at `POST /transcribe` using
  `/v1/audio/transcriptions` (default model `gpt-transcribe`, configurable with
  `OPENAI_TRANSCRIPTION_MODEL`). DeepSeek remains the text-extraction model.
- The UI accepts audio files and text transcripts by upload or drag-and-drop. Audio is
  transcribed first, placed in the note box for review, then extracted normally.
- Added deterministic tests for the OpenAI multipart request/response contract; full test
  suite is now 38 tests.
