# Phase 2 Checkpoint — App shell, styling, and session (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 2 of 8).
Branch: `feat/member4-frontend`.

## What was done

| File | Change |
| :--- | :--- |
| `frontend/web/index.html` | REWRITTEN (Phase 1 placeholder replaced wholesale) — phone-style shell: Welcome (hero photo + scrim), Sign-in, Register, Splash, and the 5-tab main app (Map/Events/Eco/AI/Me) with a bottom nav. Tabs 1–4 hold dashed-border "arrives in phase N" stubs; the Me tab holds a real profile card with facts + Switch account / Log out |
| `frontend/web/css/app.css` | NEW — the design system: jade/rust/brass/sea palette copied from the C# `Theme.cs` tokens, Palatino wordmark + Segoe UI body, cards, primary/quiet buttons, form fields, bottom nav with active pill, mobile-first responsive (no media queries needed: the 430 px column simply widens to full width under it), `prefers-reduced-motion` respected, visible focus outlines |
| `frontend/web/js/app.js` | NEW — hash router (tab switching, back/forward works, reload restores the tab), `KOB.session` (fields straight from `OK\|ROLE\|UserID\|Name\|Points\|Level\|Badge`, with `refresh()` for later phases), `KOB.store` (localStorage `kob.userId`, upper-cased, try/catch like the C# SessionStore), login via `GET /api/login`, register via `GET /api/register` + auto-login, logout clears store + session and returns to Welcome. Startup: remembered ID → splash → `login()` → app (a stale ID shows the backend's error on the Welcome screen) |
| `frontend/web/assets/hero.jpg` | NEW — copied from the WinForms app's `assets/hero.jpg` (the strait-at-dusk photo; the only photograph in the app, same as the C# Welcome) |

**Design note (frontend-design skill):** the system stays in one identity with the
C# client — the same Paper/Sea/Brass/Rust/Jade tokens, the poleng temple-cloth
checker as the one bold motif (splash screen band), Palatino for identity type.
`text/javascript` is what StaticServer sends for `.js`, so no MIME issues.

## Architecture hooks for later phases

- `KOB.pages = {}` — each tab can register `{ onShow: function }`
  (e.g. `KOB.pages.map = { onShow: MapPage.reloadAll }`); `KOB.showTab()` calls it.
- `KOB.fetchText(query)` — fetch wrapper that returns raw pipe text and converts
  network failure to `ERROR|Cannot connect to Java Backend. Please start Main.java first!`
  (never throws). **Phase 3 replaces the ad-hoc login/register calls in
  `app.js` with the full `js/api.js` ApiClient.**
- `KOB.fields / KOB.isOk / KOB.errorMessage` — pipe-protocol helpers used by `app.js`
  now and by `api.js` later; keep them in sync or move them to `api.js` in Phase 3
  and have `app.js` use `KOB.api`.
- `KOB.session.refresh()` exists and is what pages must call after point-changing
  actions (logTrash, reportDirty, joinEvent) — same pattern as the C# `Session.Refresh()`.
- Role gating for Phase 6 is presentation only: `KOB.session.isGov()` / `.isOrganizer()`.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/`. Register (any name, any role) to land in the app.

**Gotchas carried over from Phase 1:** start `Main` from the repo root (relative
web root); a stale server on 8080 answers with "No context found" — check
`netstat -ano | grep :8080` and kill the old PID first.

## Verified (real browser session, 430×860 and 360×740 viewports)

- Static serving: `/`, `/css/app.css`, `/js/app.js`, `/assets/hero.jpg` all 200
  with correct content types; `/api/pendingCount` still `OK|0`.
- Register "Kadek Webuji" (LOCAL) → reply `OK|U001|Registered successfully`,
  new-ID notice shown, auto-login lands on Map with header `Kadek Webuji · LOCAL`.
- Profile card echoes Java verbatim: U001 / LOCAL / Points 0 / Level 1 / Bali Scout
  (all values from `/api/login`, none computed in JS).
- Reload on `#me` → splash → session restored via stored `kob.userId` → Me tab
  re-rendered, hash and title intact. (The splash flash is too fast for a locator
  wait on localhost — verified by the final state, not by catching the splash.)
- Tab tour: Map/Events/Eco/AI/Me each switch page, set `aria-current` pill and hash.
- Log out → store cleared, hash reset, Welcome screen returns.
- Sign back in with `U001` → straight to Map. Wrong ID `U999` → red
  `User not found` (Java's message).
- Visual: hero photo + double scrim (white type legible), brass poleng band on
  splash, dashed phase stubs, active-nav pill — screenshots taken at 430 and
  360 px widths; mobile layout holds.
- Test data cleaned: `data/users.txt` deleted after verification (server writes
  it on first login/register); `data/` is back to only `photos/`. Server stopped.

## Known gaps / notes for Phase 3

- Only `login` and `register` are wired (session concerns); `js/api.js` adds the
  other 14 endpoints + photo POST/GET as one method each, then `app.js` should
  call through it instead of `KOB.fetchText` directly.
- The 5-second map refresh, Leaflet copy, and pending-count banner are Phase 4 —
  copy the vendored `frontend/KnightsOfBaliUI/web/leaflet/` into `frontend/web/leaflet/`.
- The IAB (in-app browser) localStorage survives `reload()`; a private-mode
  browser would silently skip "remember me" (store is try/catch-guarded).

## Next: Phase 3 — ApiClient (the pipe-protocol layer)

`frontend/web/js/api.js`: one fetch method per endpoint, all params URL-encoded,
`OK|/ERROR|/FALLBACK|/EMPTY` parsing, multi-line lists, network failure →
friendly banner text. Verify by calling every method from the browser console
against the running backend and comparing to `API_CONTRACT.md`.
Awaiting user approval per the plan's phase gates.
