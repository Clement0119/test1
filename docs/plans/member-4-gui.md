# Member 4 — C# GUI: App Redesign (Welcome, Auto-login, Map, Camera, Events) Implementation Plan

> **For agentic workers:** Steps use `- [ ]` checkboxes. Pure-logic tasks have real xUnit tests; UI tasks end with `dotnet build` at **0 warnings / 0 errors** plus the manual checklist for that screen. Stop after 3 identical failures and report.

**Goal:** Turn the tabbed desktop tool into a phone-style app — Welcome → Sign in / Create account, auto-login on relaunch, a pannable map with camera reporting and shared pins, and an events page with locations.

**Architecture:** One `AppShell` form hosts full-window pages with a bottom nav bar (replacing `LoginForm` + tab `MainForm`). The map page is a `WebView2` control showing a bundled Leaflet page; C# talks to it through `postMessage`, and markers come from `GET /api/spots` every 5 seconds. Camera capture uses AForge DirectShow; location uses Windows location (WinRT) when allowed and a map tap otherwise. Every rule still lives in Java.

**Tech Stack:** C# `net8.0-windows10.0.19041.0`, WinForms, `Microsoft.Web.WebView2`, `AForge.Video.DirectShow`, Leaflet 1.9.4 (vendored) + OpenStreetMap tiles (internet), xUnit test project.

**Spec:** `docs/plans/member-1-models.md`, `docs/plans/member-2-core-logic.md`, `docs/plans/member-3-api.md` (backend contract). Until those land, the client runs on today's endpoints (see "Interim behaviour").

## Decisions already taken (do not re-open)

1. Keep WinForms but restyle to full-window pages with a bottom nav — **Map, Events, Eco, AI, Profile**.
2. Map = OpenStreetMap tiles + Leaflet inside WebView2 (free, no API key). Google Maps only if a key is supplied; never commit a key.
3. Camera = live webcam preview with a Capture button (AForge), fallback to file picker when no webcam.
4. Backend is **not** modified by this plan; coordinate/photo support arrives via Members 1–3 and the client must work before and after.
5. Login stays ID-only; "auto-login" = remember this user on this PC.
6. Cleaned spots are marked by **GOV only with photo proof**; they leave the map and appear under "Recently cleaned".
7. Events get a location picked on the map and a pin of their own.
8. Current Dashboard and AI Sorter are kept (as pages); the Spots grid is replaced by the Map.

## Global Constraints

- Thin client only: never compute points, levels, badges, capacity or permissions; render Java's text. (`frontend/AGENTS.md` §1.)
- Base URL `http://localhost:8080`; every value `Uri.EscapeDataString`; offline must produce exactly `ERROR|Cannot connect to Java Backend. Please start Main.java first!`.
- Only two packages: `Microsoft.Web.WebView2`, `AForge.Video.DirectShow` (pulls `AForge.Video`). JSON may be built in C# for the JS bridge — the no-JSON rule applies to Java only.
- Session file: `%LOCALAPPDATA%\KnightsOfBali\session.txt`. `data/` stays gitignored and untouched by C#.
- Keep the palette and type in `Theme.cs` (`Sea`, `Brass`, `Rust`, `Jade`, Palatino identity, one poleng band per screen family).
- Branch: `feat/member4-frontend`. Docs that must stay true: `README.txt`, `frontend/AGENTS.md`, `API_CONTRACT.md` (note only).

## Review Focus

1. **No internet** → Leaflet loads, tiles grey: pins must still render and the page must say `Map tiles offline — pins still active`.
2. **No webcam / camera busy** → clear message + file-picker fallback, never a frozen preview.
3. **Location denied or absent** → fall back to tap-to-place quickly (≤3 s), no repeated 10 s hangs.
4. **Unknown area name** (e.g. "near the temple") → pin still appears (deterministic offset near Bali centre) and the sheet says the position is approximate.
5. **Stale session** (deleted/renamed user) → Welcome page with Java's `ERROR|NotFound|User not found`, never a broken map.

---

### Task 1: Project setup, test project, coordinates primitives

**Files:** Modify `frontend/KnightsOfBaliUI/KnightsOfBaliUI.csproj` (retarget `net8.0-windows10.0.19041.0`, `SupportedOSPlatformVersion 10.0.19041.0`); Create `frontend/KnightsOfBaliUI/GeoPoint.cs`, `frontend/KnightsOfBaliUI.Tests/*.csproj`, `GeoPointTests.cs`.

