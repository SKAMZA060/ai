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
- Run the 3 samples through `POST /notes` with the key set (`./mvnw test -Dtest=SampleNotesLiveTest`) and record the real extraction results in this log.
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