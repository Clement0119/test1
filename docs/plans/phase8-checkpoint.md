# Phase 8 Checkpoint — End-to-end verification and docs (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 8 of 8 — the final
phase). Branch: `feat/member4-frontend`.

## What was done

The full end-to-end pass with the real Java backend running, plus the two
carry-overs from Phase 7 and one real bug the pass itself uncovered:

| File | Change |
| :--- | :--- |
| `frontend/web/js/app.js` | **Switch-account quirk fixed** (Phase 7's one open UX item): the "Switch account" handler no longer clears `location.hash`. Before, `location.hash = ""` fired a `hashchange`, and since the session was still logged in the router sent the user back to the Map tab instead of leaving the sign-in screen up. Now the hash stays on the current tab while the sign-in screen is shown; Log out (which clears the session first) owns the hash. Verified live: after clicking Switch account, the sign-in form stays up and the URL hash is unchanged |
| `frontend/web/index.html` + `js/events.js` | **Real bug found and fixed during the E2E pass**: two elements shared `id="report-send"` — the map's report sheet "Send report" button and the Events page's "Generate impact report" button. `getElementById` returns only the first, so `js/report.js` (loaded after `events.js`) bound its "open the dirty-spot report sheet" handler to the *organizer's* Generate-impact-report button: clicking it opened the map report sheet instead of the impact report, and `events.js`'s own handler was orphaned. Fixed by renaming the organizer pair to `impact-send` / `impact-body` (IDs and the two `getElementById` calls in `events.js`). Nothing else references the old IDs |
| `frontend/web/README.md` | NEW — the run guide the plan asked for: compile → start `Main` from the repo root (data/config are relative) → open `http://localhost:8080/`; seeded IDs, what `config.txt` does (and the offline behaviour without it), a map of the `frontend/web/` folder, and the thin-client rules the code follows. Served by the backend (HTTP 200) |

No backend, API, or contract change. No new dependency, no build tool.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/`. The full guide is `frontend/web/README.md`.

## Verified (live Java backend, IAB browser 430×860, real DOM events)

Every request below was real. `data/` was snapshotted before the session
and restored byte-for-byte after (`diff -r` clean; final state: 3 users,
3 spots, 2 events, 0 photos, 0 logs, 0 trash logs — the 4.5 kg test log
included).

**Build / static checks**

- `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
  → exit 0.
- `node --check` on all 9 JS files → all OK.
- `curl` on `/`, `/README.md` → HTTP 200 (the new run guide is served).

**Registration through every role**

- **LOCAL**: registered "Phase Eight Local" from the Welcome screen →
  Java issued `U004` (`LOCAL|U004|Phase Eight Local|0|1` in users.txt),
  auto-login landed on the Map with "Add a bin here" and the organizer
  panel absent — role gating correct in presentation.
  - Joined E001: seats went `0 / 20` → `1 / 20`, "19 places left".
  - Logged 4.5 kg Plastic: the page echoed Java's `OK|45|Level 1|Bali
    Scout` as "45 points · Level 1 · Bali Scout".
  - Eco tab re-read everything from `/api/login`: tally 45, progress
    sentence "45 of 100 points into level 1", leaderboard rank 2 of 4,
    nothing cached client-side.
- **ORGANIZER**: registered "Phase Eight Organizer" → `U005`, auto-login.
  - Created "Phase Eight River Sweep" (2026-12-15, 12 places) via the
    create form: the new card appeared with `0 / 12` seats, and Java
    credited the organizer's +50 HOST_EVENT (points 50 on the Me card).
  - **Impact report — this is where the duplicate-ID bug surfaced**:
    the first click opened the dirty-spot report sheet instead of
    generating the report. After the `impact-send` fix, the same click
    renders Java's three lines verbatim: "Total trash collected: 4.5
    kg", "Cleaned spots: 0", "Top volunteer: Org DesignCheck (100
    pts)". Evidence: `phase8-organizer-report.png`.
- **GOV**: registered "Phase Eight Gov" → `U006`; the pending banner
  appeared immediately ("2 reports need a government check") and the
  "Add a bin here" tool showed on the map.
- Every screen was also walked with the Phase 7 remembered GOV session
  on first load (Map pins/status/banner, Events, Eco, AI, Me) —
  reload restored the session through the splash path.
- **Switch-account fix verified**: Me tab → Switch account → the
  sign-in screen stays up (URL hash unchanged); the pre-fix behaviour
  (routing back to the Map tab) is gone. Log out still clears the
  session and returns to Welcome.

**Photo pipeline (re-confirmed)**

- `POST /api/photo` (raw JPEG bytes, 350-byte test image with valid
  magic bytes) → `OK|U006_…jpg`; file landed in `data/photos/`.
- `GET /api/verifyPhoto` → `FALLBACK|AI Sorter is currently offline…`
  (no `config.txt`/API key on this machine — the machine's only AI path,
  unchanged since Phase 5). The report is still allowed on unsure/
  fallback, exactly as the backend dictates.
- GUI path: map "Report a dirty spot here" → sheet at the tapped
  coordinates (`-8.61633, 115.35370 · draft pin`, area auto-filled
  "GIANYAR") → send without a photo → Java answered `OK|S004|Dirty
  spot reported`; the new GIANYAR pin appeared on the map within the
  5 s refresh and the banner counted up ("3 reports…", then "4").
- A photo-backed report (S005, KUTA) showed the photo in the detail
  sheet (`/api/photo?name=…` → 200 `image/jpeg`, `img` node present).
  Evidence: `phase8-reported-spot-sheet.png`.
- **Mark cleaned with proof**: the spot sheet's "Mark cleaned" opened
  the gov sheet; `cleanSpot` with the proof photo answered
  `OK|Spot marked CLEANED`; after the 5 s refresh the same sheet read
  "Cleaned spot · cleaned". Note: the IAB file chooser is
  capability-unsupported (same boundary as Codex), so the photo bytes
  for upload/verify/clean were exercised through the real HTTP
  endpoints while the sheet flow itself was driven by GUI clicks.
- File upload limit, magic-byte checks and the `UnverifiedEvidence`
  refusal for a "clean" verdict were not re-tested here — they are
  backend rules verified in Phase 5, and no backend code changed since.

**Offline behaviour**

- A page reload with the backend stopped cannot load the app at all —
  the backend serves the static files too (curl to `/` → connection
  refused; browser tab shows the network error page). This is the
  known architecture note from Phase 7: the friendly-banner path lives
  in the already-loaded app.
- With the app loaded and the backend then stopped:
  - Events tab: list replaced by the banner paragraph
    "ERROR|Cannot connect to Java Backend. Please start Main.java
    first!" — Java's exact message, no crash.
  - Map tab: status line switched to "Cannot reach the Java backend.
    Start Main.java, then reload." — pins stayed from the last
    refresh, no crash.
  - Eco tab: `#eco-error` visible with the exact friendly message;
    the profile card kept Java's last reported numbers.
  - AI tab: "Ask the AI" with the backend down → busy state, then the
    same friendly ERROR line shown on the page. Evidence:
    `phase8-offline-banner.png`.

**Environment notes during verification**

- A second backend instance (PID 8228, started from IntelliJ with
  `-javaagent:idea_rt.jar`, classpath `out/production/...`) was bound
  to port 8080 during the offline checks — my TaskStop had killed my
  own `java` but the IDE's instance kept serving, which briefly made
  "backend down" checks pass wrongly. It was stopped (Stop-Process
  8228) and the offline checks re-run against a genuinely dead port.
  If you are reading this from IntelliJ: that instance also wrote to
  the same `data/`, and it was the instance serving during the
  first reload test.
- Several IAB tabs wedged mid-session (clicks/screenshot/scroll timing
  out while DOM reads kept working); wedged tabs were closed and the
  flows re-driven in fresh tabs. Every result above comes from a
  working tab.
- Test artifacts (`phase8-test.jpg`, `/tmp` snapshot, U004/U005/U006,
  S004/S005, E003, the join, the trash log, both photos) were all
  removed — see the byte-for-byte restore note above. All of my browser
  tabs were closed and both of my server instances were stopped and
  verified dead. At the very end of the session a **new** backend
  appeared on port 8080 — an IntelliJ-launched run (PID 28604,
  `-javaagent:idea_rt.jar`) that I did not start; it is the user's own
  instance and was deliberately left running.

## Known gaps / notes for handoff

- **No `config.txt`/API key on this machine** — every AI surface
  (askAI, verifyPhoto) was verified against the `FALLBACK|`/unsure
  offline paths only, as in Phases 5–7. The `OK|` rendering paths are
  the same code minus the fallback class, and the verbatim-echo rule
  means live AI text renders the same way.
- **IAB file upload is capability-unsupported** (documented boundary
  of the in-app browser, same as Codex): the GUI file-chooser →
  upload flow was verified in Phase 5 before that boundary existed in
  this environment; this phase re-verified the same bytes through the
  real endpoints plus every sheet interaction by GUI. If a future
  environment provides a file-capable backend, the one thing worth
  re-driving is the report sheet's own "Choose File" control.
- **The leaderboard tint matches by name** (rows carry no user ID in
  the protocol) — a protocol limitation noted since Phase 7, not a
  bug.
- The impact-report duplicate-ID bug was found by this pass; any other
  duplicate-ID risk was swept (`grep` for all `id=` uses across
  index.html + JS) and none remain.

## Final state

The web frontend is complete: all 8 phases done, the plan's full scope
served at `http://localhost:8080/` by the Java backend, thin-client rules
intact throughout, with the run guide (`frontend/web/README.md`) and this
checkpoint as the handoff record. Evidence in `docs/plans/evidence/`:
`phase8-organizer-report.png`, `phase8-reported-spot-sheet.png`,
`phase8-offline-banner.png`.

## Post-phase addition: publishing to other devices (2026-12-07)

After the final gate, the server gained an opt-in LAN mode so the app can
be opened from phones on the same Wi-Fi:

- `backend/src/ApiServer.java`: `SERVER_HOST` is read from `config.txt`
  in `start()`. Absent/blank/unreadable → the safe default `localhost`
  (this machine only). `SERVER_HOST=0.0.0.0` binds all interfaces and
  prints the "other devices on the network" note. The reader never
  throws — a bad config can never accidentally expose the app.
- `config.example.txt` and `frontend/web/README.md`: the new step 5
  documents the setting, `ipconfig` for finding the PC's IP, and the
  no-passwords/plain-HTTP caution.

Verified: no config → binds `127.0.0.1` only (startup log + netstat);
`SERVER_HOST=0.0.0.0` → binds `0.0.0.0` (netstat) and the app + API
answer over the machine's real LAN IP (curl 200 / `OK|2`). Tests ran on
a port-8081 source copy so the user's IntelliJ instance on 8080 was
never touched (it was re-checked healthy before and after). The scratch
copy and its data were deleted; no config.txt exists in the repo.
