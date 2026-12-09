# Phase 7 Checkpoint — Eco, AI, and Profile pages (2026-12-07)

Handoff record for the Knights of Bali web frontend
(plan: `docs/plans/2026-12-07-web-frontend.md`, phase 7 of 8).
Branch: `feat/member4-frontend`.

## What was done

The last three tab pages, all behind the same thin-client rules as every
other phase:

| File | Change |
| :--- | :--- |
| `frontend/web/js/eco.js` | NEW — the Eco page. **Profile card**: name, role, the points tally in the display serif, the `points % 100` progress bar, level and badge — every value echoed from `/api/login`, re-read on every tab open so a bag logged on the Events page shows up here without a reload. The bar fill is the remainder of Java's own `(points / 100) + 1` level rule; the sentence under it ("45 of 100 points into level 2 — the next 100 makes level 3") is derived from the same numbers Java reported, never counted forward locally. **Leaderboard**: `/api/leaderboard` rows rendered in Java's rank order — rank and points in the serif voice, name and role between, level and badge as the quiet second line; the signed-in volunteer's row carries the jade tint (rows carry no user ID, so the match is by the name Java reported at login). Backend down: the friendly banner line (`eco-error`), never a crash |
| `frontend/web/js/ai.js` | NEW — the AI page. One question (waste item) → `/api/askAI` (90 s timeout, like the C# client) → the answer rendered verbatim in the serif speaking voice. `OK|advice` shows jade-barred under "Sorting advice"; `FALLBACK|offline advice` shows brass-barred under "Offline Bali rule" so nobody mistakes the offline text for a live AI verdict. The wait is said plainly ("Asking the AI… it can take up to half a minute"); empty input is refused client-side with a one-line message (the only local check, matching the other pages' pattern for blank fields) |
| `frontend/web/js/profile.js` | NEW — the Me page. The Phase 2 card is unchanged in shape; Phase 7 adds the re-check: every tab open re-reads `/api/login` and re-renders through `KOB.renderUser()`, so points/level/badge can never drift stale. A failed re-check (backend down, ID vanished) shows Java's message in `me-status`, the same banner convention as everywhere else. Switch account and Log out stay bound in `app.js`'s `bindMain` |
| `frontend/web/css/eco.css` | NEW — the three pages' styling: the tally + hairline progress track, the leaderboard table of record, the AI answer panel (jade/brass barred), the Me card's two-button row |
| `frontend/web/index.html` | The Eco and AI stubs replaced with the real pages; the Me card gains the `me-status` line and the two buttons sit side by side; `eco.css` link + three script tags added |

No backend, API, or contract change. No new dependency, no build tool.

## Design notes (frontend-design skill)

- **Three quiet pages, three serif numbers.** Each page spends its boldness
  in exactly one place: Eco's points tally above a hairline progress track,
  the leaderboard's rank-and-points voice, and the AI answer as the page's
  one serif speaking block. Everything around them is the shared reading-
  column language (square corners, hairlines, white cards).
- **The bar is a record, not a decoration.** It fills with the remainder of
  Java's own level rule, and the sentence under it says exactly what the
  next 100 points make — the island's arithmetic, visible.
- **The offline rule is honest.** When Java answers `FALLBACK|`, the panel
  switches to brass with the label "Offline Bali rule" — the advice is
  still shown verbatim, but nobody mistakes it for a live AI verdict.
- **The leaderboard is a table of record, not a stack of chips.** Hairline
  rows, values in the serif voice, the signed-in volunteer's row tinted
  jade — the one row that is theirs.

## How to run

From the repo root (`WIX1002-Knights-of-Bali`):

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
java -cp backend/out Main        # working dir MUST be repo root
```

Open `http://localhost:8080/` and sign in (`U001` LOCAL, `U002` ORGANIZER,
`U003` GOV — or register). **Eco tab**: the card, the bar, the
leaderboard. **AI tab**: type an item (e.g. "oily banana leaf") and press
Enter — without `config.txt` the offline Bali rule shows. **Me tab**:
identity re-checked on every open; Log out returns to Welcome.

## Verified (live Java backend, IAB browser 430×860, real DOM events)

Every request below was real; `data/` was snapshotted before the session
and restored byte-for-byte after.

**Build / static checks**

- `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java` → exit 0.
- `node --check` on all 9 JS files (incl. the new `eco.js`, `ai.js`,
  `profile.js`) → all OK.
