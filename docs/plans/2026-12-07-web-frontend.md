# Knights of Bali Web App (HTML/CSS/JS) — Phased Implementation Plan

**What this builds:** a browser frontend for the Knights of Bali Java backend, served from the Java server itself at `http://localhost:8080/` (no CORS problems, single-command demo), covering the full app scope, living at `frontend/web/` alongside the untouched WinForms app.

**Context found while exploring:** the Java `ApiServer` speaks a plain-text pipe protocol (`OK|…`, `ERROR|…`, `FALLBACK|…`, always HTTP 200); the existing WinForms frontend is a phone-style 5-tab app; a vendored Leaflet 1.9.4 map already exists in the WinForms `web/` folder and will be copied for reuse.

**Ground rules for every phase (from AGENTS.md / API_CONTRACT.md):**
- Thin client only — JS never computes points, levels, badges, capacity, or permissions; it renders Java's text verbatim.
- All endpoints are GET with URL-encoded params except `POST /api/photo` (raw jpg/png bytes, ≤5 MB).
- Backend-down shows a friendly banner (same convention as the C# client), never a crash.
- No build tools, no npm — pure HTML/CSS/vanilla JS.
- Never commit `config.txt` or API keys.

**Execution style (per your request):** work is split into 8 small phases. After each phase I stop, report what was done and how it was verified, and **wait for your approval** before starting the next phase. You can request changes at each gate.

---

## Phase 1 — Backend serves the web app
- New `backend/src/StaticServer.java` (~80 lines): a static-file `HttpHandler` registered in `ApiServer` at the root context, serving files from `frontend/web/` at `http://localhost:8080/`, with correct content types for `.html/.css/.js/.png/.jpg/.svg` and safe path handling (no `..` traversal).
- Add a short "Web frontend" note to `API_CONTRACT.md` (no endpoint or response-shape changes — only the docs gain a paragraph).
- **Verify:** start `java -cp backend/out Main`, open `http://localhost:8080/` in a browser, confirm a placeholder `index.html` is served; confirm all 16 API endpoints still respond exactly as before.

## Phase 2 — App shell, styling, and session
- `frontend/web/index.html`: phone-style centered app shell with a bottom nav bar (5 tabs: Map, Events, Eco, AI, Profile), plus Welcome / Sign-in / Register screens.
- `frontend/web/css/app.css`: the design system — jade/rust/brass palette matching the existing map-pin colors, cards, buttons, forms, mobile-first responsive.
- `frontend/web/js/app.js`: page router (tab switching) + session storage (`localStorage` holds userId/role/name), login via `GET /api/login`, register via `GET /api/register` with auto-login, logout.
- **Verify:** in the browser — register a new user, land in the app, reload keeps the session, log out returns to Welcome.

## Phase 3 — ApiClient (the pipe-protocol layer)
- `frontend/web/js/api.js`: one `fetch`-based method per endpoint, all params URL-encoded; parses the `OK|/ERROR|/FALLBACK|/EMPTY` conventions and multi-line lists; any network failure returns the exact friendly message `ERROR|Cannot connect to Java Backend. Please start Main.java first!` instead of throwing.
- **Verify:** call every method from the browser console against the running backend and confirm replies match `API_CONTRACT.md` (spot-check login, spots, events, leaderboard, askAI, pendingCount, and an intentional error like joining a full event).

## Phase 4 — Map page
- `frontend/web/js/map.js` + copy the vendored `leaflet/` folder from the WinForms app: pins for dirty (rust), bin (jade), and event (brass) spots, refreshed every 5 s from `/api/spots` + `/api/events`; click a pin for a detail sheet with photo and directions link; tap-to-place marker for reporting; GOV-only pending-spots banner via `/api/pendingCount`; approximate pin placement by area name when coordinates are `0|0` (reusing the 24-area lookup approach).
- **Verify:** in the browser — pins appear and refresh, detail sheet shows a real photo from `/api/photo?name=…`, the banner shows the correct pending count for a GOV login.

## Phase 5 — Photo upload, AI verification, and dirty-spot reporting
- File input → read bytes → `POST /api/photo?userId=…` → `GET /api/verifyPhoto` (shows verdict rubbish/clean/unsure with the wait handled gracefully — the AI call can take ~38 s) → on rubbish verdict, `GET /api/reportDirty` with photo and tapped coordinates; a "clean" verdict blocks the report exactly as the backend dictates.
- **Verify:** in the browser — upload a real rubbish photo, see the verdict, submit the report, watch the new pin appear on the map; upload a clean photo and confirm the report is refused with the backend's `UnverifiedEvidenceException` message.

## Phase 6 — Gov actions and Events page
- Gov tools on the map: "Add Bin" form (area, description, bin count, tapped location) via `/api/addBin`; "Mark Cleaned" with required photo proof via `/api/photo` + `/api/cleanSpot`.
- `frontend/web/js/events.js`: event cards with seats (`12/20`), Join button with full/duplicate error surfacing, organizer-only Create Event form (map-picked location), trash Type+Weight logger via `/api/logTrash` showing Java's returned points/level/badge, organizer impact report via `/api/report`.
- **Verify:** in the browser — as GOV add a bin and clean a pending spot; as LOCAL join an event, log 4.5 kg plastic, see `45` points echoed; as ORGANIZER create an event and generate the impact report; as a non-organizer confirm create/report buttons are absent (role gating is presentation only — the backend remains the authority).

## Phase 7 — Eco, AI, and Profile pages
- `frontend/web/js/eco.js`: profile card (name, role, points, `points % 100` progress bar, level, badge — values echoed from Java) + leaderboard from `/api/leaderboard`.
- `frontend/web/js/ai.js`: waste item input → `/api/askAI` advice, with `FALLBACK|` offline advice shown correctly.
- `frontend/web/js/profile.js`: identity, switch account, log out.
- **Verify:** in the browser — the progress bar matches Java's points (e.g. 45/100), the leaderboard lists seeded users in rank order, the AI tab returns sorting advice (or the fallback text with the key absent).

## Phase 8 — End-to-end verification and docs
- Full pass with the real Java backend running: fresh user registration through every role (LOCAL, TOURIST, GOV, ORGANIZER), every screen exercised, offline behavior checked by stopping the backend (friendly banner, no crash), photo pipeline re-confirmed.
- A short `frontend/web/README.md` run guide (compile → run Main → open `http://localhost:8080/`).
- Verification evidence collected via the verification-before-completion skill before any "done" claim.
- **Verify:** final report to you with what passed and any known gaps, at the last approval gate.

---

**After each phase I pause for your approval.** Phases are ordered so the app is demo-able from Phase 2 onward and every phase is verifiable in the browser in minutes.

The detailed per-task plan document (writing-plans skill format) will be saved to `docs/plans/2026-12-07-web-frontend.md` in the repo during Phase 1 so it travels with the code.