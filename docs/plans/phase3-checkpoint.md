# Phase 3 Checkpoint — ApiClient, the pipe-protocol layer (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 3 of 8).
Branch: `feat/member4-frontend`.

## What was done

| File | Change |
| :--- | :--- |
| `frontend/web/js/api.js` | NEW — `KOB.api`, the twin of the C# `ApiClient.cs`: one fetch method per endpoint (all 16 + `photoUrl`), every param URL-encoded with `encodeURIComponent`, numbers formatted to ≤ 6 decimals with a dot (matches C# `Num()`), `0\|0`-points dropped like `GeoPoint.Unknown`. 90 s AbortController timeout on `askAI`/`verifyPhoto` (the AI call can take ~38 s, same budget as the C# HttpClient). Any failure — network down, non-200 status (a stale server on 8080 answers 404 "No context found"), timeout — resolves to `ERROR\|Cannot connect to Java Backend. Please start Main.java first!`; nothing ever rejects. Also hosts the shared pipe helpers: `KOB.fields`, `KOB.isOk`, `KOB.isFallback`, `KOB.errorMessage`, `KOB.lines` (multi-line list replies), `KOB.apiMessage`, `KOB.fetchOffline` |
| `frontend/web/js/app.js` | `KOB.fetchText` + local `fields/isOk/errorMessage` helpers REMOVED — `session.login()` now calls `KOB.api.login()`, the register flow calls `KOB.api.register()`. No behaviour change; the session and router are untouched |
| `frontend/web/js/map.js` | The three `KOB.fetchText(...)` call sites now call `KOB.api.spots()` / `KOB.api.events()` / `KOB.api.pendingCount()`; the private `lines()` helper was replaced by the shared `KOB.lines()` (identical logic) |
| `frontend/web/index.html` | `<script src="js/api.js">` added BEFORE `js/app.js` (load order matters: app.js reads `KOB.api` at bind time) |

**Note on scope:** the working tree already contained uncommitted Phase 4 work
(`map.js`, `css/map.css`, the map markup in `index.html`, `assets/leaflet/`).
Phase 3 did not build those — it only re-pointed `map.js` at the new API layer
so removing `KOB.fetchText` would not break it. Phase 4 verification (pins,
detail sheet, GOV banner) is still owed; the incidental checks that passed this
session are listed under "Verified".

## Design decisions worth keeping

- `KOB.api` returns **raw reply text**, never parsed objects — same rule as
  the C# client ("we only build URLs and hand back the raw text"). Parsing
  helpers are separate so pages can pick what they need.
- `uploadPhoto(userId, bytes)` mirrors the C# `UploadPhoto`: empty input
  short-circuits to `ERROR|InvalidInput|Empty photo` without a request.
- `downloadPhoto(name)` resolves to a `Blob` (image MIME) or `null` — and it
  sniffs the **Content-Type, not `response.ok`**, because the backend answers
  a missing photo with HTTP 200 + `ERROR|NotFound|...` text (the
  "always HTTP 200" rule applies to `/api/photo` GET too). This was a real
  bug caught during verification (see below).
