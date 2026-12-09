========================================================================
 KNIGHTS OF BALI - SUBAK WEB APP (Member 4)
 WIX1002 FOP Hackathon - Track 4: Environment & Sustainability
========================================================================

WHAT THIS IS
------------
Subak is a browser app (frontend/web/: HTML, CSS and plain JavaScript) that
the Java backend serves at http://localhost:8080/. It works on a phone, a
tablet or a desktop: a welcome screen, sign in or create an account, and on
later visits straight back to the map, because the browser remembers the
session.

It is a THIN CLIENT. No business logic and no database live in the browser:
every number, list and rule comes from Java over HTTP through a single file,
frontend/web/js/api.js. Points, levels, badges, tiers, seats and permissions
are computed only in Java. The browser keeps just three things in
localStorage: the session token (kob.token), the cached profile
(kob.profile) and the interface language (kob.lang). The password is never
stored.

(The old C# Windows Forms app was removed on 2026-12-08; the web app is the
only frontend.)

-----------------------------------------------------------------------
WHAT THE APP DOES
-----------------------------------------------------------------------
1. Welcome -> Sign in / Create account: login needs the User ID AND a
   password (at least 6 characters). Passwords are stored only as salted
   SHA-256 hashes in data/users.txt, never as plain text. Every action that
   changes data is checked against a 24-hour session token; a rejected token
   signs the user out with "Your session expired - please sign in again."
   Log out revokes the session on the server (/api/logout).

2. Top bar: the avatar menu (My profile, Switch account, Log out) and the
   language picker sit at the top left, then the tabs (Profile, Map, Event,
   Leaderboard), with the Subak logo at the right edge. On a phone the tabs
   and logo move to a bar at the bottom of the screen.

3. Languages: English, Bahasa Melayu, 中文 and தமிழ் - the whole interface,
   including dates. The AI answers in the chosen language as well. Java's
   own error messages (ERROR|...) and names people typed stay as written.

4. Map: a pixel map of Bali's nine regencies. The sidebar (Regencies button,
   top left) holds the Trash reports / Bins switch and the regency list;
   choosing a regency opens the street map (OpenStreetMap tiles drawn by
   Leaflet, vendored in frontend/web/assets/leaflet). Pins for dirty spots,
   bins and events are shared by every user and refresh every 5 seconds from
   /api/spots and /api/events. The "Next clean-up" banner jumps to the next
   event.

5. Report trash: tap "Report trash", tap the place on the map (or use Locate
   me), then add a photo. The area comes from the pin, so you never type it.
   The photo is stored through POST /api/photo and two AI calls run on it:

   AI DESCRIPTION (/api/describePhoto): the AI writes a one-line summary of
   the litter into the "What you saw" box. You can edit it before sending.
   If the AI is unavailable, the box stays empty and you type it yourself.

   AI CHECK (/api/verifyPhoto): ILMU's multimodal model answers one line -
   RUBBISH|what it sees, CLEAN|what is there instead, or UNSURE|why - and
   Java remembers that verdict against the photo name.
   - CLEAN: the report is refused with UnverifiedEvidenceException, so a
     photo of an empty path cannot put a pin on the map. The refusal happens
     in Java (/api/reportDirty), not only in the browser.
   - RUBBISH: the report is filed.
   - UNSURE (dark or blurry photo): the report is filed for a human check.
   - FALLBACK (no key, no internet, API error): the check is skipped and the
     report is filed - an offline volunteer is never blocked.

6. Sort waste (button on the map): type an item and the AI says which Bali
   bin it belongs in; with no AI key it shows the offline Bali sorting rule.

7. Mark cleaned is GOV only and needs a proof photo; the pin leaves the map.
   GOV users also add bin spots from the map.

