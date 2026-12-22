# Evaluation

Two test layers.

## 1. Deterministic validation tests — `NoteServiceValidationTest`

Mocks `LlmClient` and asserts the validator's behaviour on known-bad LLM output. Runs on every
`./mvnw test`, costs nothing, and needs no API key.

Covers:
- valid pass-through
- hallucinated due date dropped (evidence + date not in source)
- hallucinated owner dropped
- unverifiable task evidence drops the whole item
- malformed JSON retried once
- repeated malformed JSON fails gracefully and stores the raw note
- priority normalisation (`urgent` -> `high`)

Additional non-LLM tests cover smart sorting, focus view, persistence, controllers, and golden
file parsing.

**Why this exists:** the validator is the trust layer. If it regresses, the whole "grounded
extraction" claim regresses. Mocked unit tests lock that behaviour cheaply.

## 2. Live extraction eval — `EvalLiveTest`

Runs `NoteService.process()` against the three samples in `samples/` using the real DeepSeek
model, then compares the result with hand-authored golden expectations in
`src/test/resources/golden/`.

Opt-in command:

```bash
./mvnw test -Peval
cat target/eval-report.txt
```

The `eval` Maven profile removes the Surefire `eval` tag exclusion. The live test is also
skipped automatically if no DeepSeek key is configured.

### Configuration
Set the key as a Fly.io-style environment variable (recommended, and what production uses):

```bash
export DEEPSEEK_API_KEY=your-key-here
export DEEPSEEK_MODEL=deepseek-flash   # optional, defaults to deepseek-flash
```

For local runs, the same values can also live in the local, gitignored
`src/main/resources/application.properties`:

```properties
deepseek.api.key=your-key-here
deepseek.model=deepseek-flash
```

The application checks `DEEPSEEK_API_KEY` / `DEEPSEEK_MODEL` first and falls back to
`deepseek.api.key` / `deepseek.model`.

`EvalLiveTest` overrides `organiser.storage.path=target/eval-notes.json`, so a live run never
mutates the real `data/notes.json`.

### Golden files
`src/test/resources/golden/notes_01_expected.json`, `notes_02_expected.json`, and
`notes_03_expected.json` are hand-authored for the current samples. Fields are optional per
expected item:
- omitted `owner` / `dueDate` / `priority` means that field is not asserted
- thresholds are per-sample (`0.75` structured, `0.60` voice transcript, `0.75` mixed)
- relative dates omitted on purpose: the prompt forbids converting "tomorrow"/"Friday"/
  "next Tuesday" into ISO dates, so a hallucinated date should show up as a failure, not a pass

### Matching strategy
- **Task:** fuzzy — exact, substring, or at least 2 shared non-stopword tokens. Exact matching
  would fail whenever the model rephrases a task.
- **Owner / due date / priority:** exact matches (case-insensitive for owner/priority).
- **Output:** a printed summary and `target/eval-report.txt`; it is a scoreboard, not a build
  gate because LLM output is non-deterministic.

### What is measured
- expected action items matched
- owner accuracy where an owner was expected
- due-date accuracy where a date was expected (dropped dates count as misses)
- priority accuracy
- number of validator warnings

### What is NOT measured (deliberate)
- Precision on returned items that are not in the golden list: they may be valid actions the
  human author missed, so counting them as false positives would be misleading.
- Wall-clock latency and API cost.

### Reproducing
```bash
./mvnw test          # fast, deterministic, no key
./mvnw test -Peval   # live scoreboard (needs DEEPSEEK_API_KEY; costs a few cents)
cat target/eval-report.txt
```
