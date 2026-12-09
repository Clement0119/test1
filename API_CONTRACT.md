# API_CONTRACT.md — Java Backend <-> Web Frontend Bridge

Base URL: `http://localhost:8080`
Encoding: URL-encode all query parameter values (`encodeURIComponent` in `frontend/web/js/api.js`; `URLDecoder.decode(..., UTF_8)` in Java).

## Authentication (public-auth hardening)

Login is by **user ID + password**; every state-changing call is
authenticated by a **session token**. Read-only endpoints (leaderboard,
spots, events, pendingCount, photo GET, askAI) stay public.

- `password=` on `/api/login` and `/api/register`; minimum **6 characters**
  for registration. Passwords are stored as salted SHA-256 hashes in
  `users.txt` — never in plain text, never logged.
- A successful login replies `OK|role|userId|name|points|level|badge|token|tierNumber|tierName|avatarPhoto`
  (the token, the Subak tier, then the profile picture, as trailing fields). The token is 32 hex chars, valid for **24
  hours**, memory-only (a backend restart logs everyone out).
- Every state-changing endpoint takes `token=` in place of `userId=`.
- **localhost bypass:** a bare `userId=` (no token) is still accepted **only
  when the server is bound to localhost** (`SERVER_HOST` absent or
  `localhost` in `config.txt`), so ConsoleMenu, SmokeTest and local demos
  keep working. When bound to `0.0.0.0` (LAN/public), the bypass is off and
  every state-changing call **must** carry a valid `token=`.
- Token failures reply `ERROR|UnauthorizedAccessException|...` (invalid,
  expired or missing token — deliberately the same message, so tokens
  cannot be probed).
- Legacy accounts (from an old 5-field `users.txt`) have no stored password
  yet: the **first successful login** stores the offered password (at least
  6 characters) — self-service migration, no admin action.
- `POST /api/logout?token=...` revokes one session; `OK|Logged out` even
  for an unknown token.

## Profile pictures, AI photo descriptions, languages (2026-12-08)

- **Profile picture:** the web app uploads the image with `POST /api/photo`
  (same 5 MB jpg/png rules), then calls `/api/setAvatar?photo=<stored name>`.
  Java only accepts a photo the **same user** uploaded (stored names start
  with `<UserID>_`). `photo=` blank removes the picture.
- **`users.txt`** gains an 8th field: `ROLE|UserID|Name|Points|Level|Salt|Hash|AvatarPhoto`
  (`""` = default avatar). 5- and 7-field lines still load.
- `/api/login` appends `|AvatarPhoto` after `TierName`; `/api/leaderboard`
  appends `|AvatarPhoto` after `Tier`. Show it with `GET /api/photo?name=`.
- **AI photo description:** `/api/describePhoto` sends a stored report
  photo to the vision model and returns one or two sentences about the
  litter for the report's "What you saw" box. The location is never asked
  of the AI: the user has already picked it on the map. Offline replies
  `FALLBACK|...` and the user types the description.
- **Languages:** `/api/askAI` and `/api/describePhoto` take an optional
  `lang=` (`en`, `ms`, `zh`, `ta`) and answer in that language; anything
  else means English. Error messages from Java stay in English.

## Subak redesign: event rewards and tiers (2026-12-08)

All changes **append fields at the end** of existing lines or add new
endpoints; every existing field keeps its position, so the web client and
older data keep working.

- **Event reward points:** the organizer sets `points=` (whole number
  **0–200**, default 0) when creating an event and can change it with
  `/api/setEventPoints` until the event is completed. Only the event's own
  organizer may do this; events created before this change have no recorded
  organizer, so any organizer may manage them.
