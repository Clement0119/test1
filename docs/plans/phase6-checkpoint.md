# Phase 6 Checkpoint — Gov actions and Events page (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 6 of 8).
Branch: `feat/member4-frontend`.

## What was done

Two areas, both behind the same thin-client rules as every other phase:

| File | Change |
| :--- | :--- |
| `frontend/web/js/gov.js` | NEW — the government employee's two map tools. **Add a bin**: jade circular map tool (GOV only, at the map centre) → form (area, description, bin type) → `/api/addBin` with the picked coordinates → the new jade pin appears immediately via `mapView.afterAdd` (no 5 s wait). **Mark cleaned**: shown only on a pending dirty spot's sheet for a GOV login → proof-photo form → `POST /api/photo` → `/api/cleanSpot`; a no-photo send is refused by the UI with Java's own rule (`MissingEvidenceException`) quoted, and Java's error replies are shown verbatim. Each sheet has its own error line |
| `frontend/web/js/events.js` | NEW — the Events page. Event cards sorted soonest-first with the seat count (`1 / 20`) set in the display serif; Join with Java's `DuplicateJoinException` / `EventFullException` messages surfaced as a short-lived line under the card (never an alert); a full event hides the Join button but shows the reason ("Java reported this event as full"); the trash logger (Cleanup + Type + Weight) echoes Java's returned `45|Level 1|Bali Scout` in a jade gain line; organizer-only Create Event (with a meeting point picked on the map: the sheet steps aside, a brass pill says "Tap the map where the cleanup meets", the next map click is the pin) and organizer-only impact report rendering Java's three lines. **No client-side validation anywhere on create** — Java's `ERROR|InvalidInput|Max capacity must be a whole number` etc. are shown verbatim |
| `frontend/web/js/map.js` | `afterAdd(spotId, point)` (refresh now + open the sheet of the new/changed pin), `showEvent(eventId)` (the Events page's "See the meeting point on the map" link), `pickForCreate(callback)` (one-shot meeting-point pick, routed ahead of the normal draft-pin `pick()`); the sheet's "Mark cleaned" door shown only for dirty+pending+GOV; the GOV Add-bin tool wired |
| `frontend/web/js/app.js` | `renderUser()` also gates the GOV bin tool and the organizer panel — presentation only, Java remains the authority |
| `frontend/web/index.html` | Bin sheet + clean sheet inside the map page (sheet language), "Mark cleaned" door on the spot sheet, GOV Add-bin map tool, the brass pick note, the full Events page replacing the stub (cards list, trash logger, organizer panel, create sheet), `gov.js` + `events.js` script tags |
| `frontend/web/css/events.css` | NEW — the Events page (quiet reading-column cards, square corners, the seat count and the gain line in the serif voice, jade/rust notes) + the gov sheets' bits (jade bin tool, brass pick pill, `is-full` seat note, create sheet in reading-page language) |
| `frontend/web/css/app.css` | FIXED — `.btn[hidden] { display: none }`: `.btn`'s author `display: inline-flex` beat the UA's hidden rule, so "Report this dirty spot" / "Mark cleaned" rendered on **every** spot sheet, including bin spots. Found by looking at the evidence screenshots (the DOM checks had all passed — `hidden` was true, but the button still painted) |

No backend, API, or contract change. No new dependency, no build tool.

## Design notes (frontend-design skill)

- **Two quiet pages, two serif numbers.** The Events page is a reading column
  (square cards, hairlines — not the map's floating chrome), and each area
  spends its boldness in exactly one place: the seat count `1 / 20` in
  Palatino — the number that decides whether a person can still get in —
  and the trash logger's gain line, the same serif voice when Java's
  points come back. Everything around them stays quiet.
- **The event is the island's plan, so the card reads like one.** Title,
  day and category in one line, the meeting point as a plain link, the
  seat row with one primary action (Join, or the reason it is gone: "Java
  reported this event as full"). Refusals are one short-lived line under
  the card, never an alert box.
- **The gov tools wear the colours of the pins they create.** The Add-bin
  map tool is jade (the bin pin), the proof photo sheet reuses the report
  sheet's ink photo tile, and the whole thing stays inside the existing
  map language — no new chrome shapes.
- **Choosing a place on the map is a real mode, so it says so.** A brass
  pill — "Tap the map where the cleanup meets" — while the one-shot pick
  is armed; the next tap is the meeting point, and the form comes back
  with the coordinates in its header.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/` and sign in (`U001` LOCAL, `U002` ORGANIZER,
`U003` GOV — or register). **Events tab**: join a cleanup, log 4.5 kg
plastic (45 points), then as `U002` create an event and generate the
impact report. **Map as `U003`**: the jade bin tool adds a bin at the map
centre; a pending dirty spot's sheet offers **Mark cleaned** — a proof
photo is required and the upload is real.

## Verified (live Java backend, headless Chrome 430×860 over CDP, real
DOM events — file inputs through `DOM.setFileInputFiles`)

Every request below was real; `data/` was snapshotted before the session
and restored byte-for-byte after (3 spots, 2 events, 3 users, 0 photos).

**Build / static checks**

- `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java` → exit 0.
- `node --check` on `api.js`, `app.js`, `map.js`, `report.js`, `gov.js`,
  `events.js` → all OK.
- `curl http://127.0.0.1:8080/` → HTTP 200 while the backend ran; after
  stopping it, no listener on 8080.

**LOCAL (`U001`) — Events page, 11 checks, 0 failed**

- Two event cards render, soonest first ("Sunrise Beach Sweep"), seat
  count `0 / 20`, organizer panel and GOV bin tool correctly absent.
- Join accepted: the card re-rendered to `1 / 20` with "19 places left".
- Join again: Java's `Already joined this event` shown **verbatim** as the
  refusal line.
- Log 4.5 kg plastic on E001: gain line read **"45 points · Level 1 ·
  Bali Scout"** — Java's arithmetic echoed (`OK|45|Level 1|Bali Scout`).
- Weight `0`: Java's `Weight must be > 0 and <= 500 kg` shown verbatim.
- Header points re-read from `/api/login` after every point-changing action.

**ORGANIZER (`U002`) — create + report, 12 checks, 0 failed**

- Organizer panel visible; Create with a **map-picked meeting point**: the
  brass pick note showed, the next map click closed the pick
  (`Pin at -8.61633, 115.35370` on the form), the event was created
  through `/api/createEvent` with `lat`/`lng`, and the third card
  appeared (`E003`, `0 / 8`) with its pin on the map.
- Impact report: Java's exact three lines rendered — "Total trash
  collected: 4.5 kg | Cleaned spots: 0 | Top volunteer: Org DesignCheck
  (150 pts)".
- Empty capacity: **Java's** `Max capacity must be a whole number` shown
  verbatim (client-side validation deliberately removed so the backend
  owns the message).
- +50 HOST_EVENT re-read from `/api/login`.

**GOV (`U003`) — bin + mark cleaned, 17 checks, 0 failed (after fixes)**

- Pending banner: "2 reports need a government check" (from `/api/pendingCount`).
- **Add a bin**: sheet opened with the map-centre pin coordinates; submit
  → `/api/addBin` accepted; the sheet closed and the **new bin's sheet
  opened immediately** ("SANUR / Bin spot · General bins") without waiting
  for the 5 s poll; `/api/spots` confirmed 2 BIN rows.
- **Mark cleaned** on S002 (SANUR, pending): the door showed only for the
  GOV login; no-photo send refused with the evidence message; a real JPEG
  (via `DOM.setFileInputFiles`) uploaded through `POST /api/photo` and
  `/api/cleanSpot` marked the spot — `/api/spots` then showed S002
  `CLEANED` with the stored photo name, `/api/pendingCount` dropped to 1,
  and Java's own point arithmetic confirmed: reporter U001 45 + 15 = 60,
  verifier U003 +30 = 30.
- Door-button render check after the CSS fix: on a BIN sheet both
  `sheet-report` and `sheet-clean` compute `display: none`; on a dirty
  pending sheet (GOV) `sheet-clean` computes `display: flex`.

Screenshots (re-shot after the fix, in `docs/plans/evidence/`):
`phase6-events-local.png`, `phase6-addbin-sheet.png`,
`phase6-new-bin-pin.png`, `phase6-markcleaned-door.png`,
`phase6-clean-sheet.png`.

**Two defects found and fixed during verification**

1. **`gov.js` used one error element for both sheets** — a refusal in the
   clean form painted onto the bin form's error line. Each sheet now has
   its own (`#gov-error` / `#clean-error`).
2. **Hidden `.btn`s still rendered** (the CSS fix above). All 40 scripted
   DOM checks had passed because `element.hidden` was true — the buttons
   only revealed themselves in the screenshots. This is why the phase
   gate includes eyes, not just assertions.

**Test-data lifecycle**

`data/` restored byte-for-byte (BIN S001 + DIRTY S002/S003 pending, 2
seeded events, 3 users, 0 photos — the U001 join, 45 points, E003, S004
bin and the S002 CLEANED state from the runs are all gone). The server
and headless Chrome were stopped (connection-refused probes on 8080), and
the temp Chrome profile, CDP driver scripts, the test JPEG and the
`/tmp` data snapshot were deleted.

## Gaps / notes for Phase 7

- No `config.txt`/API key on this machine — unchanged from Phase 5; the
  AI verdict paths remain verified against Java's exact reply strings
  only. Phase 7's `askAI` will hit the same `FALLBACK|` offline advice
  path in any local run, which the UI must show correctly.
- The trash logger's Type select offers the six values the C# client
  uses; Java accepts any text (`safeType` defaults to "General"), so the
  list is a convenience, not a rule.
- The impact report renders Java's three lines as separate rows by
  splitting on `|` (ApiServer replaces newlines with `|` and inner `|`
  with `/`); a report line containing `/` renders as Java wrote it.
- Role gating (bin tool, Mark-cleaned door, organizer panel) is
  presentation only and was verified as such: the buttons are absent for
  other roles, and Java's `UnauthorizedAccessException` replies are the
  authority behind them (exercised live in earlier phases' curl checks).
- The event sheet on the map and the Events page card show the same data
  from the same `/api/events` reply; the map's banner picks the soonest
  event, and the page sorts the same way — one ordering, two views.

## Next: Phase 7 — Eco, AI, and Profile pages

Profile card with the `points % 100` progress bar, leaderboard from
`/api/leaderboard`, the AI waste-sorting assistant with `FALLBACK|` shown
correctly, and the Me page's switch account. Awaiting user approval per
the plan's phase gates.
