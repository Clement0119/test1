# Knights of Bali — Responsive UI Redesign Plan

> ## ⛔ DO NOT PUSH TO GITHUB
> **This branch/work is local only. Do not commit, do not push, do not open a PR.**
> No `git add`, no `git commit`, no `git push`, no merges. The repository remote must
> stay untouched until the owner explicitly says otherwise. This applies to this plan
> document and to every code change made under this plan.

**Status:** IMPLEMENTED 8 Dec 2026 — all five phases built and checked at 390 / 820 / 1440 px.
Verification notes and screenshots: `docs/plans/evidence/redesign-*.png`.
**Written:** 8 December 2026 · **Deadline:** 10 December 2026, 11:00 PM
**Scope:** `frontend/web/` only. No backend changes. No API changes.

---

## 1. Goal

Replace the current phone-only web client (`frontend/web/`, 4,484 lines of HTML/CSS/JS) with a
**new responsive product UI that works properly on phone, tablet and laptop**, keeps every button
wired to the live Java API, and looks good enough to demo to judges.

Explicit owner requirements:

1. Theme colour our choice, but clearly **sustainable** and **attractive**.
2. Must genuinely support **phone / tablet / laptop** — three layouts, not one stretched column.
3. Categories/tabs are ours to design; the outcome must be **attractive, professional, and every
   button functional**.
4. Design freedom: treated as if the existing UI and design docs do not exist. Start from zero
   visually.

Deliverable: a redesigned `frontend/web/` served at `http://localhost:8080/` by the existing
`StaticServer`, working against the existing Java backend.

---

## 2. Non-negotiable constraints

| # | Constraint | Source |
|---|---|---|
| 1 | **Thin client.** JS never computes points, levels, badges, seat counts or permissions — it renders Java's text verbatim. | `AGENTS.md`, `API_CONTRACT.md` |
| 2 | **No API changes.** No endpoint, parameter or response shape changes. `API_CONTRACT.md` untouched. | `AGENTS.md` |
| 3 | **No new libraries, no build step, no npm.** Vanilla HTML/CSS/JS. Leaflet stays the map. | `frontend/AGENTS.md` |
| 4 | **Backend stays pure Java** with the graded constraints intact (`backend/` is not edited at all). | `AI_HANDOFF.md` §5 |
| 5 | **Backend-down resilience.** Friendly banner, never a crash. | `frontend/AGENTS.md` |
| 6 | **Never commit `config.txt` or API keys.** | `AGENTS.md` |
| 7 | **Do not push to GitHub** (see banner above). | Owner, this session |

---

## 3. Design system

### 3.1 Concept — "Island at golden hour"

A premium travel product with a conscience: warm sand ground, deep marine authority, one energetic
lime accent, editorial serif headlines. Distinctly Balinese without cliché — the only folk motif is a
thin **poleng** (black-and-white temple check) hairline used as a divider and as the level-ring texture.

Explicitly **not**: another generic eco-green SaaS dashboard.

### 3.2 Colour tokens

| Token | Hex | Role |
| :--- | :--- | :--- |
| `--marine` | `#062C2A` | sidebar, hero scrim, primary text on light |
| `--marine-soft` | `#0B3A36` | elevated dark surfaces, hover |
| `--tide` | `#0E5C4F` | primary buttons, links |
| `--tide-hover` | `#12705F` | primary hover |
| `--jade` | `#1E9E72` | success, cleaned state, positive delta |
| `--lime` | `#C7F06B` | the single energy pop: progress arc, key figures, active state |
| `--sand` | `#F8F5ED` | page background |
| `--shell` | `#FFFFFF` | cards, sheets, bars |
| `--sand-deep` | `#EFEADF` | recessed wells, table stripes |
| `--brass` | `#C9A227` | badges, trophies, achievements only |
| `--coral` | `#D4553A` | dirty spots, destructive, errors |
| `--coral-tint` | `#FBEDE9` | error surfaces |
| `--jade-tint` | `#E7F4EC` | success surfaces |
| `--ink` | `#13201E` | body text |
| `--muted` | `#67736E` | secondary text |
| `--rule` | `#E3DED2` | hairlines |

Contrast: every text/background pair must meet **WCAG AA (4.5:1)**; `--lime` is only ever used
behind marine/ink text or as a graphic, never as text on white.

### 3.3 Type

- **Display:** `Fraunces` (variable serif) → fallback `"Iowan Old Style", Georgia, serif`
- **UI:** `Inter` → fallback `system-ui, "Segoe UI", sans-serif`
- Loaded from Google Fonts with `display=swap`; if the network is unavailable the fallbacks must be
  sized and spaced so the layout still reads correctly (verified with the font request blocked).