- **Completing an event:** `/api/completeEvent` (that event's organizer only)
  marks it `COMPLETED` and adds `Points` to **every participant, exactly
  once**. A completed event refuses new joins, point changes and a second
  completion with `ERROR|EventClosedException|This event is already completed`.
  Existing role bonuses are unchanged (tourists still get +20 when joining).
- **Event lines** gain 3 trailing fields:
  `EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|Points|OrganizerID|Status`
  (12 fields; `OrganizerID` is `NONE` when unknown, `Status` is `OPEN` or
  `COMPLETED`). Old 7- and 9-field lines load as `0 / NONE / OPEN`.
- **Tiers:** 5 Bali tiers decided by Java from the level
  (`User.tierForLevel`): 1 Canang Lv 1–2, 2 Penjor Lv 3–4, 3 Subak Lv 5–7,
  4 Barong Lv 8–10, 5 Naga Basuki Lv 11+. `/api/login` appends
  `|TierNumber|TierName` after the token; `/api/leaderboard` appends `|Tier`;
  `/api/tiers` lists all five with their meaning and their planned partner
  reward (real partners not yet confirmed).
- **`UnverifiedEvidenceException`** is now a real class
  (`exceptions/UnverifiedEvidenceException.java`), thrown by
  `manager.checkEvidence()`; the reply text is unchanged.

## Streak, event posters, favorites, installable app (2026-12-08)

All changes **append fields at the end** of existing lines or add new
endpoints; every existing field keeps its position.

- **Daily streak (🔥):** a user's first `/api/logTrash` of the day (days
  count in Bali time, UTC+8) lights that day: +1 if yesterday was lit,
  otherwise the streak restarts at 1. Once today is lit, **every** point
  award that day (trash logs, joins, hosting, verified reports, completed
  events) is multiplied by `min(streak, 5)`. Points earned before the day's
  first trash log stay ×1. Java decides all of this (`User.lightStreak`,
  `BaliEcoManager.awardPoints`); the client only shows the numbers.
- **Profile line** (`/api/login` and the new `/api/me`) gains 3 trailing
  fields: `...|AvatarPhoto|StreakDays|Multiplier|LitToday`
  (`LitToday` is `YES` or `NO`; `StreakDays` is the streak still alive,
  so 0 once a day was missed).
- **`/api/logTrash`** gains 2 trailing fields: `OK|Points|Level|Badge|StreakDays|Multiplier`
  (`Points` already includes the multiplier).
- **`users.txt`** gains fields 9–10: `...|AvatarPhoto|StreakDays|LastStreakDate`
  (`yyyy-MM-dd`, `""` when never lit). 5-, 7- and 8-field lines still load as 0 / never.
- **Event posters:** an organizer uploads the image with `POST /api/photo`,
  then passes its stored name as `poster=` to `/api/createEvent` or to
  `/api/setEventPoster` (that event's organizer only; `photo=` blank removes
  it). Java only accepts the organizer's **own** upload.
- **`events.txt`** gains field 13: `...|Points|OrganizerID|Status|Poster`
  (`NONE` when there is no poster). 7-, 9- and 12-field lines still load.
- **Favorite events:** `/api/favoriteEvent` and `/api/favorites`, stored in
  `data/favorites.txt` as `UserID|EventID` per line (max 1000). Favorites
  stay on this computer; they are not synced to Supabase.
- **Cloud columns:** `users.streak_days`, `users.last_streak_date` and
  `events.poster_photo` (see `docs/supabase/migration-subak.sql`). Until the
  cloud has them, streaks and posters stay local.
- **Installable web app (PWA):** `StaticServer` serves `manifest.webmanifest`
  (`application/manifest+json`) and `sw.js`. The service worker caches the
  app shell and the last reply of the read-only endpoints (`events`,
  `leaderboard`, `spots`, `tiers`, `me`, `favorites`, `pendingCount`,
  `photo`). Offline, it answers those from the cache with the extra response
  header `X-KOB-Offline: 1`; every state-changing call still needs Java.

## Cloud sync with Supabase (2026-12-08)

Every machine keeps writing `data/*.txt` as before; `SyncManager` mirrors
users, spots, events, trash logs and photos to the team's Supabase project
(URL + publishable key in `config.example.txt`, overridable in
`config.txt`) and pulls other machines' changes every 5 s, so users on
different computers share one map, one event list and one leaderboard.
No existing endpoint or reply changes. Two read-only endpoints report the
state: `/api/syncStatus` and `/api/supabaseConfig` (table below).
Profile pictures and event reward/organizer/status sync once the cloud
has the columns from `docs/supabase/migration-subak.sql`; before that they
stay local. Setup and conflict rules: `docs/supabase/setup.md`.

## Web frontend (no contract changes)

`ApiServer` also serves a browser frontend from `frontend/web/` at
`http://localhost:8080/` via `StaticServer.java` (root context; `/api/` wins
for endpoints). The web client is the app's only frontend. Run
`java -cp backend/out Main` from the repo root and open
`http://localhost:8080/`. Path traversal is blocked (`..` is canonicalised
inside `frontend/web/`), unknown files return a 404 text page.

## Response Format Conventions
- **Success (single line):** `OK|<field1>|<field2>|...`
- **Success (multi-line list):** One pipe-delimited record per line (`\n`-separated), or `EMPTY` if zero records.
- **Custom Exception / Rule Error:** `ERROR|<ExceptionName>|<Human-readable message>`
- **AI Offline Fallback:** `FALLBACK|<Offline Bali waste-sorting advice>`

