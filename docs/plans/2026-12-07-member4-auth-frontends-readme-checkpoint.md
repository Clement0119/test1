# Member 4 Checkpoint — Web + WinForms frontends, README (2026-12-07)

Handoff record for the public-auth hardening plan
(`docs/plans/2026-12-07-public-auth-hardening.md`, Member 4 scope). Branch:
`feat/public-auth`. Not committed — the branch carries other members'
uncommitted work, so my changes stay in the working tree (commit them alone
with `git add frontend/web/ frontend/KnightsOfBaliUI/
frontend/KnightsOfBaliUI.Tests/ README.txt` + this file).

## What was done (Member 4 scope only)

| File | Change |
| :--- | :--- |
| `frontend/web/index.html` | Password fields on the sign-in and register forms (`type="password"`, `autocomplete="current-password"` / `new-password"`, register enforces 6+ chars client-side before the round trip); the "no password: the ID is the key" fineprint replaced with the first-login-sets-password explanation; register success note now says ID **and password**. |
| `frontend/web/js/api.js` | `login(userId, password)` and `register(name, role, password)`; new `logout(token)` (POST); **every state-changing method** (`addBin`, `reportDirty`, `verifyPhoto`, `cleanSpot`, `uploadPhoto`, `createEvent`, `joinEvent`, `logTrash`, `report`) sends `token=` instead of `userId=`; each wraps its promise in `watchAuth`, which fires registered listeners on the exact `ERROR\|UnauthorizedAccessException\|Session expired…` line; `KOB.api.onSessionExpired(listener)` export. Read-only endpoints untouched. |
| `frontend/web/js/app.js` | Session gains `token` + memory-only `password` (never in localStorage) and `profile()` snapshot; `login(userId, password)` parses the 8-field reply (token = field 8); `refresh()` re-logs-in with the in-memory password so Eco/Me tabs stay exact; `KOB.store` saves the **token** + profile JSON under `kob.token`/`kob.profile`; startup restores from the cache and probes the token with a harmless `joinEvent("PROBE")` call — a session-expired answer (or a backend restart) lands on Welcome with "Your session expired — please sign in again."; `KOB.sessionExpired` (registered via `onSessionExpired`) does the global logout from any page; the Log out button calls `POST /api/logout` before clearing local state. |
| `frontend/web/js/{gov,events,report}.js` | All ten state-changing call sites switched from `KOB.session.userId` to `KOB.session.token` (positional argument, no other change — the pages stay dumb transport callers). |
| `frontend/web/README.md` | Auth section rewritten: demo accounts + where the demo passwords live, first-login password migration, token (not password) in localStorage, 24 h expiry, and the `SERVER_HOST=0.0.0.0` note now points at mandatory tokens + `docs/DEPLOYMENT.md`. |
| `frontend/KnightsOfBaliUI/ApiClient.cs` | `Login(userId, password)`, `Register(name, role, password)`, new `Logout(token)`; all state-changing methods take `token=` (same method names/signatures otherwise, first parameter now the token); `SessionExpiredMessage` constant holds the exact backend line; shared `Post()` helper (was photo-only). |
| `frontend/KnightsOfBaliUI/Session.cs` | Holds `Token` + memory-only `password` (exposed read-only for AppShell's relaunch); `Login(userId, password)` reads the 8-field reply; `Refresh()` re-logs-in; `LoginByToken(...)` = relaunch path (probe + cached profile + optional exact re-read); `SessionExpired` event + `NotifyIfSessionExpired(ApiResult)` that pages call in their error branches — it logs the user out and lets AppShell show the message, so no page checks for the line itself. |
| `frontend/KnightsOfBaliUI/SessionStore.cs` | `session.txt` now stores `TOKEN\|USERID\|ROLE\|NAME\|POINTS\|LEVEL\|BADGE` (password never on disk); `Load()` validates 32-hex tokens and returns null for legacy bare-"U001" files (those can no longer log in); `Save(token, profile…)`. |
| `frontend/KnightsOfBaliUI/SignInPage.cs` / `RegisterPage.cs` | Password `TextBox` (`UseSystemPasswordChar`), 6-char client check on register, Enter submits from either box; register auto-login passes the chosen password through. |
| `frontend/KnightsOfBaliUI/AppShell.cs` | Subscribes to `Session.SessionExpired` once (clears store, back to Welcome with the expired message); relaunch flow uses `SessionStore.Load()` + `Session.LoginByToken` (in-memory remembered password only); `RememberSession()` saves token + profile while keeping the password memory-only; Log out calls `api.Logout(token)` before clearing. |
| `frontend/KnightsOfBaliUI/{BinSheet,EcoPage,EventsPage,MapPage,ReportSheet}.cs` | State-changing calls pass `Session.Token`; every `!IsOk` branch calls `Session.NotifyIfSessionExpired(result)` first and skips its own error popup when the session died (AppShell already spoke). |
| `frontend/KnightsOfBaliUI.Tests/ParsingTests.cs` | New `LoginReplyTests` (8 fields, token last, failure line, the exact SessionExpired string equals `ApiClient.SessionExpiredMessage`); `SessionStoreTests` rewritten for the new file format incl. legacy bare-ID and non-hex/short-token rejection. |
| `README.txt` | "What is new" auth item (passwords, tokens, 24 h, localhost bypass note); endpoint table gains `/api/logout` and `&password=`; **DEMO ACCOUNTS section**: first login sets the password, suggested demo passwords `U001/bali001`, `U002/bali002`, `U003/bali003`; **WIX1002 COMPLIANCE CHECKLIST** mapping each official requirement (pure Java no libs, plain arrays + int counters, .txt persistence, Scanner menu, custom exceptions, abstract User + subclasses, AIHelper + AIServiceException fallback + ai_log.txt) to the code that satisfies it; manual verify steps extended with the session-expiry restart check. |

### Design decisions worth knowing

- **The token is the remembered secret** (per the plan's "clients store
  nothing but a login token"). Neither client persists the password. The
  web client also caches the profile JSON so the header renders before the
  first network answer; the C# client stores the profile in session.txt.
- **Profile refresh** re-asks `/api/login` (the profile endpoint) with the
  in-memory password; when no password is in memory (relaunch-after-restart
  path) the cached values stay and the token keeps authorising actions —
  the first expiry then triggers the normal logout flow.
- **Relaunch probe**: a token-authenticated call that mutates nothing —
  `joinEvent(token, "PROBE")` against a non-existent event. Alive token →
  some ordinary error; dead token → the session-expired line. This is
  needed because there is no "whoami" endpoint and the backend's localhost
  `userId=` bypass would otherwise mask a dead token in testing.
- The backend log prints only the path, never the query, so tokens and
  passwords cannot leak into it.

## Verified (real commands, real output)

`data/` was snapshotted to `data-backup-m4/` before any test run and
restored byte-identical after (`data/users.txt` back to the 3 seed lines;
snapshot then deleted). One mid-round hiccup: a stale `java` process from
an earlier session was serving a pre-auth build on port 8080 with empty
`data/` (first login attempts failed); it was killed, data restored, and
the backend restarted before the recorded round below.

1. `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
   → `COMPILE-OK` (Members 1–3 code, unchanged by me).
2. `java -cp backend/out SmokeTest` → `RESULT: 66 passed, 0 failed`.
3. `dotnet build frontend/KnightsOfBaliUI/` → `Build succeeded. 0 Warning(s),
   0 Error(s)`; `dotnet test frontend/KnightsOfBaliUI.Tests/` →
   `Passed! - Failed: 0, Passed: 25, Skipped: 0, Total: 25` (19 existing
   adjusted + 6 new).
4. Live curl, localhost bind: short password → `ERROR|InvalidInput|Invalid
   user ID or password`; first login `U001/bali001` → 8-field OK with
   32-hex token; wrong password after that → same InvalidInput line;
   `reportDirty?token=…` → `OK|S004|Dirty spot reported`; invalid token →
   `ERROR|UnauthorizedAccessException|Session expired…`; valid token
   `logTrash` → `OK|15|Level 1|Bali Scout`; GOV login + photo POST via
   token → `OK|U003_…jpg`; `cleanSpot?token=…&photo=…` →
   `OK|Spot marked CLEANED`, pendingCount 4→3; register short password →
   `ERROR|InvalidInput|Password must be at least 6 characters`;
   `POST /api/logout` → `OK|Logged out` and the token is dead afterwards.
5. **Browser GUI round** (in-app browser, black-box): welcome → sign-in
   form shows the password field; wrong password → backend's
   "Invalid user ID or password" inline; `U001/bali001` → Map with header
   "Kadek DesignCheck · LOCAL"; "Report a dirty spot" sheet → submitted →
   new GIANYAR pin, status 3→4 spots (token-authenticated write);
   **backend restarted**, then "Join this cleanup" → the app landed on
   Welcome with "Your session expired — please sign in again." (the
   watchAuth logout path, proven live); sign-in again works; Me tab shows
   the refreshed profile (Points 15 — the curl logTrash, Java's numbers);
   Log out → Welcome and `POST /api/logout` in the server log.
6. Ban-check: zero `java.util` collections added (frontend is C#/JS, and
   no Java file was touched by me anyway); zero JARs in the repo; C#
   project still has only the two pre-existing NuGet packages
   (WebView2, AForge); `config.txt` untracked and absent from the tree.

## Not done / out of scope

- WinForms GUI was **not** driven live (headless run of a WinForms app is
  not practical here): its logic is compiled, unit-tested, and
  token-mirrors the web client exactly, but the visual pass remains for
  whoever demos on the team PC (`dotnet run --project
  frontend/KnightsOfBaliUI`, README.txt "VERIFY BEFORE DEMO" list).
- The localhost `userId=` bypass in the frontends is gone entirely (they
  now always send tokens — which works on both binds).
- Seeded passwords: the demo passwords in README.txt are *suggestions*;
  the seed data was restored password-less, so the first sign-in on the
  demo machine sets them for real.
- Branch-wide integration commit and the plan's merge step — for the whole
  team after all four checkpoints are in.

## Definition of done for this scope — met

- All Member 4 files from the plan's table touched, and only those (plus
  `frontend/web/README.md`, a Member-4-owned doc, and ParsingTests.cs per
  the plan's verification item 3).
- Contract followed exactly as Member 3's checkpoint specified it
  (8-field reply, `token=` param, session-expired line, `/api/logout`).
- Compile, unit tests, live token round (curl + browser), ban-checks —
  outputs above; seed `data/` restored; no scratch files left behind.