8. Events: seats, Join, see the meeting point on the map, the trash logger,
   and for organizers: create an event (pick the meeting point on the map,
   set 0-200 points per volunteer), change an event's points, mark it
   complete (every volunteer who joined is paid once), impact report.
   Events show as poster tickets: the event name first, a larger ticket
   on hover, and every detail in a pop-up on click. Hover a ticket (or
   on a phone the heart is always shown) to save it with the heart; the
   Favorites filter lists saved events (data/favorites.txt, this computer
   only). Organizers can add, change or remove a cover poster.

9. Profile: level, tier (Canang, Penjor, Subak, Barong, Naga Basuki) with
   its planned partner reward, badges, recent events, and a profile picture
   (upload or remove; stored on the server and shown in the top bar and on
   the leaderboard). The tier shows as one of five badge pictures, and the
   daily streak card shows the 🔥 days: the first trash log of each day
   (Bali time) lights it, and that day's points are multiplied by the
   streak (x2 on day 2, up to x5). Miss a day and it starts again at 1.

10. Leaderboard: a podium for the top three, then every volunteer ranked
    by points, with avatar, role, tier badge, level and badge.

Every button answers a click with a ripple; the Report trash button and the
Next clean-up banner have a gentle animation (switched off when the
computer asks for reduced motion).

-----------------------------------------------------------------------
HOW TO RUN
-----------------------------------------------------------------------
Run every command from the project root.