## Coordinate Fields (spots & events)
- `Lat`/`Lng` are trailing fields in decimal degrees with **6 decimals** (e.g. `-8.718000`, `115.168600`), always serialized with a `.` decimal point.
- `0.000000|0.000000` means **unknown location**: the GUI must fall back to the area/name label and must NOT pin these on the map.
- The client should read seats for events from fields 4/5 (`MaxCap`/`Count`) — the coordinates are appended **after** the participants field.
- Old records saved before this change have no trailing coordinates and load as unknown location (the backend reader tolerates both widths).

**Authority over points, levels and badges:** every `Points`, `Level` and `Badge`
field below is computed by Java (`User`, `BaliEcoManager.logTrash()`,
`User.calculateBonusPoints()`) and only echoed as text. The web client computes
none of these values; it re-renders whatever Java returns.

## Endpoints

| Endpoint & Query Params | Java Method | Success Response | Error / Fallback Example |
| :--- | :--- | :--- | :--- |
| `GET /api/login?userId=U001&password=...` | `manager.authenticate()` + `manager.createSession()` | `OK\|ROLE\|UserID\|Name\|Points\|Level\|Badge\|Token\|TierNumber\|TierName\|AvatarPhoto\|StreakDays\|Multiplier\|LitToday` | `ERROR\|NotFound\|User not found` / `ERROR\|InvalidInput\|Invalid user ID or password` |
| `GET /api/me?token=...` | `manager.findUserById()` + `manager.getStreakText()` | Same line as login, e.g. `OK\|LOCAL\|U009\|Ayu\|25\|1\|Bali Scout\|<token>\|1\|Canang\|\|1\|1\|YES` | `ERROR\|UnauthorizedAccessException\|Session expired or not logged in - please login again` |
| `GET /api/register?name=...&role=LOCAL&password=...` | `manager.registerUser()` (password >= 6 chars) | `OK\|U005\|Registered successfully` | `ERROR\|InvalidInput\|Invalid role` / `ERROR\|InvalidInput\|Password must be at least 6 characters` |
| `POST /api/logout?token=...` | `manager.invalidateSession()` | `OK\|Logged out` | (none — unknown tokens also reply `OK`) |
| `GET /api/leaderboard` | `manager.getLeaderboard()` | Lines: `Rank\|Name\|Role\|Points\|Level\|Badge\|Tier\|AvatarPhoto` | `EMPTY` |
| `GET /api/tiers` | `manager.getTiersText()` | Lines: `Tier\|Name\|MinLevel\|MaxLevel\|Meaning\|Reward` (5 lines; MaxLevel `+` for the top tier) | — |
| `GET /api/spots` | `manager.getAllSpotsText()` | Lines: `BIN\|SpotID\|Area\|Desc\|Bins\|NONE\|lat\|lng` (8) or `DIRTY\|SpotID\|Area\|Desc\|ReporterID\|Status\|Photo\|lat\|lng` (9) | `EMPTY` |
| `GET /api/addBin?token=...&area=...&desc=...&bins=...[&lat&lng]` (`userId=` accepted only on localhost) | `manager.addBinSpot()` | `OK\|S005\|Bin spot added` | `ERROR\|UnauthorizedAccessException\|Session expired or not logged in - please login again` / `ERROR\|UnauthorizedAccessException\|Only Gov Employees can add bin spots` |
| `GET /api/reportDirty?token=...&area=...&desc=...[&photo&lat&lng]` (`userId=` localhost only) | `manager.reportDirtySpot()` | `OK\|S009\|Dirty spot reported` | `ERROR\|UnauthorizedAccessException\|Session expired or not logged in - please login again` / `ERROR\|InvalidInput\|Area and description required` / `ERROR\|UnverifiedEvidenceException\|The AI saw no rubbish in this photo: ...` (only when that photo already has a `clean` verdict) |
| `GET /api/verifyPhoto?token=...&name=...` (`userId=` localhost only) | `aiHelper.checkPhoto()` then `manager.recordPhotoVerdict()` | `OK\|rubbish\|plastic bottles on the sand` / `OK\|clean\|empty footpath` / `OK\|unsure\|too dark` | `FALLBACK\|<offline advice>` (AI unavailable: the report is still accepted) |
| `GET /api/cleanSpot?token=...&spotId=...&photo=...` (`userId=` localhost only) | `manager.verifyDirtySpot()` | `OK\|Spot marked CLEANED` | `ERROR\|MissingEvidenceException\|Valid .jpg/.png photo path required` / `ERROR\|UnauthorizedAccessException\|...` |
| `POST /api/photo?token=...` (body = raw jpg/png, max 5 MB; `userId=` localhost only) | `manager.storeSpotPhoto()` | `OK\|S002_1732000123.jpg` (stored file name) | `ERROR\|InvalidInput\|Unsupported photo format (jpg or png only)` / `ERROR\|InvalidInput\|Photo too large` / `ERROR\|UnauthorizedAccessException\|Session expired or not logged in - please login again` |
| `GET /api/photo?name=S002_1732000123.jpg` | `manager.readSpotPhoto()` | raw image bytes with `Content-Type: image/jpeg` or `image/png` | `ERROR\|NotFound\|No such photo` |
| `GET /api/events` | `manager.getEventsText()` | Lines: `EventID\|Title\|Category\|Date\|MaxCap\|Count\|P1,P2\|lat\|lng\|Points\|OrganizerID\|Status\|Poster` (13; `Poster` is `NONE` or a photo name) | `EMPTY` |
| `GET /api/createEvent?token=...&title=...&category=...&date=...&maxCap=20[&lat&lng][&points=40][&poster=U002_1732000123.jpg]` (`userId=` localhost only) | `manager.createEvent()` | `OK\|E004\|Event created` | `ERROR\|UnauthorizedAccessException\|Only Organizers can create events` / `ERROR\|InvalidInput\|Event points must be a whole number from 0 to 200` / `ERROR\|InvalidInput\|Title, category and date are required, and the poster must be your own upload` |
| `GET /api/setEventPoster?token=...&eventId=...&photo=U002_1732000123.jpg` (`userId=` localhost only) | `manager.setEventPoster()` | `OK\|Poster updated` / `OK\|Poster removed` (blank `photo=`) | `ERROR\|UnauthorizedAccessException\|Only this event's organizer can change its poster` / `ERROR\|InvalidInput\|That photo is not one of your uploads` / `ERROR\|NotFound\|Event not found` |
| `GET /api/setEventPoints?token=...&eventId=...&points=60` (`userId=` localhost only) | `manager.setEventPoints()` | `OK\|Event points set to 60` | `ERROR\|UnauthorizedAccessException\|Only this event's organizer can change its points` / `ERROR\|EventClosedException\|This event is already completed` / `ERROR\|InvalidInput\|Event points must be a whole number from 0 to 200` / `ERROR\|NotFound\|User or event not found` |
| `GET /api/completeEvent?token=...&eventId=...` (`userId=` localhost only) | `manager.completeEvent()` | `OK\|Event completed\|PaidCount\|Points` (e.g. `OK\|Event completed\|2\|60`) | `ERROR\|UnauthorizedAccessException\|Only this event's organizer can complete it` / `ERROR\|EventClosedException\|This event is already completed` / `ERROR\|NotFound\|User or event not found` |
| `GET /api/favoriteEvent?token=...&eventId=...&on=true` (`on=false` removes; `userId=` localhost only) | `manager.setFavorite()` | `OK\|ADDED` / `OK\|REMOVED` | `ERROR\|NotFound\|Event not found` / `ERROR\|UnauthorizedAccessException\|...` |
| `GET /api/favorites?token=...` (`userId=` localhost only) | `manager.getFavoritesCsv()` | `OK\|E001,E003` / `OK\|NONE` | `ERROR\|UnauthorizedAccessException\|...` |
| `GET /api/joinEvent?token=...&eventId=...` (`userId=` localhost only) | `manager.joinEvent()` | `OK\|Joined event!` | `ERROR\|EventFullException\|Event is already full!` / `ERROR\|DuplicateJoinException\|Already joined this event` / `ERROR\|EventClosedException\|This event is already completed` |
| `GET /api/logTrash?token=...&eventId=...&type=Plastic&weight=4.5` (`userId=` localhost only) | `manager.logTrash()` | `OK\|45\|Level 1\|Bali Scout\|1\|1` (4.5 kg = 45 pts; then `StreakDays\|Multiplier`, and Points already includes the multiplier) | `ERROR\|InvalidTrashInputException\|Weight must be > 0 and <= 500 kg` |
| `GET /api/askAI?item=oily+banana+leaf[&lang=ms]` | `aiHelper.ask(item, language)` | `OK\|Put banana leaf in Green Organic bin...` | `FALLBACK\|AI Sorter is currently offline. General Bali Rule: ...` |
| `GET /api/describePhoto?token=...&name=...[&lang=ms]` (`userId=` localhost only) | `aiHelper.describePhoto()` | `OK\|Several plastic bottles and food wrappers scattered on the sand.` | `FALLBACK\|The AI could not describe this photo right now. ...` / `ERROR\|NotFound\|No such photo` / `ERROR\|UnauthorizedAccessException\|...` |
| `GET /api/setAvatar?token=...&photo=U001_1732000123.jpg` (`userId=` localhost only) | `manager.setUserAvatar()` | `OK\|Avatar updated` / `OK\|Avatar removed` | `ERROR\|InvalidInput\|That photo is not one of your uploads` / `ERROR\|UnauthorizedAccessException\|...` |
| `GET /api/syncStatus` | `ApiServer.syncStatus()` | `OK\|ONLINE` / `OK\|OFFLINE\|<pending changes>` / `OK\|DISABLED` | — |
| `GET /api/supabaseConfig` | `SupabaseConfig.load()` | `OK\|<project url>\|<publishable key>` (public by design) | `ERROR\|Disabled\|Supabase sync is not configured` |
| `GET /api/pendingCount` | `ApiServer.pendingCount()` | `OK\|3` (count of PENDING dirty spots) | `OK\|0` |
| `GET /api/report?token=...` (`userId=` localhost only, Organizer only) | `manager.generateSummaryReport()` | `OK\|Total trash collected: 4.5 kg\|Cleaned spots: 1\|Top volunteer: Kadek (60 pts)` | `ERROR\|UnauthorizedAccessException\|Only Event Organizers can generate impact reports` |