**Interfaces:** Produces `readonly struct GeoPoint` with `Latitude`, `Longitude`, `IsValid`, static `Unknown`, `double DistanceKmTo(GeoPoint)`.

- [ ] **Step 1:** Write failing tests (valid Bali point, `0,0` invalid, lat 91 invalid, lng 181 invalid, Kuta↔Ubud 20–30 km).
- [ ] **Step 2:** `dotnet test frontend/KnightsOfBaliUI.Tests` → FAIL (type missing).
- [ ] **Step 3:** Implement with haversine (R = 6371).
- [ ] **Step 4:** Same command → 5 passed.
- [ ] **Step 5:** Commit: `feat(frontend): coordinates primitives and test project`

---

### Task 2: Spot-row parser for old and new widths

**Files:** Create `SpotMarker.cs`, `SpotLine.cs`, `Tests/SpotLineTests.cs`.

**Interfaces:** `SpotMarker { SpotId, Kind, Area, Description, Reporter, Status, Photo, Location, HasRealCoordinates }`; `static SpotMarker[] SpotLine.ParseAll(string)`.

- [ ] **Step 1:** Failing tests: today's BIN row (6 fields), today's DIRTY row (7), future DIRTY row with `|lat|lng` (9), `EMPTY` and `ERROR|…` → empty.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement: split lines with `ApiResult.SplitLines`, then `|`; coordinates only when the last two fields parse inside Bali-valid ranges; unknown kinds skipped.
- [ ] **Step 4:** Run → PASS.
- [ ] **Step 5:** Commit: `feat(frontend): tolerant spot line parser`

---

### Task 3: Remember-me session

**Files:** Create `SessionStore.cs`, `Tests/SessionStoreTests.cs`; Modify `Session.cs` (`Remember()` after login, `Forget()` in `Logout()`).

**Interfaces:** `SessionStore.Load() : string`, `Save(string)`, `Clear()`, settable `FilePath` for tests.

- [ ] **Step 1:** Failing tests: save→load round trip; clear→empty; missing file→empty, no exception.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement (create directory, trim/upper, swallow IO). **Step 4:** PASS.
- [ ] **Step 5:** Commit: `feat(frontend): remember signed-in user`

---

### Task 4: App shell, Welcome, Sign in, Create account, splash

**Files:** Create `AppShell.cs`, `NavBar.cs`, `Pages/WelcomePage.cs`, `SignInPage.cs`, `RegisterPage.cs`; Modify `Program.cs`, `Theme.cs`; Delete `LoginForm.*` after the manual checks pass.

**Interfaces:** `AppShell : Form` with `ShowPage(UserControl)`, `interface IAppPage { void OnPageShown(); }`; `WelcomePage.SignInRequested`, `.CreateAccountRequested`.

- [ ] **Step 1:** Manual checklist: fresh launch → Welcome with two buttons, no nav; register → new ID shown → Map; wrong ID → Java error inline; second launch → 1 s splash "Welcome back, &lt;Name&gt;" → Map; Profile → Log out → Welcome, session file gone.
- [ ] **Step 2:** `dotnet build` → missing `AppShell` (CS0246).
- [ ] **Step 3:** Implement shell (host panel + 64 px nav, pages cached), Welcome, Sign in (inline error label), Register (name + role), and the startup flow (session present → splash + `Session.Login` → Map, failure → Welcome + error).
- [ ] **Step 4:** Build 0/0; walk the checklist against the running backend.
- [ ] **Step 5:** Commit: `feat(frontend): welcome page, sign in/up and auto-login`

---

### Task 5: Map host (WebView2 + vendored Leaflet)

**Files:** Create `MapHost.cs`, `web/map.html`, `web/leaflet/*` (vendored); Modify `.csproj` (`Microsoft.Web.WebView2`, content copy); Create `MarkerPayload.cs`, `Tests/MarkerPayloadTests.cs`.

**Interfaces:** `MarkerPayload.Build(SpotMarker[])`, `MarkerPayload.BuildFocus(GeoPoint)`; `MapHost.Render(...)`, `ShowMyLocation(GeoPoint)`, `FocusOn(GeoPoint)`, `event EventHandler<GeoPoint> MapClicked`, `bool TilesOffline`.