1. Compile the Java backend:

       javac -d backend/out backend/src/*.java backend/src/exceptions/*.java

2. Start the backend and LEAVE THAT WINDOW OPEN:

       java -cp backend/out Main

   It prints: [ApiServer] Running at http://localhost:8080/api/

3. Open http://localhost:8080/ in a browser (Chrome, Edge, Safari or
   Firefox). No build step and no npm.

   Shortcuts: "Run Knights of Bali.bat" (Windows) and "Run Subak.command"
   (macOS) do steps 1-3 for you.

4. AI (optional but recommended): copy config.example.txt to config.txt in
   the project root and paste an ILMU API key (API_KEY=sk-...). Set
   VISION_MODEL only if you want a different multimodal model. config.txt is
   gitignored and must never be committed. Without it the app still works:
   the photo check is skipped, the description is typed by hand, and the
   sorter shows the offline Bali advice.

5. Shared data between users (on by default): every computer running the
   app syncs with the team's Supabase project (public URL + key in
   config.example.txt), so everyone shares one map, event list and
   leaderboard; other machines' changes appear within about 5 seconds.
   Offline, the app keeps working on data/*.txt and catches up later.
   Profile pictures and event points/status also sync once
   docs/supabase/migration-subak.sql has been run once in the Supabase SQL
   Editor. To turn sync off, put SUPABASE_URL= in config.txt.
   Details: docs/supabase/setup.md.

After changing CSS or JavaScript, hard-refresh the browser (Ctrl+Shift+R,
or Cmd+Shift+R on a Mac) so it does not keep the old files.

Map TILES need internet; with no connection the pins still show and the map
says so. If the Java backend is not running, the app shows:
    ERROR|Cannot connect to Java Backend. Please start Main.java first!
...and never crashes.

-----------------------------------------------------------------------
INSTALL ON A PHONE (PWA) AND USE IT OFFLINE
-----------------------------------------------------------------------
The web app is installable (manifest.webmanifest + service worker sw.js).
After one visit it keeps the app shell and the last events, leaderboard,
map spots, tiers and profile in the browser's cache, so it still opens
and shows that data with no connection (a "You're offline" note
appears; any action that changes data needs Java again).

Browsers only install apps and run service workers on HTTPS (or on
localhost on the same computer). For judges' phones at the demo, put the
local server behind a free Cloudflare quick tunnel:

   brew install cloudflared            (macOS; Windows: winget install
                                        --id Cloudflare.cloudflared)
   java -cp backend/out Main           (as usual, in its own window)
   cloudflared tunnel --url http://localhost:8080

cloudflared prints an https://<random-words>.trycloudflare.com address.
Open it on the phone, then:
   - Android Chrome: avatar menu -> "Install the app" (or the browser's
     "Install app" banner).
   - iPhone Safari: Share -> "Add to Home Screen".
The address changes every time the tunnel starts, and it is public while
it runs: stop it (Ctrl+C) after the demo. Signing in through the tunnel
uses the normal token rules (the server is still bound to localhost, so
the userId= shortcut stays local-only).

-----------------------------------------------------------------------
THE SCREENS AND THE ENDPOINTS THEY CALL (full list: API_CONTRACT.md)
-----------------------------------------------------------------------
Welcome / Sign in / Create account (js/app.js)
   Login (ID + password)       -> GET  /api/login
   Register name + role + pw   -> GET  /api/register
   Log out (revoke session)    -> POST /api/logout

Map (js/map.js, js/report.js, js/gov.js, js/ai.js)
   Pins, 5 s refresh           -> GET  /api/spots, GET /api/events
   Pending banner for GOV      -> GET  /api/pendingCount
   Photo upload                -> POST /api/photo
   AI check + AI description   -> GET  /api/verifyPhoto, GET /api/describePhoto
   Report dirty spot           -> GET  /api/reportDirty
   View a photo                -> GET  /api/photo?name=...
   Mark cleaned (GOV + photo)  -> GET  /api/cleanSpot
   Add bin (GOV)               -> GET  /api/addBin
   Sort waste                  -> GET  /api/askAI (FALLBACK| when offline)

Events (js/events.js)
   List + seats                -> GET  /api/events
   Join                        -> GET  /api/joinEvent
   Create / points / complete  -> GET  /api/createEvent, /api/setEventPoints,
                                       /api/completeEvent
   Log trash (+ streak)        -> GET  /api/logTrash
   Favorites (heart, filter)   -> GET  /api/favoriteEvent, /api/favorites
   Cover poster (organizer)    -> POST /api/photo, then /api/createEvent
                                       poster= or /api/setEventPoster
   Impact report (organizer)   -> GET  /api/report

Profile and Leaderboard (js/eco.js, js/profile.js)
   Level, tier, badges, streak -> GET  /api/me, GET /api/tiers
   Profile picture             -> POST /api/photo, then GET /api/setAvatar
   Leaderboard                 -> GET  /api/leaderboard

-----------------------------------------------------------------------
DATA FILES (data/, gitignored, created on first save)
-----------------------------------------------------------------------
- users.txt: ROLE|UserID|Name|Points|Level|Salt|Hash|AvatarPhoto|
  StreakDays|LastStreakDate. Older 5-, 7- and 8-field lines still load
  (no password / no picture / no streak).
- spots.txt: BIN lines 8 fields, DIRTY lines 9 fields, with |lat|lng last.
  Old 6/7-field files still load; coordinates become 0|0 = unknown.
- events.txt: |lat|lng appended after the participant list, so MaxCap
  stays index 4 and Count index 5; then |Points|OrganizerID|Status|Poster
  (13 fields, Poster NONE when there is none).
- favorites.txt: UserID|EventID, one saved event per line.
- Photos (reports, proof photos and profile pictures) live in data/photos/
  under generated names and are served by /api/photo.
- ai_log.txt: every AI call and its answer.

-----------------------------------------------------------------------
ROLE-BASED CONTROLS (enforced by Java, mirrored in the UI)
-----------------------------------------------------------------------
LOCAL / TOURIST : report dirty spots (with photo), join events, log trash
                  (LOCAL +15 when a report is verified, TOURIST +20 per join)
ORGANIZER       : create events (+50), set event points, complete events,
                  impact report
GOV             : add bin spots, verify cleanups with photo proof (+30)
Everyone        : 10 points per kilogram of trash logged

Every Java rule error is shown with its exception name intact:
    UnauthorizedAccessException, MissingEvidenceException,
    EventFullException, DuplicateJoinException, InvalidTrashInputException,
    UnverifiedEvidenceException

-----------------------------------------------------------------------
DEMO ACCOUNTS AND PASSWORDS (demo only - change them for any real use)
-----------------------------------------------------------------------
Seeded accounts in data/users.txt start WITHOUT a password: the FIRST
sign-in stores the password you type (6+ characters). For the demo, set:

    U001  LOCAL      password: bali001
    U002  ORGANIZER  password: bali002
    U003  GOV        password: bali003

(Type each one once on the sign-in screen and it sticks - stored as a salted
SHA-256 hash, so the plain word appears nowhere on disk.)

A fresh clone has no data folder and therefore no users: register from the
Welcome screen; the form asks for the password there.

-----------------------------------------------------------------------
WIX1002 COMPLIANCE CHECKLIST
-----------------------------------------------------------------------
Requirement                          -> Where it is satisfied
- Pure Java, no external libraries   -> backend/src has zero JARs; hashing
  uses the JDK's java.security.MessageDigest / SecureRandom
  (PasswordUtil.java). The web app uses no packages; Leaflet is vendored.
- Plain arrays + int counters, no    -> BaliEcoManager's user/spot/event/
  java.util collections                trash arrays, CleanupEvent's
  participant String[], the session store (String[] tokens + userIds +
  long[] expiry + int sessionCount); grow-by-copy in FileManager/manager
  (see the ban-check grep in backend/AGENTS.md)
- .txt persistence, reloaded on      -> data/users.txt, spots.txt,
  restart                              events.txt, trashlog.txt,
  ai_log.txt via FileManager
- Scanner text menu                  -> ConsoleMenu.java
- Custom exceptions with graceful    -> exceptions/ package:
  handling                              UnauthorizedAccessException,
  InvalidTrashInputException, MissingEvidenceException,
  EventFullException, DuplicateJoinException, AIServiceException ->
  "ERROR|Name|message" replies shown as they are by the web app
- Abstract User + polymorphic        -> User.java (abstract) +
  subclasses                            LocalVolunteer, TouristVolunteer,
  Organizer, GovEmployee; point rules via overrides
- AIHelper with AIServiceException   -> AIHelper.java (ask, checkPhoto,
  fallback and ai_log.txt              describePhoto): FALLBACK| reply when
  offline; every call appended to data/ai_log.txt

-----------------------------------------------------------------------
VERIFY BEFORE DEMO
-----------------------------------------------------------------------
1. Java:   javac -d backend/out backend/src/*.java backend/src/exceptions/*.java
           java -cp backend/out SmokeTest        -> all checks pass
           java -cp backend/out OfflineSyncTest  -> all checks pass
   (SmokeTest wipes data/ - run it on a copy if you want to keep your data.
   config.txt is saved and put back by the tests.)
2. Manual: start Java, open http://localhost:8080/, register a LOCAL
   (6+ character password), report a spot with a photo, reload the page (it
   should open the map again via the saved token), sign in as a GOV in a
   private window and mark the spot cleaned with a photo, then check it left
   the map. Switch the language to each of the four and look at every tab.
   Upload a profile picture. Log trash and check the 🔥 streak card; save
   an event with the heart and open the Favorites filter. Restart the Java backend while signed in and
   try any action: the "session expired" sign-out is intended (sessions are
   memory-only).
3. Widths: check a phone (< 600 px), a tablet and a desktop window.

-----------------------------------------------------------------------
DEMO TIPS
-----------------------------------------------------------------------
- Start with an empty data/ folder for a clean demo.
- Sign in as GOV and press "Upload photo and mark cleaned" with no photo ->
  MissingEvidenceException.
- Log 0 kg of trash -> InvalidTrashInputException.
- Join the same event twice -> DuplicateJoinException (checked before
  EventFullException).
- Report a photo of a clean path with an AI key set ->
  UnverifiedEvidenceException.
- Block location in the browser to show the tap-the-map fallback.
- Without an API key the AI shows FALLBACK| advice - that is the intended
  offline safety path, not a bug.
