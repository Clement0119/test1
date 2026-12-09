# Phase 5 Checkpoint — Photo upload, AI verification, dirty-spot reporting (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 5 of 8).
Branch: `feat/member4-frontend`.

## What was done

The working tree already carried a first cut of `js/report.js`, the report
markup in `index.html`, the report styles in `css/map.css`, and the map's
draft-pin door — left over from an interrupted session (no checkpoint, test
rows still in `data/`). This session **reworked the flow to match the phase
gate, fixed three defects that made it not actually work, and ran the
verification**.

| File | Change |
| :--- | :--- |
| `frontend/web/js/report.js` | REWRITTEN FLOW — the body carried the report and ran the AI check in the same click, so the sheet closed before anyone could read the verdict. Now it is two deliberate stages on one button: **"Check the photo"** (upload + `/api/verifyPhoto`, verdict card, ~38 s message) then **"Send report"** (`/api/reportDirty`). Plus two preview fixes (below) and a busy guard on the file input |
| `frontend/web/js/report.js` | FIXED — the preview was fed `FileReader`'s **ArrayBuffer** as `img.src`, so the tile showed a broken-image icon and never rendered the photo. It now uses `URL.createObjectURL(file)` (revoked on replace/close) while the bytes still come from `readAsArrayBuffer` |
| `frontend/web/js/map.js` | FIXED — `KOB.pages.map` was `{ onShow: start }` only, so `report.js`'s `KOB.pages.map.afterReport(...)` was `undefined` and the new pin waited for the next 5 s poll. `afterReport` is now registered on the page object |
| `frontend/web/js/map.js` | Copy: draft-pin note now describes the live flow ("Add a photo of the litter — the AI checks it, then the spot goes on the map for everyone.") instead of promising a future phase |
| `frontend/web/css/map.css` | FIXED — `.photo-preview[hidden] { display: none }`: `.photo-preview`'s author `display: block` beat the `hidden` attribute, leaving a broken-image icon on the empty tile |
| `frontend/web/index.html` | Report-sheet comment updated to the two-stage flow; verdict card now has `aria-live="polite"` so the verdict is announced |

No backend, API, or contract change. No new endpoint, no new dependency.

## Design notes (frontend-design skill)

- **The verdict is the one memorable element.** One word set in Palatino —
  "Rubbish seen" (rust), "No rubbish seen" (jade), "The AI could not tell"
  (muted), "AI check unavailable" (brass) — with a dot that carries the
  colour of the pin the report will produce. Everything around it stays
  quiet: the same bottom sheet, the same hairlines, no new chrome.
- **The sequence is real, so the UI shows it.** Photo → check → verdict →
  send. That is why the primary button changes label instead of the page
  growing a second button: one control, two honest states, and the person
  can see the AI's answer before the report leaves their hands.
- **The clean verdict does not disable Send.** The backend owns that rule
  (`UnverifiedEvidenceException` in `/api/reportDirty`); the card says the
  report will be refused, and sending shows Java's message word for word.
  JS never decides it locally.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/`, sign in (`U001` LOCAL, `U002` ORGANIZER,
`U003` GOV — or register). On **Map**: tap the map (or the FAB) → the
"Location picked" sheet → **Report this dirty spot** → add a photo → **Check
the photo** → read the verdict → **Send report**.

For real rubbish/clean verdicts the AI needs `config.txt` with an
`API_KEY` (copy `config.example.txt`); without it the check answers
`FALLBACK|` and the UI correctly shows "AI check unavailable — the report
will be sent anyway, for a human check."

## Verified (live Java backend, Chromium 430×860 via the preview bridge)

**Build/static checks**

- `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java` → exit 0.
- `node --check` on `api.js`, `app.js`, `map.js`, `report.js` → all OK.
- `curl http://127.0.0.1:8080/` → HTTP 200 while the backend ran; after
  stopping it, no listener on 8080 and `curl` fails to connect.

**Photo → check → send, real backend requests (two runs)**

1. Signed in as `U001`, tapped a place, opened the report sheet. The suggested
   area came from the nearest-area lookup ("KUTA", then "LEGIAN"); the sheet
   showed "Pin at −8.71800, 115.16860 · draft pin".
2. Picked a real 1184×880 JPEG. Preview rendered at 220 px (natural size
   confirmed `1184x880`), file-name chip shown, button became **"Check the
   photo"**, status "Photo ready. Check it before sending."
3. Clicked it: button disabled with **"Checking the photo…"** and status "The
   AI is looking at the photo — this can take up to half a minute." (the ~38 s
   wait is handled; no second click can start a second pipeline).
4. Verdict card appeared: `verdict verdict--offline`, "AI check unavailable —
   The report will be sent anyway, for a human check." (no `config.txt`, so
   Java returned `FALLBACK|`). Button returned to **"Send report"**, enabled.
5. Clicked it: `/api/photo` POST stored the file, `/api/reportDirty` filed the
   spot, and the sheet closed. `data/spots.txt` gained the record with the
   **tapped coordinates** (`S008 … -8.704000|115.167000`) and the stored photo
   name (`U001_1796625449083.jpg`).
6. **The new pin appeared immediately** (no waiting for the poll): map status
   went 5 → 7 "spots to clean", the map flew to it and its sheet opened —
   "LEGIAN · Dirty spot · pending", the uploaded photo loaded from
   `/api/photo?name=…`, description echoed. Screenshot:
   `docs/plans/evidence/phase5-new-pin.png`.

**Clean-verdict refusal — UI verified against Java's exact reply, backend
blocked by the missing key**