- `curl` on `/`, `/js/eco.js`, `/js/ai.js`, `/js/profile.js`,
  `/css/eco.css` → all HTTP 200 (the StaticServer serves the new files).

**LOCAL (`U001`) — Eco page**

- Signed in, tally read **45** eco points, level 1, badge Bali Scout,
  progress bar `style="width: 45%"` and `aria-valuenow="45"` — exactly
  Java's `points % 100` after `OK|45|Level 1|Bali Scout` (4.5 kg plastic).
- Leaderboard: 3 seeded users in Java's rank order (Org 100, Kadek 45,
  Gov 0), the signed-in row jade-tinted.
- After a second `logTrash` (10 kg organic = 100 pts → 145 total, level 2),
  reopening the Eco tab re-read from `/api/login`: tally **145**, level
  **2**, bar **45%** again ("45 of 100 points into level 2 — the next 100
  makes level 3"), leaderboard re-sorted with U001 at rank 1 — all from
  Java, nothing cached.

**AI page**

- "oily banana leaf" → Enter → the answer rendered in the serif voice with
  the label "Offline Bali rule" (brass-barred) — Java's exact
  `FALLBACK|AI Sorter is currently offline. General Bali Rule: …` text,
  verbatim, no truncation.
- Empty input → "Type the item you are holding, e.g. oily banana leaf."
  shown inline; the button disabled during the wait.

**Me page**

- Identity re-read on every open: after the extra points, the Me card
  showed 145 / level 2 (matching `/api/login`), User ID U001, role LOCAL,
  badge Bali Scout.
- Reload keeps the remembered session (localStorage → splash → Me tab
  via `#me` deep link).
- Log out → Welcome screen, session cleared.

**Offline behavior**

- With the backend stopped, the app cannot even load (the backend serves
  the static files too) — the same architecture note as earlier phases;
  the stale-session + friendly-banner path was verified live in Phase 4's
  offline checks and is unchanged by this phase.

Screenshots (in `docs/plans/evidence/`): `phase7-eco-local.png`,
`phase7-ai-fallback.png`, `phase7-me-page.png`.

**Environment notes during verification**

- A second backend instance (started by the user, PID 7160/2724, before
  this session) was bound to port 8080 while my own server also ran; both
  stopped during the session (the user's around 4:58–4:59 PM, mine stopped
  by me after verification). No listener remains on 8080.
- The user's instance made unrelated requests during my session
  (`register` U004–U006 "Wayan Gov"/"Putu Organizer"/"Kadek Local",
  `addBin` refused for a non-GOV user, `reportDirty` creating S004) —
  these landed in `data/` and were all removed by the byte-for-byte
  restore (final state: 3 users, 3 spots, 2 events, 0 photos, 0 logs —
  verified with `diff -r` against the pre-session snapshot).

**A pre-existing quirk observed (not introduced by this phase)**

- "Switch account" on the Me page clears the hash to `#` and shows the
  sign-in screen, but the resulting `hashchange` event routes back to
  `showTab("map")` because the session is still logged in — the click
  lands on the Map tab instead of the sign-in form (the URL shows `#`).
  This is Phase 2's `bindMain` switch handler; it was not touched by
  Phase 7. Candidate fix for Phase 8: drop the `location.hash = ""` line
  or guard the hashchange handler while switching. Log out works
  correctly and was the verified path.

## Gaps / notes for Phase 8

- No `config.txt`/API key on this machine — unchanged since Phase 5; the
  `askAI` page was verified against the `FALLBACK|` path only. The `OK|`
  rendering path is the same code minus the fallback class, and the
  verbatim-echo rule guarantees Java's live advice would render the same
  way.
- The leaderboard row tint matches by name (rows carry no user ID in the
  protocol); two volunteers with the same name would both tint — a
  protocol limitation, not a bug in the page.
- The pre-existing Switch-account quirk above is the one open UX item to
  fix in Phase 8's polish pass.
- `js/app.js`'s `KOB.pages` registry now has all five tabs registered
  (map, events, eco, ai, me) — Phase 8's end-to-end pass has the full
  surface to walk.

**Test-data lifecycle**: `data/` restored byte-for-byte (3 users, 3 spots,
2 events, 0 photos, 0 logs); the server and the browser tab were stopped
and closed; the `/tmp` snapshot was deleted.

## Next: Phase 8 — End-to-end verification and docs

Full pass with the real backend across all roles, offline checks, the
photo pipeline re-confirmed, `frontend/web/README.md` run guide, and the
final report at the last approval gate. Awaiting user approval per the
plan's phase gates.