## Map coordinates and photos

- `lat` and `lng` are decimal degrees with 6 decimals (`-8.718000`, `115.168600`).
  They are written **last** on every line so a file or reply from before the
  map redesign still parses.
- `0|0` (or two empty fields) means **location unknown**; the client then places
  the pin by area name and labels it approximate.
- Missing, non-numeric or out-of-range coordinates become `0|0`; a bad GPS
  reading never fails a whole report.
- `photo` is a **file name inside `data/photos/`**, never an absolute Windows
  path. Older rows that still hold a path keep working: `verifyDirtySpot`
  copies the file into the store and saves the portable name.
- Photo upload checks the magic bytes (JPEG `FF D8 FF`, PNG `89 50 4E 47`),
  ignores the client's claimed type, and refuses names containing `/`, `\`,
  `:` or `..` when serving.

## Web Client Mapping (`frontend/web/js/api.js`)

One method per endpoint, all resolving to the raw reply text (never
rejecting). If Java is not running, every method resolves to `ERROR|Cannot
connect to Java Backend. Please start Main.java first!`. State-changing
methods take the session token and pass the reply through `watchAuth`, which
logs the user out on the "Session expired" error.

| `KOB.api` method | Endpoint it calls |
| :--- | :--- |
| `login(userId, password)` | `GET /api/login` |
| `me(token)` | `GET /api/me` |
| `register(name, role, password)` | `GET /api/register` |
| `logout(token)` | `POST /api/logout` |
| `leaderboard()` | `GET /api/leaderboard` |
| `spots()` | `GET /api/spots` |
| `addBin(token, area, desc, bins, point)` | `GET /api/addBin` |
| `reportDirty(token, area, desc, photo, point)` | `GET /api/reportDirty` |
| `verifyPhoto(token, name)` | `GET /api/verifyPhoto` |
| `describePhoto(token, name, lang)` | `GET /api/describePhoto` |
| `setAvatar(token, photo)` | `GET /api/setAvatar` |
| `cleanSpot(token, spotId, photo)` | `GET /api/cleanSpot` |
| `uploadPhoto(token, bytes)` | `POST /api/photo` |
| `downloadPhoto(name)` / `photoUrl(name)` | `GET /api/photo` |
| `events()` | `GET /api/events` |
| `createEvent(token, title, category, date, maxCap, point, points, poster)` | `GET /api/createEvent` |
| `setEventPoster(token, eventId, photoName)` | `GET /api/setEventPoster` |
| `favoriteEvent(token, eventId, on)` | `GET /api/favoriteEvent` |
| `favorites(token)` | `GET /api/favorites` |
| `setEventPoints(token, eventId, points)` | `GET /api/setEventPoints` |
| `completeEvent(token, eventId)` | `GET /api/completeEvent` |
| `joinEvent(token, eventId)` | `GET /api/joinEvent` |
| `logTrash(token, eventId, type, weight)` | `GET /api/logTrash` |
| `askAI(item, lang)` | `GET /api/askAI` |
| `pendingCount()` | `GET /api/pendingCount` |
| `report(token)` | `GET /api/report` |
| `tiers()` | `GET /api/tiers` |
