# Dev Log

## Session 1 — Phase 0 (setup, in progress)

Decisions:

- Backend: stay on Spring Boot 4.2.1 (already scaffolded). Set Java target to 21 and added `spring-boot-starter-web` so controllers are reachable.
- LLM provider: Google Gemini via the Interactions API (`POST /v1beta/interactions`), called with `java.net.http.HttpClient` + Jackson 3 (no new dependency). Model default: `gemini-3.5-flash-lite`, overridable with `GEMINI_MODEL`.
- Creative extra: A — smart prioritisation (one extra only).
- Storage: JSON file (from Phase 2 onward).
- `.env` is in `.gitignore` before any key exists.

Working state:

- `GET /hello` returns `Hello, AI Organiser!` (verified with curl).
- Auto-generated scaffold had `<java.version>27</java.version>` and no web starter; fixed both.
- `GeminiHelloTest` parses a sample interaction response without a key, and skips the live "hello, LLM" call unless `GEMINI_API_KEY` is set.

Open items:

- Add `GEMINI_API_KEY=...` to a local `.env`, then run:
  `set -a; source .env; set +a; ./mvnw test -Dtest=GeminiHelloTest`
- Initialize git and make the first commit.