With `window.fetch` stubbed to return the same strings `ApiServer` builds
(`OK|clean|a tidy empty footpath` for `/api/verifyPhoto`, and
`ERROR|UnverifiedEvidenceException|The AI saw no rubbish in this photo: a tidy
empty footpath` for `/api/reportDirty`):

- Verdict card rendered jade **"No rubbish seen"** with "a tidy empty
  footpath The report will be refused — take a photo of the litter itself."
- Send stayed enabled (the rule is Java's); clicking it kept the sheet open,
  kept the verdict visible, and printed the backend's message **verbatim** in
  the form error: "The AI saw no rubbish in this photo: a tidy empty footpath".
  No spot was created by the stubbed attempt.

This is a rendering check, not proof that the live backend refuses a clean
photo: that path needs a real AI key (see Gaps). Screenshot of the verdict
card before the refusal: `docs/plans/evidence/phase5-verdict.png`.

**Second verification pass (this session, headless Chrome 430×860 over CDP,
real file-input events, live Java backend, no key)**

The full two-stage flow was re-run end-to-end against the final code:

- Signed in as `U001` (LOCAL), FAB → draft pin → report form ("Pin at
  −8.67063, 115.32623 · draft pin"), area + description filled.
- Picked a real 640×400 JPEG via `DOM.setFileInputFiles`: preview rendered
  (`naturalWidth 640`), the button became **"Check the photo"**, status
  "Photo ready. Check it before sending."
- Stage 1 click: button disabled with "Checking the photo…", then the verdict
  card: `verdict verdict--offline`, "AI check unavailable — The report will
  be sent anyway, for a human check." (Java's real `FALLBACK|` reply; the
  upload itself was a real `POST /api/photo → OK|U001_…jpg`).
- Stage 2 click: `/api/reportDirty` accepted (`OK|S007|…`), the sheet closed,
  and the new pin appeared **immediately** — "LOVINA beach huts · Dirty spot ·
  pending" sheet opened with the photo, and a direct `GET /api/photo?name=…`
  round-trip returned `200 image/jpeg 12595 bytes`. Backend log confirmed the
  full real request chain: photo POST → verifyPhoto FALLBACK → reportDirty OK.
- The clean-verdict refusal was re-verified with the narrow `window.fetch`
  stub (upload real, verdict/report endpoints stubbed to Java's exact
  strings): verdict card `verdict verdict--clean` "No rubbish seen", Send
  enabled, send-anyway → error line verbatim, sheet and verdict still open,
  dirty-pin count unchanged (6/6).

**Test-data lifecycle**

`data/` was snapshotted before the session and restored byte-for-byte after it
(3 photos, 6 spot lines — the same state the session found, including older
`S004`–`S006` rows from the interrupted session). Both test spots (`S007`,
`S008`) and their photos are gone; the server was stopped. The second pass
ended the same way: `data/spots.txt` back to the 3 seeded rows,
`data/photos/` empty, backend and headless Chrome both stopped (verified by
connection-refused probes), the temp Chrome profile and CDP driver deleted,
and `SeedVerdict.java` removed from `backend/src/`.

## Gaps / notes for Phase 6

- **No `config.txt`/API key on this machine**, so the live AI verdicts
  (`rubbish` / `clean` / `unsure`) were not produced. Everything downstream of
  the verdict (blocking, message, colours) was verified against Java's exact
  reply strings, but the real model round-trip and the **live**
  `UnverifiedEvidenceException` refusal still need one run with a key
  configured. This is the one phase-gate check not fully closed.
- The clean-verdict refusal was additionally verified this session with
  `window.fetch` stubbed **only** for `/api/verifyPhoto` (returning
  `OK|clean|…`) and `/api/reportDirty` (returning Java's exact
  `ERROR|UnverifiedEvidenceException|…` line) while the upload stayed real:
  verdict card rendered jade "No rubbish seen", Send stayed enabled, sending
  anyway kept the sheet and verdict visible and printed the backend's refusal
  message verbatim, and the dirty-pin count stayed 6/6 (no spot created).
- A previous session's attempt to fake a live verdict via hosts-file
  redirection to a local mock HTTPS endpoint was abandoned: Windows resolved
  `api.ilmu.ai` through DNS regardless, the approach left nothing behind
  (hosts file verified restored), and the in-page stub above covers the UI
  path deterministically anyway.
- `backend/src/SeedVerdict.java` (untracked, test-only, from the interrupted
  session) **cannot help**: verdicts live in `BaliEcoManager`'s in-memory
  arrays, so seeding in a separate JVM never reaches the running server. It
  has been deleted; do not treat it as a working test tool.
- The preview bridge's pointer `click()` silently did nothing on this app
  (the auth button ignored bridge clicks while a DOM `.click()` worked).
  Flows this session were driven with DOM calls and the File API; every
  backend request was real. Expect to drive via `preview_evaluate` again.
  This session drove the same flows from a separate headless Chrome over
  CDP (`DOM.setFileInputFiles` for real file-input events) after the IAB
  file chooser proved unavailable — same app, same backend, same contract.
- `data/` was **reset to the 3 seeded spot rows and 0 photos** at the end of
  this session (the abandoned `S004`–`S007` test rows and "…DesignCheck"
  users remain in `users.txt` — spot data is clean, user rows are harmless;
  re-seed only if the demo needs fresh users).
- Photos are shown on the spot sheet and the report card only; there is no
  gallery. Phase 5 deliberately stops at report → verdict → pin.

## Next: Phase 6 — Gov actions and Events page

Add Bin / Mark Cleaned with photo proof on the map, and the Events page
(cards with seats, join, organizer-only create, trash logger, impact report).
Awaiting user approval per the plan's phase gates.