- [ ] **Step 1:** Failing test: `Build` escapes `"` in an area name and skips markers with `Location.IsValid == false`.
- [ ] **Step 2:** Run → FAIL.
- [ ] **Step 3:** Implement payload + host; `map.html` loads OSM tiles with attribution, pins as coloured div icons (rust dirty, jade bin, brass event, blue me), click posts `{"type":"tap","lat":…,"lng":…}`, `kobUpdate(json)` replaces markers, tile error flips `TilesOffline`.
- [ ] **Step 4:** Test PASS; build 0/0; manual: pan/zoom works, tap raises correct coordinates.
- [ ] **Step 5:** Commit: `feat(frontend): embedded Leaflet map with marker bridge`

---

### Task 6: Map page — shared pins, 5 s refresh, detail sheet

**Files:** Create `Pages/MapPage.cs`, `BaliAreas.cs`, `Tests/BaliAreasTests.cs`.

**Interfaces:** `BaliAreas.Lookup(string)`, `BaliAreas.NearestAreaName(GeoPoint)` over a fixed 24-area table (Kuta −8.7180/115.1686, Seminyak −8.6905/115.1574, Ubud −8.5069/115.2625, Sanur −8.6872/115.2626, Nusa Dua −8.7955/115.2312, Jimbaran −8.7906/115.1650, Canggu −8.6478/115.1387, …).

- [ ] **Step 1:** Failing tests: `Lookup("  kuta BEACH ")` = Kuta point; `Lookup("nowhere")` = `Unknown`; `NearestAreaName(-8.719, 115.169)` = `"Kuta"`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement tables as plain `string[]`/`double[]`; then `MapPage` with a 5000 ms timer calling `GetSpots()` → `Render`, markers at `HasRealCoordinates ? Location : BaliAreas.Lookup(Area)`, `CLEANED` filtered out, GOV alert from `PendingCount()`, detail sheet with photo + directions link + GOV buttons (`AddBin`, `CleanSpot`).
- [ ] **Step 4:** Tests PASS; build 0/0; manual: two accounts see the same pins within 5 s; cleaned spot leaves the map.
- [ ] **Step 5:** Commit: `feat(frontend): live shared map of dirty spots`

---

### Task 7: Camera capture

**Files:** Create `CameraForm.cs`, `PhotoNamer.cs`, `Tests/PhotoNamerTests.cs`; Modify `.csproj` (`AForge.Video.DirectShow`).

**Interfaces:** `CameraForm.Capture(IWin32Window) : string` (temp JPEG or null); `PhotoNamer.Sanitise(string)`.

