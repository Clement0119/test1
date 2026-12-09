# Member 1 — Data Models (Map Coordinates & Photo Filenames) Implementation Plan

> **For agentic workers:** Steps use `- [ ]` checkboxes. Do tasks in order; each task ends with a compile + ban-check that must pass before the next one. Stop and report after 3 identical failures (repo rule, `AGENTS.md` §4.3).

**Goal:** Give every spot and event a real latitude/longitude and make the proof photo a portable file name, so the C# map can place pins for every user and anyone can open the photo.

**Architecture:** `BaliSpot` gains two `double` fields that both subclasses inherit; `CleanupEvent` gains the same two. Pipe-delimited `.txt` lines are **extended at the end only**, so old `data/*.txt` files still load (Member 2 writes the tolerant reader). No new classes, no collections, no JSON.

**Tech Stack:** Pure Java 17 (JDK available on this machine), plain arrays, `String` concatenation, `javac`.

**Spec:** `docs/plans/member-4-gui.md` (what the map needs) and `docs/plans/member-3-api.md` (how the values travel).

## Global Constraints

- Only edit your own files: `User`, `LocalVolunteer`, `TouristVolunteer`, `Organizer`, `GovEmployee`, `BaliSpot`, `BinSpot`, `DirtySpot`, `CleanupEvent`, `TrashLog`, `SmokeTest.java`.
- **Never** introduce `java.util` collections or a JSON library — the ban check in the verification section must keep printing `PASS`.
- File formats are **append-only**: never reorder or remove an existing field. Old files (6/7/7 fields) must still load.
- Coordinates are decimal degrees, written with **6 decimals** (`String.format("%.6f", value)`), Bali is roughly lat `-8.4 … -8.9`, lng `115.0 … 115.7`.
- `0.000000|0.000000` means "unknown location" — never a real place.
- Update `data/*.txt` schemas only after Member 2 confirms the reader handles both widths (coordinate with them before merging).

## Review Focus

1. **Old `spots.txt` from before this change** → app must still load it, pins just fall back to area names. Expected: no data loss, no warning spam.
2. **A photo path from Windows** (`C:\Users\…\a.jpg`) → must be stored as a file name only; otherwise other users can never open it.
3. **Coordinates out of range** (e.g. `0,0` or `999`) → must serialize as `0|0` and be treated as unknown, not placed on the map near Africa.
4. **`SmokeTest.java` after constructor changes** → it will not compile until updated; that is expected, not a reason to weaken the models.
5. **Points/level/badge** → untouched; a change here silently breaks every demo number.

---

### Task 1: Coordinates on `BaliSpot`

**Files:** Modify `backend/src/BaliSpot.java`

**Interfaces:**
- Consumes: nothing.
- Produces: constructor `BaliSpot(String spotId, String areaName, String description, double latitude, double longitude)`, getters `getLatitude()`, `getLongitude()`, setters `setLatitude(double)`, `setLongitude(double)`, helper `boolean hasLocation()` (true when `isValidCoordinate(latitude, longitude)`), and `static boolean isValidCoordinate(double lat, double lng)` (lat −90..90, lng −180..180, not both 0).

- [ ] **Step 1:** Add the two private fields and the constructor parameters; keep the three existing fields first so every other class reads the same way.
- [ ] **Step 2:** Implement `hasLocation()` and `isValidCoordinate(...)` as plain ifs (no arrays needed).
- [ ] **Step 3:** Verify: `javac -d backend/out $(find backend/src -name '*.java')` → expect errors **only** in `BinSpot`, `DirtySpot`, `SmokeTest` (their `super(...)` calls are now short). That is the signal to continue.
- [ ] **Step 4:** Commit: `feat(models): add coordinates to BaliSpot`

---

### Task 2: `BinSpot` line format

**Files:** Modify `backend/src/BinSpot.java`

**Interfaces:**
- Consumes: `BaliSpot(String, String, String, double, double)`.
- Produces: constructor `BinSpot(String spotId, String areaName, String description, String binCategories, double latitude, double longitude)`; `toFileString()` → `BIN|<id>|<area>|<desc>|<categories>|NONE|<lat>|<lng>` (**8 fields**).

