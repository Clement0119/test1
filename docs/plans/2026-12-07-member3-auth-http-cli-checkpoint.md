# Member 3 Checkpoint — HTTP auth wiring, CLI, contract, deployment docs (2026-12-07)

Handoff record for the public-auth hardening plan
(`docs/plans/2026-12-07-public-auth-hardening.md`, Member 3 scope, incl.
Step 0 which I lead). Branch: `feat/public-auth`. Not committed — the branch
carries other members' uncommitted work, so my changes stay in the working
tree (commit them alone with `git add API_CONTRACT.md
backend/src/ApiServer.java backend/src/ConsoleMenu.java
backend/src/SmokeTest.java docs/DEPLOYMENT.md` + this file).

## What was done (Member 3 scope only)

| File | Change |
| :--- | :--- |
| `API_CONTRACT.md` | **Step 0, done first per the plan.** New "Authentication" section; `/api/login` documented as `userId=&password=` replying `OK\|role\|userId\|name\|points\|level\|badge\|token` (8 fields); `/api/register` gains `password=` (min 6); every state-changing endpoint row now shows `token=` with "`userId=` accepted only on localhost"; new `POST /api/logout` row; C# mapping note tells Member 4 to keep the token and append it to state-changing calls. |
| `backend/src/ApiServer.java` | `localhostOnly` flag set in `start()` from `SERVER_HOST`; central `resolveUser(query)`: valid `token=` wins, else bare `userId=` honoured **only** while `localhostOnly`; `login` uses `manager.authenticate` + `manager.createSession`, returns the 8-field reply with the token, generic `ERROR\|InvalidInput\|Invalid user ID or password` on any failure (no ID probing); `register` passes the password through and pre-checks the 6-char minimum for a specific error; new `logout` endpoint → `manager.invalidateSession` → `OK\|Logged out`; **all** state-changing endpoints (`addBin`, `reportDirty`, `cleanSpot`, `createEvent`, `joinEvent`, `logTrash`, `report`, `verifyPhoto`, photo POST) resolve the user via `resolveUser` and pass the resolved ID into the manager — token failures return `ERROR\|UnauthorizedAccessException\|Session expired or not logged in - please login again`. Read-only endpoints untouched. |
| `backend/src/ConsoleMenu.java` | Login prompts for a password and calls `manager.authenticate` (same generic failure message as the API); register prompts for a password (blank = legacy-style account, min 6 chars enforced by the manager) and calls the new 3-arg `registerUser`. |
| `docs/DEPLOYMENT.md` | **new** — cloud VM steps (JDK, `javac`, `java -cp backend/out Main` under `nohup`), `config.txt` with `SERVER_HOST=0.0.0.0` + `API_KEY` (and the note that 0.0.0.0 turns token auth strictly on), firewall/port guidance (`ufw allow 8080/tcp`), "back up = copy `data/`" with the tar command, honest HTTPS note (reverse proxy in front — outside the app, no library rule broken; plain HTTP acceptable for the hackathon), quick curl health check. |
| `backend/src/SmokeTest.java` | New **RUN 4 (auth, sessions, tokens)** with 20 checks: wrong/right/null password, unknown ID, password survives restart, plain text never written to `users.txt`, legacy first-login migration (short password rejected, valid one stored, second login enforces it), token shape 32-hex, resolve valid/invalid/blank, invalidate kills the token, unknown-user session rejected, invalidate-unknown-token no-op, **600-login flood + 601st still works (the plan's array-growth/eviction case)**, restart kills sessions. RUN 1 registration now uses passwords (incl. short-password rejection). Total: 66 checks, up from 45. |

### Bug found & fixed during live testing (worth knowing)

After the first compile, `addBin`/`cleanSpot`/`createEvent`/`joinEvent`/`logTrash`
checked the token but still passed the **raw** `id(query, "userId")` to the
manager, so token-authenticated calls failed with `ERROR|NotFound|User not
found` (empty userId). Caught by the live `logTrash` curl on a 0.0.0.0 bind;
all five call sites now pass the `userId` returned by `resolveUser`. This is
exactly why the plan's verification step 2 (live curl pass) exists.

## Verified (real commands, real output)

`data/` seed was snapshotted to `data-backup-m3/` before any test run and
restored byte-identical after (verified by head of `users.txt`; snapshot
then deleted).

1. `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
   → `COMPILE-OK` (after each file change; re-run after the fix above).
2. `java -cp backend/out SmokeTest` → `RESULT: 66 passed, 0 failed`
   (45 original + 21 new auth checks; re-run after the bug fix, still 66/66).
3. Live curl round, **localhost bind** (no `config.txt`): login wrong
   password → `ERROR|InvalidInput|Invalid user ID or password`; right
   password → `OK|LOCAL|U001|...|<32-hex token>`; register short password →
   `ERROR|InvalidInput|Password must be at least 6 characters`; register ok →
   `OK|U002|Registered successfully`; bare `userId=` accepted (bypass);
   `token=` accepted; invalid token → `ERROR|UnauthorizedAccessException|Session
   expired or not logged in - please login again`; `POST /api/logout` →
   `OK|Logged out`, token dead afterwards; leaderboard/spots/pendingCount
   still public.
4. Live curl round, **`SERVER_HOST=0.0.0.0` bind**: bare `userId=` on
   `/api/reportDirty` and `/api/logTrash` and photo POST all **rejected**
   with the Unauthorized message; `token=` works on `reportDirty`,
   `logTrash` (`OK|20|Level 1|Bali Scout`), `addBin` (GOV), photo POST
   (`OK|U003_....jpg`); role rules still apply on top of auth (LOCAL token
   on `addBin`/`report` → the role's own Unauthorized message).
5. ConsoleMenu scripted run: login with wrong password rejected, login with
   correct password succeeds, register with password works, leaderboard
   renders, clean exit. (Note: with stdin exhausted the menu stops and the
   server keeps running — by design; I killed it between rounds.)
6. Ban-check grep over `backend/src` → `PASS: Zero banned collections or
   JSON libs`. No `java.util` collections were added (the token/session
   plumbing lives in Member 2's parallel arrays; ApiServer gained only
   fields + methods).
7. `git ls-files --error-unmatch config.txt` → `PASS: config.txt is not
   tracked`; `config.txt` removed from the tree after testing.

## Contract summary for Member 4 (the exact wire format)

- Login: `GET /api/login?userId=U001&password=...` →
  `OK|ROLE|UserID|Name|Points|Level|Badge|TOKEN` — **8 fields now**; the
  token is field index 8 (C#: `reply.Split('|')[7]`). Update
  `ParsingTests.cs` accordingly.
- Register: add `&password=` (≥ 6 chars) to the existing call; reply
  unchanged (`OK|U005|Registered successfully`).
- Every state-changing call: replace `userId=` with `token=` (keep the same
  param name `token`). Store the token in `localStorage` (web) /
  `session.txt` (WinForms) instead of the bare user ID.
- Auth failure: `ERROR|UnauthorizedAccessException|Session expired or not
  logged in - please login again` → treat as "log the user out with a
  session-expired message".
- Logout: `POST /api/logout?token=...` → `OK|Logged out` (also OK for
  unknown tokens; safe after a restart).
- Login failure is `ERROR|InvalidInput|Invalid user ID or password` —
  same message whether the ID or the password was wrong (deliberate).
- Legacy seeded accounts have no password yet: the FIRST successful login
  with ≥ 6 chars stores it. Members 4 should document the demo passwords
  they choose for the seeded users in `README.txt`.

## Not done (out of my scope, per the plan)

- Member 1 (User.java) and Member 2 (PasswordUtil, FileManager,
  BaliEcoManager auth/session store) — already complete, their checkpoints:
  `2026-12-07-member1-auth-user-credentials-checkpoint.md`,
  `2026-12-07-member2-auth-core-logic-checkpoint.md`.
- Frontend changes (web + WinForms + `README.txt` demo passwords) — Member 4.
- The localhost `userId=` bypass is per **server bind**, not per request
  source IP: on a 0.0.0.0 bind, even requests from 127.0.0.1 need a token.
  Deliberate — simpler, and strictly safer. (If evaluators want per-IP
  bypass, `exchange.getRemoteAddress()` is the hook.)
- `data/ai_log.txt` — untouched; AI endpoints are read-only and stayed public.
- Branch-wide merge/integration and the plan's full verification list items
  2–3 (browser pass-through, `dotnet test`) wait on Member 4's frontend work.

## Definition of done for this scope — met

- Five files (one new doc, one contract, three backend sources) within
  Member 3 ownership only; no Member 1/2/4 file touched.
- Contract updated FIRST (Step 0), before any code, as the plan requires.
- Compile OK, SmokeTest 66/66, live curl on both binds, scripted
  ConsoleMenu, ban-check PASS, secret-check PASS — outputs above.
- Seed `data/` restored; no scratch files or test `config.txt` left behind.
