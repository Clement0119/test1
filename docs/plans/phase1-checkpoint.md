# Phase 1 Checkpoint — Backend serves the web app (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 1 of 8).
Branch: `feat/member4-frontend`.

## What was done

| File | Change |
| :--- | :--- |
| `backend/src/StaticServer.java` | NEW — static-file `HttpHandler` (root context `/`) serving `frontend/web/`; plain `String[]` + for loops (no Java Collections); content types for html/css/js/svg/png/jpg/ico/txt/woff(2); `File.getCanonicalPath()` containment check blocks `..` traversal; unknown files → friendly 404; directory requests → `index.html` |
| `backend/src/ApiServer.java` | `start()` now also registers `server.createContext("/", new StaticServer("frontend/web"))` and prints the web-app URL. No endpoint, parameter, or response changes — `/api/` is a more specific context and still wins |
| `frontend/web/index.html` | NEW — Phase 1 placeholder page (Palatino wordmark, poleng band accent, Theme.cs palette tokens as CSS variables). Replaced by the real app shell in Phase 2 |
| `docs/plans/2026-12-07-web-frontend.md` | NEW — the 8-phase plan document, copied so it travels with the repo |
| `API_CONTRACT.md` | Added "Web frontend (no contract changes)" note under the header |

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root (relative web root)
```

Open `http://localhost:8080/`.

**Gotcha:** the web root is the relative path `frontend/web`, so `java -cp backend/out Main`
must be started from the repo root or `/` returns 404. Phase 8 could make this
absolute via `new File("frontend/web").getAbsolutePath()` if that ever bites.

## Verified (real commands, real output)

- `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java` → `COMPILE-OK`
- Ban-check grep (Collections + JSON libs) → `PASS: Zero banned collections or JSON libs`
- `git ls-files --error-unmatch config.txt` → `PASS: config.txt is not tracked`
- `curl http://localhost:8080/` → 200, `text/html; charset=UTF-8`, serves `index.html`
- Traversal `curl --path-as-is http://localhost:8080/../../../data/users.txt` → 404 friendly page (no data leak)
- Unknown file `/nope.css` → 404
- All 16 API endpoints exercised and replying exactly per `API_CONTRACT.md`:
  login OK + NotFound, register (LOCAL/GOV/ORGANIZER), leaderboard, spots (EMPTY + data),
  addBin (GOV OK + LOCAL `UnauthorizedAccessException`), reportDirty with lat/lng,
  cleanSpot (missing-evidence error + GOV success), events, createEvent, joinEvent
  (OK + `DuplicateJoinException` + `EventFullException`), logTrash (`OK|45|Level 1|Bali Scout`
  + weight-range error), pendingCount (`OK|0` → `OK|1`), report (ORGANIZER only),
  askAI + verifyPhoto → `FALLBACK|…` (no `config.txt` key, as expected offline),
  photo POST (jpg magic bytes → `OK|U001_…jpg`) + GET (200 `image/jpeg`, 22 B round-trip)
  + unknown-name `ERROR|NotFound|No such photo`
- Persistence: mutate (register/report/clean) → stop `Main` → restart → data reloaded
  from `data/*.txt` (login + spots identical after restart)
- Test data (`users/spots/events/logs/ai_log/cleanup_report.txt`, one uploaded photo)
  was **deleted after verification** — `data/` is back to only `photos/` (empty).

## Note: stale server during verification

An older `java` process (PID 26564) from before this change still held port 8080
and answered with "No context found" 404s. It was killed (`taskkill //PID 26564 //F`)
and the freshly compiled server started. If `/` 404s, first check
`netstat -ano | grep :8080` for a stale instance.

## Next: Phase 2 — App shell, styling, and session

`index.html` (phone shell + 5-tab bottom nav + Welcome/Sign-in/Register),
`css/app.css` (design system), `js/app.js` (router + localStorage session +
login/register/logout). Placeholder `index.html` gets replaced wholesale.
Awaiting user approval per the plan's phase gates.