- Scale: 11 / 12.5 / 14 / 16 / 18 / 22 / 28 / 36 / 48 px. Display sizes use tight tracking
  (`-0.02em`) and `text-wrap: balance`. Numerals in stats use `font-variant-numeric: tabular-nums`.
- No all-caps words; small labels use 12.5px medium with `letter-spacing: 0.06em`.

### 3.4 Shape, spacing, motion

- Radii: 10px (inputs/chips), 16px (buttons/tiles), 20px (cards), 28px (sheets/modals), full (pills).
- Spacing scale: 4 / 8 / 12 / 16 / 20 / 24 / 32 / 48 / 64.
- Elevation: `0 1px 2px rgba(19,32,30,.05)`, `0 8px 24px rgba(19,32,30,.08)`,
  `0 24px 60px rgba(6,44,42,.18)` for sheets.
- Motion: 160ms `cubic-bezier(.2,.7,.3,1)`; hover = 1px lift + shadow; sheets slide; no parallax.
  All of it disabled under `@media (prefers-reduced-motion: reduce)`.
- Focus: 2px `--lime` ring with 2px offset on every interactive element.
- Icons: inline SVG, 1.8px stroke, 24px box, `currentColor`. No icon fonts.

---

## 4. Information architecture

The old app gave five flat tabs, with AI and Profile weighted equal to the map. New model —
**four destinations plus one contextual action**:

| # | Destination | Purpose | Data sources |
| :- | :--- | :--- | :--- |
| 01 | **Today** | Mission screen: level ring, impact strip, next cleanup, quick actions, GOV pending queue, recent activity | `/api/leaderboard`, `/api/spots`, `/api/events`, `/api/pendingCount` |
| 02 | **Island** | The living map: layered pins, filter chips, legend, spot sheets | `/api/spots`, `/api/events`, `/api/photo` |
| 03 | **Cleanups** | Discover / Hosting: join, create, log trash, impact report | `/api/events`, `/api/joinEvent`, `/api/createEvent`, `/api/logTrash`, `/api/report` |
| 04 | **Impact** | Personal record, badge, leaderboard | `/api/login`, `/api/leaderboard`, `/api/report` |

Global actions (not tabs):

- **Report** — the raised centre button in the mobile bar / full-width sidebar button on laptop.
  Opens the photo → AI-verify → file flow (`/api/photo`, `/api/verifyPhoto`, `/api/reportDirty`).
- **AI Sorter** — a utility *sheet*, reachable from a "Ask the sorter" pill on Today, from every spot
  sheet, and from a keyboard shortcut. (`/api/askAI`)
- **Profile** — avatar menu top-right: identity, role, switch account, log out.

Reasoning: Report and AI are things you *reach for*, not places you *live*. Freeing those tab slots
is what makes a 4-destination app possible on a phone bottom bar.

---

## 5. Layouts per breakpoint

### 5.1 Phone — `< 640px`

- Sticky glass header: greeting + points pill + avatar.
- Single column, 20px gutters, cards stacked with 16px gaps.
- **Bottom bar:** 4 destinations as icon+label, with a raised coral **Report** button in the centre.
- Sheets: full-width, slide up, 24px top radius, grab handle, drag-to-dismiss.
- Chips: one horizontally scrolling row, edge-faded.
- Safe-area padding for the home indicator.

### 5.2 Tablet — `640px – 1023px`

- Left **icon rail (84px)**, labels on hover/focus, Report pinned at rail bottom.
- Two columns where they earn it: Island = map + spot list (380px); Cleanups = list + detail;
  Impact = trophy card + leaderboard side by side.
- Sheets become centred modals (max 520px) with a scrim.
- Impact strip becomes 4-up; Today becomes a 2-column card grid.

### 5.3 Laptop — `≥ 1024px`

- **Sidebar 260px:** wordmark, 4 nav items with live counts, user card with level ring, AI shortcut,
  full-width Report button.
- **Main:** fluid, `max-width: 1200px`, generous 32–48px padding.
- **Right rail 340px:** Island pulse (3 stats), leaderboard top 5, next cleanup card.
- Island map fills the remaining viewport height with floating glass panels (search, chips, legend).
- Sheets become right-side drawers (420px) sliding in with a scrim.
- Hero-level typography: 48px display headline on Today and Welcome.

---

## 6. Screen specification

### 6.1 Welcome / Sign in / Register

Split screen on laptop (55% hero photo / 45% form card), stacked on phone.

- Hero: existing `assets/hero.jpg`, marine gradient scrim, wordmark in display serif, promise line,
  poleng hairline, and a 3-step "How it works" strip (Report → Verify → Clean).
- Form card: glass on dark, white on light. Floating labels, inline validation, 6px password hint.
- Register shows Java's issued User ID in a brass-bordered notice — the one place brass appears here.
- Friendly, human copy; errors shown with Java's message verbatim.