- `photoUrl(name)` builds the encoded `<img src>` for the detail sheet; the
  name is encoded there, never by callers.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/`. The full API surface is callable from the
browser console as `KOB.api.<method>(...)` — every method resolves to the
raw pipe reply (never throws).

Gotchas carried over: a stale server on 8080 answers "No context found" —
check `netstat -ano | grep :8080` and kill the old PID first.

## Verified (real browser session, 430×860 viewport, live Java backend)

**Load order & surface** (page-context reads): `api.js` loads first; all 19
`KOB.api` members + 6 pipe helpers present; `KOB.api.OFFLINE` is the exact
friendly line.

**Full 16-endpoint sweep in the browser** (temporary `api-test.html`, served
same-origin, since IAB's `evaluate` blocks fetch-bearing console expressions;
page deleted after the run — every reply matched `API_CONTRACT.md`):
- `login(U001)` → `OK|LOCAL|U001|Kadek ApiCheck|60|1|Bali Scout`;
  `login(U999)` → `ERROR|NotFound|User not found`
- `register` → `OK|U005|Registered successfully` (bad role → `ERROR|InvalidInput|Invalid role`)
- `leaderboard` → 5 rank lines; `spots` → BIN + DIRTY lines; `events` → event
  lines; `pendingCount` → `OK|1`
- `addBin` as GOV → `OK|S004|Bin spot added`; as LOCAL → the
  `UnauthorizedAccessException` message, verbatim
- `reportDirty` → `OK|S005|...`; missing desc → `ERROR|InvalidInput|Area and description required`
- `createEvent` as ORGANIZER → `OK|E002|Event created`; as LOCAL → denied;
  `joinEvent` → OK, dup → `DuplicateJoinException`, bad id → `NotFound`
- `logTrash(4.5 kg Plastic)` → `OK|45|Level 2|Bali Scout` (Java's arithmetic);
  900 kg → the `InvalidTrashInputException` message
- `report` as ORGANIZER → `OK|Total trash collected: 9.0 kg|...`; as LOCAL → denied
- `askAI` → `FALLBACK|...` (no key configured, so the offline advice path —
  `KOB.isFallback` exists for the Phase 7 page)
- `verifyPhoto` → `FALLBACK|...`; `uploadPhoto(jpeg bytes)` →
  `OK|U001_....jpg` twice (C# ApiClient returns `ERROR|InvalidInput|Empty photo`
  for empty bytes — same in JS)
- `downloadPhoto("nope.jpg")` → `null` (after the Content-Type fix below)
- `photoUrl("a b|c.jpg")` → `/api/photo?name=a%20b%7Cc.jpg`

**Bug found & fixed during verification:** `downloadPhoto` first used
`response.ok` and resolved a *text* "reply" as a Blob for missing photos
(HTTP 200 rule). Fixed to sniff `Content-Type: image/*`; re-verified → `null`.

**Real UI (the wired methods):** sign-in via `KOB.api.login` lands on Map;
the 5 s map refresh via `KOB.api.spots/events` shows pins (KUTA/LEGIAN/SANUR/
Beach Sweep); the SANUR pin opens the detail sheet with the photo loaded from
`/api/photo?name=U001_....jpg`; Pick centre draws the draft pin; the Me tab
echoes Java's points/level/badge (45 → 60 after the earlier `logTrash`s —
never counted in JS).

**Offline path:** backend killed while the page stayed open → the 5 s refresh
flips the status line to "Cannot reach the Java backend. Start Main.java,
then reload." with no crash; nav and last-known pins stay. Backend restarted →
next refresh recovers live counts (verified 4 spots/4 bins/4 events). With
the backend fully down a fresh page load is `ERR_CONNECTION_REFUSED` —
expected, since the same server serves the static files. `KOB.api.OFFLINE`
is the exact required string, confirmed by page-context read.

**Cleanup:** test users/spots/events/photos removed (`data/` is back to only
an empty `photos/`), the temporary `api-test.html` deleted, the browser tab
closed, and the server stopped.

## Known gaps / notes for Phase 4

- Phase 4's own gate (pins refresh, detail sheet photo, GOV pending banner
  with a GOV login) still needs its dedicated verification pass — the checks
  above were incidental.
- The KUTA bin pin and the Beach Sweep event pin share coordinates and
  overlap on the map (both from my test data, which was cleaned); not a code
  issue, but real overlapping pins are only clickable for the top marker.
- `KOB.fetchText` no longer exists — any new page code must use
  `KOB.api.*` (this is the point of the layer).
- `verifyPhoto`'s ~38 s wait needs the Phase 5 UI to handle it gracefully;
  the API side already has the 90 s timeout budget.

## Next: Phase 4 — Map page (formal verification)

The code is in the tree; the phase gate is the browser verification:
pins appear and refresh every 5 s, the detail sheet shows a real photo,
the GOV banner shows the correct pending count. Awaiting user approval
per the plan's phase gates.
