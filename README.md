# AI Organiser

**Repository:** [github.com/SKAMZA060/ai](https://github.com/SKAMZA060/ai)

AI Organiser turns messy meeting notes and voice-note transcripts into a short summary and a
verified list of action items. It keeps those action items in one persistent board so you can
see what is pending, due, overdue, done, or most important today.

Live URL to avoid manual Setup:  https://22122026.fly.dev
 
![AI Organiser landing page](docs/images/landing.png)

## What it is

Paste a messy note (or upload/drop a `.txt`, `.srt`, or `.vtt` transcript). The app sends it to
DeepSeek, gets back a summary and structured action items, and checks every extracted field
against the source text before saving it. The board supports filters, smart prioritisation,
marking items done, clearing completed items, and a **View source** evidence drawer that
highlights the exact quote the model cited.

Working screenshots:

![Workspace after extracting a note](docs/images/workspace.png)

![Evidence drawer highlighting a verified quote](docs/images/evidence.png)

## How to run it

### Requirements

- Java 21+
- Internet access for the DeepSeek API call
- A DeepSeek API key

### Local run (verified)

```bash
git clone https://github.com/SKAMZA060/ai.git
cd ai
export DEEPSEEK_API_KEY="your-key-here"
./mvnw spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080).

For local development the key can alternatively live in the gitignored
`src/main/resources/application.properties`:

```properties
deepseek.api.key=your-key-here
deepseek.model=deepseek-flash
```

The app checks `DEEPSEEK_API_KEY` / `DEEPSEEK_MODEL` first and falls back to those local
properties. Runtime notes are stored in `data/notes.json` (gitignored).

### Tests

```bash
./mvnw test          # deterministic tests, no API key needed
./mvnw test -Peval   # optional live eval against the three samples (needs DEEPSEEK_API_KEY)
```

The live eval writes a scoreboard to `target/eval-report.txt`. It is deliberately opt-in because
real model output is non-deterministic and costs a small amount per run.

### Fly.io deployment

A `Dockerfile`, `.dockerignore`, and `fly.toml` are included for app `22122026` (region `fra`,
port `8080`):

```bash
fly secrets set DEEPSEEK_API_KEY="your-key-here" -a 22122026
fly secrets set DEEPSEEK_MODEL="deepseek-flash" -a 22122026
fly deploy -a 22122026
```

The Fly.io machine filesystem is ephemeral unless a volume is mounted; see
[What I would improve with more time](#what-i-would-improve-with-more-time).

## What it does

- **Summarise notes:** `POST /notes` returns a short summary plus action items with task,
  owner, due date, and priority where the text provides them.
- **Keep organised:** `GET /actions` returns actions across all notes, with
  `filter=all|pending|due|overdue|done` and `view=focus`.
- **Smart prioritisation (creative extra):** `sort=smart` ranks overdue → due today → due
  within 7 days → high/medium/low priority. `view=focus` narrows the board to overdue,
  due-today, and high-priority items.
- **Mark done and clear completed:** `PATCH /actions/{id}` toggles `done`;
  `DELETE /actions/completed` removes completed actions across all notes.
- **Evidence provenance:** every item stores the exact source quote for its task, owner, and
  due date. Items without verifiable task evidence are dropped; unverifiable owners/dates are
  nulled and reported as warnings.
- **Transcript upload:** the UI can load text transcript files (`.txt`, `.md`, `.srt`, `.vtt`,
  `.csv`, `.log`) by button or drag-and-drop, then extracts and clears the box automatically.

## API endpoints

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/notes` | Extract summary + action items from note text |
| `GET` | `/notes` | Slim list of stored notes |
| `GET` | `/notes/{id}` | Full stored note, including raw text |
| `GET` | `/actions` | List actions; supports `filter`, `sort=smart`, `view=focus` |
| `PATCH` | `/actions/{id}` | Set `done` true or false |
| `DELETE` | `/actions/completed` | Remove all completed actions |

All errors are JSON objects with an `error` field.

## Decisions I made and why

- **Java 21 + Spring Boot 4.2.1.** Java is my strongest language and the role is Java-focused.
  Spring Boot gives a real HTTP server, static file serving for the frontend, and dependency
  injection without a separate build step.
- **DeepSeek `deepseek-flash` via the OpenAI-compatible Chat Completions API.** I call it with
  `java.net.http.HttpClient` and Jackson 3, so there is no extra SDK dependency to explain. JSON
  mode (`response_format: {"type": "json_object"}`) improves structured output; schema
  enforcement and validation still stay in my Java code.
- **JSON file storage (`data/notes.json`).** The app is single-user and the dataset is tiny.
  A JSON file is inspectable, requires no setup, and makes persistence work immediately. The
  trade-off is no multi-instance concurrency, and on Fly.io the file is ephemeral without a
  mounted volume.
- **Evidence-first validation.** For each field I store a source quote and require the value and
  quote to appear in the note. This is a deliberate trust layer: the model can hallucinate a
  date, but it cannot easily also produce a quote that is genuinely in the source. Relative
  dates such as “tomorrow” are rejected rather than converted to invented ISO dates.
- **Deterministic smart prioritisation instead of ML ranking.** Overdue beats due-today beats
  due-soon beats priority. The rules are small and testable, which is better for a 6–8 hour
  project and easy to explain in an interview.
- **No frontend framework.** One HTML/CSS/JS file served by Spring Boot keeps one deployable and
  one URL. There is no npm build step and the whole UI can be read quickly.
- **Secrets stay out of Git.** `.env` and `src/main/resources/application.properties` are
  gitignored. Production uses `DEEPSEEK_API_KEY` and optional `DEEPSEEK_MODEL` environment
  variables.

## How I used AI to build it

I used an AI coding assistant in VS Code throughout the project, and kept the architecture,
prompt schema, validation rules, and final decisions under my own control.

- **Where AI helped most:** scaffolding the Spring Boot package structure, drafting the first
  version of the extraction prompt, generating repetitive model/controller/test code, and
  debugging build and JSON issues. It was also useful for iterating on the UI quickly.
- **Where I had to verify it:** API details (the exact DeepSeek request/response fields), the
  JSON deserialization behaviour of Jackson 3 in Spring Boot 4, and the evidence-matching logic.
  I checked responses, wrote deterministic tests with mocked LLM output, and ran the live eval
  against the three samples.
- **What I kept ownership of:** the pipeline design (`NoteService` → `LlmClient` →
  `NoteStore`), the validation strategy (evidence quotes, dropping unverified fields, retrying
  once), the error contracts, and the decision to keep the app small.

## One place the AI got it wrong and what I did about it

I asked the assistant to model an action item as a Java record and it wrote the `done` field as
a primitive `boolean`. That looked reasonable, but the LLM response does not include `done`, so
Jackson 3 in Spring Boot 4 refused to deserialize it with a
`MismatchedInputException: Cannot map null into type boolean`. Every extraction therefore failed
on the first parse and triggered the retry path.

I caught it with the unit tests before relying on a live call. I changed `ActionItem.done` to
the boxed `Boolean` and defaulted `null` to `false` in the compact constructor. That made the
model output tolerant of a missing flag while still letting the API return a consistent
`done` value.

A second, smaller UI bug found during browser testing: evidence highlighting could create
nested `<mark>` tags when one quote contained another. I changed the highlighter to match unique
quotes in one longest-first regex pass, and added a check in the browser that nested marks are
zero.

## What I would improve with more time

1. **Real audio transcription.** The app accepts text transcripts (`.txt`, `.srt`, `.vtt`), but
   not raw audio files. Adding Whisper or another speech-to-text model would cover voice notes
   directly.
2. **Durable, concurrent storage.** Replace the JSON file with SQLite/Postgres and mount a
   Fly.io volume so action state survives machine replacement and multiple users. The current
   file is deliberately simple for a single-user demo.
3. **Smarter evidence matching.** The current validator compares normalised substrings. A
   semantic/embedding or fuzzy-edit-distance check could keep legitimate paraphrases while still
   catching invented dates and names.
4. **Richer editing and retrieval.** Inline editing of owner/due date/priority, plus a
   “What did I commit to last week?” question-answering view over stored notes.
5. **Better evaluation coverage.** More messy samples, repeated live runs, and automatic
   regression tracking rather than a manually read scoreboard. The current live eval already
   shows honest variance: samples passed 3/3 across two runs, but sample 1 moved between 100%
   and 80% action matching.
6. **Production hardening.** Authentication, rate limiting, request-size limits, and a cost cap
   would matter if this were exposed publicly.

## Samples

The three messy samples live in [samples/](samples/):

- [notes_01_standup.txt](samples/notes_01_standup.txt) — rushed standup notes with nicknames,
  implicit owners, explicit dates, and relative dates.
- [notes_02_voice_transcript.txt](samples/notes_02_voice_transcript.txt) — timestamped voice
  transcript with vague deadlines, speaker labels, and relative time phrases that should not
  become invented ISO dates.
- [notes_03_mixed_dates.txt](samples/notes_03_mixed_dates.txt) — mixed date formats, missing
  owners, an urgent keyword, and a non-action thought that should not become an action item.

## Evaluation

Two layers are documented in [docs/EVAL.md](docs/EVAL.md):

- **Deterministic validator tests** mock `LlmClient` and prove that hallucinated dates/owners,
  unverifiable task evidence, malformed JSON (with one retry), double failure, and priority
  normalisation behave as intended. They run on every `./mvnw test` and need no API key.
- **Live eval** runs the real model against the three samples and compares against hand-authored
  golden expectations in [src/test/resources/golden/](src/test/resources/golden/). It is opt-in
  with `./mvnw test -Peval`.
- Golden matching is fuzzy for task text (exact, substring, or at least two shared content
  tokens) and exact for owner, due date, and priority. Thresholds are per sample because a
  voice transcript is harder than structured standup notes.

Current verified test suite: **33 tests, 0 failures** on `./mvnw test`.

## Project structure

```text
src/main/java/com/innoverse/organiser/
├── OrganiserApplication.java
├── controller/   ActionController, NoteController
├── model/        ActionItem, ActionPatch, LlmExtraction, NoteRequest, NoteResponse
├── service/      ActionService, LlmClient, NoteService, PromptTemplates
└── store/        NoteStore

src/main/resources/static/index.html   # single-page frontend
samples/                               # messy note samples
src/test/resources/golden/             # hand-authored eval expectations
docs/EVAL.md                           # evaluation write-up
docs/DEV_LOG.md                        # running decisions and AI-failure log
```