### 6.2 Today

1. **Greeting band** — "Good morning, Kadek" + role chip + level ring (lime arc, `points % 100`,
   with Java's level/badge inside).
2. **Impact strip** — 4 tiles: trash logged kg · spots cleaned · volunteers · cleanups open.
   Counts derived from list endpoints are labelled as island activity; points/level/badge always
   come from Java.
3. **Next cleanup** — feature card: date chip, area, seat meter, Join.
4. **Quick actions** — 2×2 tiles: Report a spot · Find a cleanup · Ask the sorter · My impact.
5. **Needs verification** — GOV only: pending count card, jumps to Island filtered to dirty.
6. **Recent activity** — last 5 spots/events as a compact feed.

New file: `js/home.js` (read-only calls only).

### 6.3 Island (map)

- Full-bleed Leaflet, floating **search + filter chips** (All · Dirty · Bins · Cleanups), colour
  legend, and a live status line.
- Pins scaled by type; dirty = coral, bin = jade, cleanup = brass.
- Spot sheet: title, area, meta, photo, actions. Dirty spots show "Ask the sorter" and (GOV) "Mark
  cleaned"; bin spots show photos/directions.
- Report FAB (phone) / sidebar button anchors the draft pin at map centre.
- GOV add-bin and pick-centre flows keep their existing behaviour and tool buttons.

### 6.4 Cleanups

- Segmented control: **Discover** / **Hosting** (Hosting visible to organizers only).
- Cards: date chip, title, category, area, seat meter `12/20` with a jade fill, Join button that
  shows `EventFullException` / `DuplicateJoinException` messages honestly.
- Trash logger: compact card — cleanup, type, weight → Java's `points | level | badge` echoed in
  display serif.
- Hosting: Create cleanup button (opens the existing create sheet), Generate impact report, report body.

### 6.5 Impact

- Trophy card: badge in brass, level ring, role, points total.
- Leaderboard: responsive table on laptop/tablet (rank, name, role, level, points; top 3 get brass
  rank chips), stacked rows on phone.
- Organizer: impact report panel.
- No invented derived metrics — everything traceable to an endpoint field.

### 6.6 AI Sorter (sheet)

Item input + 4 example chips ("oily banana leaf", "PET bottle", "battery", "food wrapper").
Result card with a bin colour swatch, the advice text, and an explicit **"Offline guidance"** label
when Java replies `FALLBACK|`. Loading state acknowledges the ~30s worst case.

### 6.7 Profile (sheet)

Name, User ID, role, points, level, badge, Switch account, Log out.

---

## 7. File plan

### Rewritten

| File | Notes |
| :--- | :--- |
| `frontend/web/index.html` | New shell, new sections, **existing DOM ids preserved** (see §8) |
| `frontend/web/css/app.css` | Tokens, reset, type, buttons, inputs, chips, cards, utilities |
| `frontend/web/css/layout.css` | **New** — the three breakpoint shells, nav, sidebars, sheets/drawers |
| `frontend/web/css/map.css` | Map chrome, floating panels, legend, pin styling |
| `frontend/web/css/events.css` | Cleanup cards, seat meter, trash logger, hosting panel |
| `frontend/web/css/eco.css` | Impact, level ring, leaderboard, Today, AI, profile |

### Added

| File | Notes |
| :--- | :--- |
| `frontend/web/js/home.js` | Today screen: read-only calls, renders Java's text |
| `frontend/web/js/ui.js` | **New, small** — tab/nav plumbing, sheet + drawer controller, toast |

### Touched minimally

| File | Change |
| :--- | :--- |
| `frontend/web/js/app.js` | Point tab routing at the new nav markup; keep session logic identical |
| `frontend/web/js/ai.js` | Render into the new AI sheet instead of a tab page |

### Untouched

`js/api.js`, `js/map.js`, `js/report.js`, `js/gov.js`, `js/events.js`, `js/eco.js`,
`js/profile.js`, `js/sync.js`, `assets/**`, and the whole `backend/`.

---

## 8. DOM contract (must be preserved)

Because the API layer, report flow, gov tools and events logic are tied to specific element ids,
these ids are kept as-is even though the markup around them is new:

```
Auth      screen-welcome, screen-signin, screen-register, screen-splash
          form-signin, signin-id, signin-password, signin-error
          form-register, register-name, register-role, register-password,
          register-newid, register-error, register-success, welcome-problem
Shell     screen-app, tab-title, head-user, pages, navbar
Map       page-map, map, map-banner, banner-title, banner-sub, banner-go,
          map-status, map-pending, map-recentre, map-browse, map-pick,
          map-locate, map-addbin, map-pick-note, map-fab, map-empty,
          map-sheet, sheet-close, sheet-title, sheet-meta, sheet-photo,
          sheet-photo-note, sheet-note, sheet-report, sheet-clean, sheet-dir
Report    report-sheet, report-close, report-where, report-file, photo-preview,
          report-area, report-desc, report-verdict, verdict-word, verdict-detail,
          report-status, report-error, report-send
Gov       bin-sheet, bin-close, bin-where, bin-area, bin-desc, bin-bins,
          gov-error, bin-send, clean-sheet, clean-close, clean-title,
          clean-file, clean-preview, clean-photo-name, gov-status,
          clean-error, clean-send
Events    page-events, events-error, events-list, events-empty,
          log-event, log-type, log-weight, log-send, log-error,
          log-gain, log-gain-points, log-gain-meta,
          organizer-panel, create-open, impact-send, impact-body,
          create-sheet, create-close, create-where, create-pick,
          create-title, create-date, create-cap, create-error, create-send
Impact    page-eco, eco-error, eco-heading, eco-role, eco-tally, eco-bar,
          eco-bar-note, eco-level, eco-badge, eco-board, board-empty
AI        page-ai, ai-item, ai-send, ai-wait, ai-answer, ai-answer-word,
          ai-answer-text, ai-error
Profile   page-me, me-status, me-name, me-id, me-role, me-points,
          me-level, me-badge, btn-switch, btn-logout
```

New ids (`home-*`, `aisorter-*`, `profile-sheet`, `nav-report`, `right-rail`) are additive only.

---

## 9. Execution phases

Each phase ends with a real check and a short report. Phases are ordered so the app is runnable and
demo-able from Phase 2 onward.

### Phase 1 — Design tokens and shell
- `css/app.css` rewritten (tokens, type, buttons, inputs, cards), `css/layout.css` added.
- `index.html` restructured into: sidebar / main / right rail / bottom bar / sheet layer.
- Auth screens rebuilt on the new system.
- **Verify:** backend compiled and running; `http://localhost:8080/` serves; register a user, land in
  the app, reload keeps the session, log out returns to Welcome.

### Phase 2 — Navigation, Today, and the sheet controller
- `js/ui.js`: tab routing, sheet/drawer open-close, focus trap, Escape, scroll lock.
- `js/home.js`: Today screen against read-only endpoints.
- `js/app.js` routing pointed at the new nav.
- **Verify:** all four destinations switch cleanly at all three widths; sheets open/close by mouse,
  touch and Escape; Today shows real values with the backend up and the friendly banner with it down.

### Phase 3 — Island
- `css/map.css` rewritten; map page restructured; chips, legend, floating panels.
- **Verify:** pins render and refresh, a pin opens with its photo, chips filter, GOV tools appear only
  for GOV; centring/recentre/browse/locate still work.

### Phase 4 — Cleanups and Impact
- `css/events.css`, `css/eco.css` rewritten; segmented control, cards, seat meters, leaderboard table.
- **Verify:** join an event (`OK`), join twice (`DuplicateJoinException`), log 4.5 kg (`45` points
  echoed), organizer creates + generates a report, non-organizer sees no hosting controls.

### Phase 5 — AI sheet, Profile, and cross-width polish
- AI moved into a sheet; profile sheet; keyboard shortcut; reduced-motion and focus pass.
- **Verify:** AI returns advice (or `FALLBACK` with no key), offline banner path, then a full pass at
  360 / 768 / 1440 px with the console checked for errors.

---

## 10. Verification

Local checks only, on this machine, with the backend running:

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main
java -cp backend/out SmokeTest
```

Then the browser at `http://localhost:8080/` checked at **360px, 768px and 1440px**, plus a console
error check and the role flows above.

I will report exactly what passed, what failed, and anything I could not test (for example a
full-scale photo/AI check if no `config.txt` key is present). I will not claim a screen "looks right"
without having rendered it.

---

## 11. Risks and mitigations

| Risk | Mitigation |
| :--- | :--- |
| Rewriting `index.html` breaks the 9 existing JS files | §8 DOM contract; keep ids, verify every flow per phase |
| Google Fonts blocked offline | Robust local fallbacks, layout verified with the request blocked |
| Map tiles unavailable | Leaflet still draws pins; explicit offline notice (never a blank box) |
| Redesign creep into backend/API | Out of scope by definition; nothing under `backend/` is edited |
| Time pressure (2 days to deadline) | Phase 1–2 alone is a shippable, attractive app; 3–5 add depth |
| Demo runs on a fresh `data/` folder with no users | The empty states are designed and must read well, not just the populated ones |

---

## 12. Out of scope

- Any change to `backend/`, `API_CONTRACT.md`, the C# client, or the API itself.
- New libraries, frameworks, bundlers or npm.
- Auth/accounts beyond what the Java backend already provides.
- Deployment, hosting, or CI.
- **Any git commit or push.**
