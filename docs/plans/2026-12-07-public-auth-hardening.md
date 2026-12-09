# Plan: Harden Knights of Bali for Public Use (Member Split)

> Status: approved plan — implementation follows this file.
> Branch: `feat/public-auth` (created from `feat/member4-frontend`; `main` never touched).
> Deadline context: WIX1002 FOP Hackathon, submission 10 Dec 2026.

## 1. Goal

Make the app safe for real users beyond one demo machine — password authentication,
session tokens, and a deployment guide — while staying 100% inside the WIX1002
requirements: pure Java, plain arrays with int counters, `.txt` persistence,
Scanner text menu, `AIHelper.ask(String)` with `AIServiceException` fallback and
`ai_log.txt`, abstract `User` + subclasses, no external libraries (password hashing
uses the JDK built-in `java.security.MessageDigest`, which is not an external
library). The requirements set a minimum bar; the web frontend and HTTP API are
extras and remain intact.

## 2. Problem Being Fixed

- `GET /api/login?userId=U001` requires no password.
- Every state-changing endpoint (`/api/logTrash`, `/api/cleanSpot`, `/api/addBin`,
  `/api/createEvent`, `/api/joinEvent`, `/api/reportDirty`, `/api/report`, photo
  POST, `/api/verifyPhoto`) trusts a bare `userId=` parameter.
- Consequence: anyone on the network who guesses an ID can impersonate any user,
  including GOV (verify cleanups) and ORGANIZER (impact reports).

## 3. Data Storage Model (Unchanged)

All user data lives server-side in `data/*.txt` via `FileManager` and is reloaded
into plain arrays on restart; browser/desktop clients store nothing but a login
token. `synchronized (manager)` in `ApiServer` already serialises concurrent
writes. Backing up = copying the `data/` folder. Passwords are stored as salted
SHA-256 hashes inside the existing `data/users.txt` (two extra pipe fields).

## 4. Per-Member Split (per AGENTS.md ownership — contract updated FIRST)

### Step 0 — API contract (Member 3 leads; everyone reads)
Update `API_CONTRACT.md` **before** any code:
- `/api/login` gains `password=`; success reply becomes
  `OK|role|userId|name|points|level|badge|token`.
- `/api/register` gains `password=` (minimum 6 characters).
- All state-changing endpoints gain `token=`; the legacy bare `userId=` is
  accepted **only when the server is bound to localhost** (ConsoleMenu, SmokeTest
  and local demos keep working; LAN/public deployments require tokens).
- Read-only endpoints (leaderboard, spots, events, pendingCount, photo GET,
  askAI) stay public.

### Member 1 (Models & OOP)
- `User.java`: add private `passwordSalt` / `passwordHash` fields; `toFileString()`
  appends them as fields 6–7 of each `users.txt` line; constructor overload so
  `FileManager` can rebuild users with or without stored credentials.
- The four subclasses stay untouched (inheritance/polymorphism demo preserved).

### Member 2 (Core Logic, Exceptions, File I/O)
- New `backend/src/PasswordUtil.java` (~60 lines): SHA-256 hex hashing via
  `java.security.MessageDigest`, random salt via `java.security.SecureRandom`,
  `verify(password, salt, expectedHash)`. No external libraries.
- `FileManager.java`: parse both old 5-field and new 7-field `users.txt` lines;
  always write the 7-field format. No data loss during migration.
- `BaliEcoManager.java`: `registerUser(name, role, password)`;
  `authenticate(userId, password)` — legacy users without a stored password set
  their password on first successful login (self-service migration);
  session store as a fixed-capacity plain `String[]` + `int` counter
  (requirement-compliant plain-array pattern), 24-hour expiry, pruning via the
  existing array-shift idiom, `createSession(userId)` / `resolveSession(token)`.
- Verify the existing grow-by-copy array idiom scales as records accumulate.

### Member 3 (AI, HTTP Bridge, CLI, docs)
- `ApiServer.java`: `/api/login` verifies the password and returns the session
  token; `/api/register` enforces the minimum password length; state-changing
  endpoints resolve the user from `token=`; bare `userId=` only when bound to
  localhost; token-auth failures return `ERROR|UnauthorizedAccessException|...`.
- `ConsoleMenu.java`: password prompt on login/register so the evaluator's
  text-menu path stays consistent.
- New `docs/DEPLOYMENT.md`: small cloud VM steps (compile, `config.txt` with
  `SERVER_HOST=0.0.0.0` + `API_KEY`, run `java Main` under nohup), firewall/port
  guidance, "back up the `data/` folder" step, and an honest note that HTTPS
  needs a reverse proxy in front of the Java app (outside the app, so no library
  rule is broken). Plain HTTP is acceptable for the hackathon demo.
- Extend `SmokeTest.java`: wrong/right password, token-protected call,
  invalid/expired token rejection, array-growth case.

### Member 4 (C#/Web Frontends, README)
- Web (`frontend/web/`): password fields on login/register forms; token kept in
  `localStorage` and appended to state-changing calls; token-auth errors log the
  user out with a "session expired" message.
- WinForms (`frontend/KnightsOfBaliUI/`): same changes in `ApiClient.cs`; the
  saved `session.txt` stores the token instead of the bare user ID.
- `README.txt`: documented demo passwords for the seeded accounts (demo-only
  note) and a WIX1002 compliance checklist mapping each official requirement to
  the code that satisfies it (all items already pass today).

## 5. Verification (must all pass before merge)

1. `javac` compile of `backend/src` + `SmokeTest` run — all checks pass.
2. Backend started; curl/browser pass: login (password) → report dirty →
   clean spot, all via `token=`.
3. `dotnet test` on `KnightsOfBaliUI.Tests` (update `ParsingTests.cs` for the
   new token field in the login reply).
4. `ConsoleMenu` still works locally (localhost `userId=` bypass).
5. Ban-check per `backend/AGENTS.md`: no `java.util` collections, no external
   JARs/NuGet packages added; `config.txt` never committed.

## 6. Files Touched

| Member | Files |
|---|---|
| 1 | `User.java` |
| 2 | new `PasswordUtil.java`, `FileManager.java`, `BaliEcoManager.java` |
| 3 | `ApiServer.java`, `ConsoleMenu.java`, `SmokeTest.java`, `API_CONTRACT.md`, new `docs/DEPLOYMENT.md` |
| 4 | `frontend/web/` (login/register views, api calls), `KnightsOfBaliUI/ApiClient.cs` + forms, `README.txt` |