- [ ] **Step 1:** Failing tests for `Sanitise`: `"S002"→"S002"`, `"s/../../etc"→"s______etc"`, `"a|b"→"a_b"`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement `CameraForm` (enumerate devices, preview, Capture saves JPEG to `%TEMP%\kob\`, `Stop()`+null on close) and the no-device fallback with `OpenFileDialog`; implement `Sanitise`.
- [ ] **Step 4:** PASS; build 0/0; manual: cover lens, capture, open the file.
- [ ] **Step 5:** Commit: `feat(frontend): webcam capture dialog with fallback`

---

### Task 8: Location service

**Files:** Create `LocationService.cs`; `.csproj` already retargeted in Task 1.

**Interfaces:** `Task<GeoPoint> LocationService.TryGetAsync(TimeSpan timeout)` → `Unknown` on any refusal/timeout.

- [ ] **Step 1:** Manual checklist: Location ON → point within 3 s, blue dot + "Using your current location"; OFF → `Unknown` within 3 s, "Tap the map to mark the spot"; cancel never leaves a timer running.
- [ ] **Step 2:** Implement `Geolocator.RequestAccessAsync()` + `GetGeopositionAsync(5 s, 3 s)` inside `Task.Run`, swallowing every exception.
- [ ] **Step 3:** Build 0/0; walk the checklist with Windows Location Services toggled.
- [ ] **Step 4:** Commit: `feat(frontend): Windows location with graceful fallback`

---

### Task 9: Report flow (camera → pin → area → submit)

**Files:** Create `Pages/ReportSheet.cs`; Modify `Pages/MapPage.cs`.

**Interfaces:** `ReportSheet.OpenAt(GeoPoint, string nominatedArea)`, `event Submitted`.

- [ ] **Step 1:** Manual checklist: camera → preview; area auto-filled from nearest area and editable; submit → pin appears immediately; blank description blocked inline; backend down → offline sentence; GOV clean → pin leaves map and lands in Recently cleaned.
- [ ] **Step 2:** Implement the sheet; send `area`+`desc` today, keep the pin in memory for the optimistic marker, and mark the two parameter names with `// BACKEND-HANDOFF: lat/lng + photo` where Member 3's contract plugs in.
- [ ] **Step 3:** Build 0/0; walk the checklist.
- [ ] **Step 4:** Commit: `feat(frontend): camera-driven dirty spot reporting`

---

### Task 10: Events page

**Files:** Create `Pages/EventsPage.cs`, `EventLine.cs`, `Tests/EventLineTests.cs`; Modify `MapPage.cs` (event layer + Spots/Events toggle).

**Interfaces:** `EventModel { Id, Title, Category, Date, MaxCapacity, Joined, Participants, Location }`; `EventLine.ParseAll(string)`.

- [ ] **Step 1:** Failing test: 7-field event → `Joined == 2`, invalid location; 9-field event → valid location and `Joined` still 2 (coordinate appending must not shift seats).
- [ ] **Step 2:** FAIL. **Step 3:** Implement parser + cards (date, category, `joined / capacity`, Join, Show on map), organizer create card with map-picked location kept in memory until the backend accepts `lat|lng`, organizer report, trash logger.
- [ ] **Step 4:** PASS; build 0/0; manual: organizer creates, local joins, seats update, event pin shows.
- [ ] **Step 5:** Commit: `feat(frontend): events page with map locations`

---

### Task 11: Dashboard, AI and Profile pages

**Files:** Create `Pages/EcoPage.cs`, `AiPage.cs`, `ProfilePage.cs`; Delete `MainForm.*`, `SpotsTab.*`, `EventsTab.*`, `DashboardTab.*`, `AiTab.*` once their replacements pass.

- [ ] **Step 1:** Manual checklist: Eco page shows name/role/points/level/badge, points%100 bar, leaderboard; AI page asks and shows advice or FALLBACK without freezing; Profile shows ID/role, switch account (clears session → Welcome), log out; nav highlights the active page; Tab order sane.
- [ ] **Step 2:** Implement by moving existing control code into pages and removing tab assumptions.
- [ ] **Step 3:** Build 0/0; walk the checklist.
- [ ] **Step 4:** Commit: `feat(frontend): dashboard, AI and profile pages`

---

### Task 12: Recently cleaned + docs sync + full verification

**Files:** Create `Pages/CleanedPage.cs` (or the section inside `MapPage`); Modify `README.txt`, `frontend/AGENTS.md`, `API_CONTRACT.md` (note that the client tolerates optional `|lat|lng`).

- [ ] **Step 1:** Manual: cleaned spot disappears from the map, appears under "Recently cleaned" with area/cleaner/photo, refreshes with the same timer, cleared by logout.
- [ ] **Step 2:** Docs: new page list, the two packages, the session file location, camera/GPS behaviour, and the honest note that exact shared coordinates and remote photo viewing need Members 1–3's changes.
- [ ] **Step 3:** Verify and paste real output:

```bash
cd WIX1002-Knights-of-Bali
javac -d backend/out $(find backend/src -name '*.java') && echo COMPILE-OK
grep -rnE 'java\.util\.(ArrayList|LinkedList|HashMap|HashSet|TreeMap|TreeSet|Vector|List|Map|Set|Collections)|org\.json|com\.google\.gson|com\.fasterxml\.jackson' backend/src && echo BAN-FAIL || echo "PASS: Zero banned collections or JSON libs"
git ls-files --error-unmatch config.txt >/dev/null 2>&1 && echo TRACKED-FAIL || echo "PASS: config.txt is not tracked"
dotnet test frontend/KnightsOfBaliUI.Tests
dotnet build frontend/KnightsOfBaliUI/KnightsOfBaliUI.csproj    # 0 Warning(s) 0 Error(s)
```

- [ ] **Step 4:** Commit: `docs(frontend): document the redesigned app`

---

## Interim behaviour (backend not yet changed)

- Pins are placed by `BaliAreas` from the area name; the sheet says "position is approximate".
- Proof photos stay on this PC (path string only); "view photo" opens the local file when it exists.
- Report sends `area` + `desc` only; events keep their location in memory.
- When Member 3 ships the contract, flip three places: `ApiClient` gains `UploadPhoto(bytes)` / `PhotoUrl(name)` and `lat`/`lng` on `ReportDirty`/`CreateEvent`; `SpotLine` already accepts coordinates; `MapPage` already prefers `HasRealCoordinates`.

## Grand total verification before handoff

- `dotnet test` green, `dotnet build` 0/0, javac clean, both ban checks `PASS`.
- Manual run-through: Welcome → Register → Map → camera report → second account sees the pin → GOV cleans with photo → pin leaves map → Events shows it → AI answers → restart app → auto-login straight to Map.
