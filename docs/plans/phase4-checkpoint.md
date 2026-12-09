# Phase 4 Checkpoint — Map page (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 4 of 8).
Branch: `feat/member4-frontend`.

## What was done

Phase 4's code (map.js, map.css, the map markup in index.html, the vendored
`assets/leaflet/`) was already in the working tree from the previous session;
this session owed the **formal phase-gate verification** and it delivered that,
plus one defect fix found during testing.

| File | Change |
| :--- | :--- |
| `frontend/web/js/map.js` | FIXED — `render()` no longer resets `browseAt` to −1 on every 5 s auto-refresh. The "Next spot" browse button now resumes where the person left off instead of always restarting at the first pin; the index is only cleared when the pin list itself empties |

No other code changed in Phase 4. The page was reviewed against the
frontend-design skill: the map-app pattern (light full-bleed map, floating
banner/status/controls/FAB, bottom sheet, circular colour-coded pins) is
deliberate and holds up — no further design changes were needed this phase.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/`, sign in (seeded users: U001 LOCAL, U002
ORGANIZER, U003 GOV — or register your own). The map is the landing tab.

## Verified (real browser session, 430×860 viewport, live Java backend)

**The three phase-gate checks from the plan, all passed:**

1. **Pins appear and refresh** — the 5 seeded records (KUTA bin, SANUR + CANGGU
   dirty, Sunrise Beach Sweep + Coral Reef Cleanup events) all drew pins as
   accessible buttons; the status line's "updated HH:MM" stamp ticked forward
   every 5 s across many refresh cycles (11:20 → 11:34), proving the poll
   loop kept hitting `/api/spots` + `/api/events`.
2. **Detail sheet shows a real photo** — the SANUR pin opens the sheet; the
   `<img>` requests `/api/photo?name=…`, and with a real JPEG behind it the
   photo renders between the meta and description lines (screenshot evidence
   captured). A broken/undecodable photo correctly triggers the `onerror`
   fallback line "Photo unavailable — it is not in the photo store any more."
   — that path was verified incidentally with a 22-byte truncated JPEG before
   the real one was swapped in.
3. **GOV pending banner** — signing in as the GOV user shows "2 reports need
   a government check", matching `/api/pendingCount` → `OK|2` exactly. The
   banner hides while the backend is down and returns on recovery.

**Additional checks that passed:**

- Banner arrow opens the next-cleanup event sheet ("Sunrise Beach Sweep ·
  Cleanup event · 0 / 20 joined · 2026-12-08") and pans to it.
- "Next spot" browse button steps KUTA → SANUR across a 5 s refresh (this is
  the fixed defect — before the fix it always restarted at KUTA).
- Tap-to-place draft pin: tapping map background opens the "Location picked"
  sheet with coordinates and a draft pin circle.
- Offline: backend killed while the page stayed open → status flips to
  "Cannot reach the Java backend. Start Main.java, then reload.", GOV banner
  hides, no crash; backend restarted → next poll recovers live counts and the
  banner. Same behaviour as the C# client convention.
- Keyboard: pins are real tabbable buttons with titles (Leaflet
  `keyboard: true`), and the sheet close button is an accessible button.

**Test data lifecycle:** the SANUR spot's photo was seeded by copying
`frontend/web/assets/hero.jpg` into `data/photos/` and pointing S002's photo
field at it (spots.txt is only read at server startup — the server was
restarted to reload it). After verification everything was removed: photos
deleted, S002's photo field cleared back to empty, server stopped. `data/`
is back to the pre-session state.

**Screenshot evidence** (populated map, GOV banner, SANUR sheet with photo,
offline banner) was captured and reviewed during the session via the
in-app browser.

## Known gaps / notes for Phase 5

- The FAB and the draft-pin sheet are placeholders by design — the photo
  upload → `verifyPhoto` (~38 s AI wait) → `reportDirty` flow is Phase 5.
- Pin clicking in a headless browser works via the accessibility tree, but
  overlapping pins at identical coordinates are only clickable for the top
  marker (Leaflet behaviour; test data no longer has overlaps).
- `verifyPhoto`'s ~38 s wait needs the Phase 5 UI to handle it gracefully;
  the API layer already budgets a 90 s timeout.
- Playwright `click()` on this app timed out intermittently in the headless
  environment even for well-formed locators; DOM-CUA node-id clicks were the
  reliable driver. This is a test-harness quirk, not an app defect — real
  pointer clicks (CUA) worked fine on banner, sheet close, and map taps.

## Next: Phase 5 — Photo upload, AI verification, dirty-spot reporting

Awaiting user approval per the plan's phase gates.
