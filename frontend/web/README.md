# Subak — web frontend

Subak is the Knights of Bali clean-up app: photograph a dirty spot, see it
on the island map, join a clean-up, earn points and rise through five
Balinese tiers. This is the browser version, served by the Java backend
itself. Open `http://localhost:8080/` and the whole thing runs in the tab
— no build step, no npm, no CORS. The five tabs (Profile, Map, Event,
Leaderboard, Sort) speak the backend's pipe protocol directly, and the
web client is the app's only frontend.

The look is a night-purple pixel style: a pixel overview of Bali's nine
regencies opens onto a purple-tinted real map (Leaflet + OpenStreetMap).
It adapts to phones (bottom tab bar, sheets from the bottom), tablets
(centred sheets) and desktops (top bar, sheets as a right side panel).

## Run it

From the repository root (`WIX1002-Knights-of-Bali`):

**1. Compile the backend** (once, after any Java change)

```
javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
```

**2. Start the server** — keep this window open; it serves both the web
frontend and the `/api/...` endpoints:

```
java -cp backend/out Main
```

The working directory must be the repository root: the server reads and
writes `data/` and `config.txt` relative to where it was started.

**3. Open the app**

```
http://localhost:8080/
```

`data/` is gitignored, so a fresh clone has **no accounts**: register
first (one account per role you want to show), or follow the demo-account
steps in the root `README.txt`. Then sign in, or register from the
Welcome screen — Java issues the new ID and the app signs you straight
in. Keep the ID and the password the register screen shows: they are the
way back into the account. Signing in to a seeded account for the first
time sets its password (any 6+ characters offered on that first login).

The app remembers the login **token** (24-hour session) in
`localStorage` — never the password. A backend restart or a token past
its 24 hours makes the next authenticated call fail, and the app takes
you back to the Welcome screen with a "session expired" message.

**4. AI Waste Sorter (optional)**

Copy `config.example.txt` to `config.txt` in the repository root and add
`API_KEY=sk-...`. Without it the app still runs — the AI tab shows the
offline Bali sorting rule (`FALLBACK|` reply) and photo verification
answers unsure, which the backend still accepts as a report.

**5. Other devices on the same network (optional)**

Add `SERVER_HOST=0.0.0.0` to `config.txt` and restart the server. Phones
on the same Wi-Fi can then open the app at `http://<this-pc-ip>:8080/`
(find this PC's IP with `ipconfig` on Windows). Without the line, the
server answers only on this machine. With `SERVER_HOST=0.0.0.0` every
state-changing call needs a valid session token (the localhost `userId=`
bypass is off on that bind), and it's plain HTTP, so share it only on
networks you trust — see `docs/DEPLOYMENT.md`.

## What is where

```
frontend/web/
  index.html      the whole app — five tab pages and the auth screens
  css/app.css     design tokens (palette, fonts, pixel notches), top bar,
                  tab bar, buttons, forms, sheets, scroll banners
  css/map.css     pixel island, real map, pins, preview card
  css/events.css  event poster tickets, details dialog, favorites,
                  organizer controls, trash log
  css/eco.css     profile (streak, tier badge), tiers, badges,
                  leaderboard podium, sort (AI)
  js/api.js       the only file that talks to Java
  js/app.js       router, session, avatar menu (user ID, switch, log out)
  js/pixel.js     pixel avatars by role, event scenes by category (SVG)
  js/map.js       island overview -> regency map, TRASH/BIN layers,
                  hover/tap preview card
  js/report.js, gov.js, events.js, eco.js (profile + leaderboard),
  ai.js (sort), profile.js (identity re-check)
  js/pwa.js       service-worker registration, Install button, offline note
  sw.js           service worker: cached app shell + last read-only data
  manifest.webmanifest  installable-app name, colours and icons
  assets/badges/  the five tier badge pictures (tier-1.svg ... tier-5.svg)
  assets/icons/   app icons for phones (192, 512, apple-touch-icon)
  assets/profile-terraces.svg  rice-terrace backdrop of the profile page
  assets/pixel/   the team's pixel art (map, regencies, borders, icons)
  assets/leaflet/ vendored Leaflet 1.9.4 (map tiles come from
                  OpenStreetMap, so the real map needs internet)
```

Fonts (Jacquard 24 for display, Old Standard TT for text) load from
Google Fonts; offline, the page falls back to the system serif.

## Map preview card

Point at a pin (mouse), focus it (keyboard Tab) or tap it once (touch) and
a small card shows the photo, area, status and description. A second tap,
a click or "View details" opens the full sheet; Esc, moving away or
tapping empty map closes it. With no photo the card says so.

## Event rewards and tiers

The organizer who created an event sets its points (0–200, Java checks the
range) and can change them until it is marked complete. Marking it
complete pays every participant once. Tiers by level, all decided in Java
(`/api/tiers`): Canang (Lv 1–2), Penjor (3–4), Subak (5–7), Barong (8–10),
Naga Basuki (11+). Their rewards are planned partner rewards.

Rules the whole frontend follows (from `AGENTS.md` / `API_CONTRACT.md`):
the page never computes points, levels, badges, capacity or permissions —
every value on screen is echoed from Java's reply text. If the backend is
down, pages show the friendly banner line instead of crashing. Since the
backend serves these files too, "backend down" means the page itself
won't load — start `Main` again and refresh.