- [ ] **Step 1:** Forward `super(spotId, areaName, description, latitude, longitude)` and keep `binCategories` as the class's own field.
- [ ] **Step 2:** Append `"|" + coord(getLatitude()) + "|" + coord(getLongitude())` to `toFileString()`; add a small private `coord(double)` using `String.format("%.6f", value)`.
- [ ] **Step 3:** Verify with a scratch `main` or `jshell`: a `BinSpot("S001","Kuta Beach","Near gate","Plastic,Organic",-8.7180,115.1686).toFileString()` prints exactly `BIN|S001|Kuta Beach|Near gate|Plastic,Organic|NONE|-8.718000|115.168600`. Delete the scratch file afterwards.
- [ ] **Step 4:** Commit: `feat(models): serialize bin spot coordinates`

---

### Task 3: `DirtySpot` — coordinates + portable photo

**Files:** Modify `backend/src/DirtySpot.java`

**Interfaces:**
- Consumes: `BaliSpot` coordinates.
- Produces: constructor `DirtySpot(String spotId, String areaName, String description, String reportedByUserId, String status, String evidencePhotoFileName, double latitude, double longitude)`; `toFileString()` → `DIRTY|<id>|<area>|<desc>|<reporter>|<status>|<photo>|<lat>|<lng>` (**9 fields**); `markAsCleaned(String photoFileName)` unchanged in behaviour.

- [ ] **Step 1:** Forward coordinates to `super(...)`; rename the field to `evidencePhotoFileName` in comments (keep the getter `getEvidencePhotoPath()` so Member 2/3 do not break) and document: "file name in `data/photos/`, not a Windows path".
- [ ] **Step 2:** Append the two coordinate fields to `toFileString()` after the photo, same `coord()` helper style.
- [ ] **Step 3:** Verify: `DIRTY|S002|Seminyak|Litter|U001|PENDING||-8.690500|115.157400` (empty photo stays empty — Member 2's parser relies on the empty field).
- [ ] **Step 4:** Commit: `feat(models): dirty spot coordinates and portable photo name`

---

### Task 4: `CleanupEvent` location

**Files:** Modify `backend/src/CleanupEvent.java`

**Interfaces:**
- Consumes: nothing.
- Produces: constructor `CleanupEvent(String eventId, String title, String category, String date, int maxCapacity, double latitude, double longitude)`; `toFileString()` → `<id>|<title>|<category>|<date>|<maxCap>|<count>|<P1,P2|NONE>|<lat>|<lng>` (**9 fields**); new getters `getLatitude()`, `getLongitude()`.

- [ ] **Step 1:** Add the fields and the two constructor parameters **after** `maxCapacity`, keeping the participant array creation unchanged.
- [ ] **Step 2:** Append coordinates at the very end of `toFileString()` — `MaxCap` stays field 4 and `Count` field 5, because the C# events page reads seats from those positions.
- [ ] **Step 3:** Verify: `E001|Kuta Cleanup|Beach|2026-12-04|20|0|NONE|-8.718000|115.168600`.
- [ ] **Step 4:** Commit: `feat(models): add event location`

---

### Task 5: `SmokeTest` + full compile

**Files:** Modify `backend/src/SmokeTest.java`

- [ ] **Step 1:** Update every constructor call to pass coordinates (use `0, 0` for objects that do not care, real Bali values for the map demo rows).
- [ ] **Step 2:** Add assertions: `new BaliSpot` subclass with `0,0` → `hasLocation() == false`; with `-8.718, 115.1686` → `true`; `DirtySpot.toFileString().split("\\|", -1).length == 9`.
- [ ] **Step 3:** Verify everything:

```bash
cd WIX1002-Knights-of-Bali
javac -d backend/out $(find backend/src -name '*.java') && echo COMPILE-OK
java -cp backend/out SmokeTest
grep -rnE 'java\.util\.(ArrayList|LinkedList|HashMap|HashSet|TreeMap|TreeSet|Vector|List|Map|Set|Collections)|org\.json|com\.google\.gson|com\.fasterxml\.jackson' backend/src && echo BAN-FAIL || echo "PASS: Zero banned collections or JSON libs"
git ls-files --error-unmatch config.txt >/dev/null 2>&1 && echo TRACKED-FAIL || echo "PASS: config.txt is not tracked"
```

Expected: `COMPILE-OK`, all smoke assertions pass, `PASS: Zero banned collections or JSON libs`, `PASS: config.txt is not tracked`.

- [ ] **Step 4:** Commit: `test(models): cover coordinates in SmokeTest`

---

## Definition of done

- All five tasks' checkboxes ticked with real command output pasted in the PR handoff.
- Old sample data loads (test with a hand-written 6-field BIN line and 7-field DIRTY line before asking Member 2 to merge).
- No changes outside Member 1's file list.
