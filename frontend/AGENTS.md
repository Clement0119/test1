# Frontend Agent Instructions (Web App — Knights of Bali / Subak)

Applies to all files under `frontend/`. The C# desktop GUI was removed on
2026-12-08; `frontend/web/` is the only frontend.

## 1. Core Architecture Rules (Thin Client)
- **Stack:** plain HTML + CSS + vanilla JavaScript in `frontend/web/`, served by
  Java's `StaticServer` at `http://localhost:8080/`. No build step, no npm.
  Leaflet is vendored in `assets/leaflet/`.
- **Zero Business Logic:** NEVER compute points, levels, badges, tiers, event
  capacity or permissions in JS. Every action calls Java through the single
  shared `js/api.js` (`KOB.api.*`), one method per endpoint in `API_CONTRACT.md`.
- **Storage:** `localStorage` holds only the session token, the cached profile
  and the chosen interface language. Everything else lives in Java (favorite
  events too: `data/favorites.txt`).
- **Service worker exception:** `sw.js` may keep the app shell and the last
  replies of the read-only endpoints (events, leaderboard, spots, tiers, me,
  favorites, pendingCount, photo) in Cache Storage, so the installed app
  opens offline. It is a read-only copy marked `X-KOB-Offline: 1`; it never
  queues or replays state-changing calls, and logout clears it
  (`KOB.pwa.clearData()`). Bump `VERSION` in `sw.js` when the shell file
  list changes.
- **Role-Based UI + Backend Enforcement:** show role-specific controls (Add bin
  and Mark cleaned for `GOV`; Add event for `ORGANIZER`) AND always show Java's
  `ERROR|...` message cleanly so custom exceptions can be demonstrated live.
- **Offline resilience:** if Java is down, `api.js` resolves to
  `ERROR|Cannot connect to Java Backend. Please start Main.java first!`; pages
  show it without crashing.

## 2. Screens
Welcome / Sign in / Create account, Map (island view + Leaflet detail map,
regency sidebar with the Trash/Bins switch, report with photo + AI
description, AI waste sorter), Events (poster tickets, details dialog,
favorites), Profile (profile picture, daily streak, tier badge),
Leaderboard (podium). The top bar holds the avatar menu and language picker on the
left, the tabs, and the Subak logo at the right edge.

## 3. Languages
All interface text goes through `js/i18n.js`. The English text is the key:
static text and placeholder/aria-label/title/alt values are translated
automatically, built sentences use `KOB.t("{n} pts", { n: 5 })`, and user
content sits inside `translate="no"`. Supported: English (`en`), Bahasa
Melayu (`ms`), 中文 (`zh`), தமிழ் (`ta`). Add every new English string with
its ms/zh/ta translations to `js/i18n-strings.js`. Java error messages stay
in English.

## 4. Query Encoding & Parsing
- URL-encode every value with `encodeURIComponent` (done inside `api.js`).
- Parse replies with `KOB.isOk`, `KOB.isFallback`, `KOB.errorMessage`, `KOB.lines`.

## 5. Verification
1. Start the backend (`java -cp backend/out Main`), open `http://localhost:8080/`,
   and check every screen with live data in all four languages.
2. Stop the backend, click a button, confirm the friendly offline message.
3. Trigger invalid actions (negative weight, missing photo) and confirm Java's
   `ERROR|...` message displays cleanly.
4. Check phone (< 600px), tablet and desktop widths.
