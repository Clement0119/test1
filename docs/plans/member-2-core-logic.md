# Member 2 — Core Logic & File I/O (Coordinates, Photo Store) Implementation Plan

> **For agentic workers:** Work top to bottom; every task ends with a compile + ban-check. Stop after 3 identical failures and report (`AGENTS.md` §4.3).

**Goal:** Persist the new spot/event coordinates without breaking existing data files, and keep proof photos inside the project so every user can open them.

**Architecture:** `FileManager` becomes tolerant of both old and new line widths and owns a `data/photos/` store; `BaliEcoManager` gains overloads that take coordinates (old signatures delegate with `0,0`), so `ConsoleMenu` and existing callers keep compiling. Business rules, points and exceptions stay exactly as they are.

**Tech Stack:** Pure Java, plain arrays + `int` counters, `java.io` only (no `java.nio` collections, no JSON).

**Spec:** `docs/plans/member-1-models.md` (line formats), `docs/plans/member-3-api.md` (endpoints), `docs/plans/member-4-gui.md` (why the client needs it).

## Global Constraints

- Only edit `BaliEcoManager.java`, `FileManager.java`, and the five exception classes if a message needs rewording (coordinate with Member 3 first).
- **No `java.util` collections, no JSON** — the ban check must keep printing `PASS`.
- Points, level, badge and capacity rules are untouched. `verifyDirtySpot` still awards `REPORT_VERIFIED` (+15, reporter, Local only) and `VERIFY_CLEANUP` (+30, Gov).
- `data/` is gitignored; `data/photos/` is created at runtime, never committed.
- A missing or unreadable photo must never crash a request — return `null` and let `ApiServer` answer `ERROR|NotFound|No such photo`.
- Save stays atomic (`.tmp` + `Files.move(REPLACE_EXISTING)`); keep `checkError()`.

## Review Focus

1. **A `spots.txt` written yesterday (6/7 fields)** → must load with coordinates `0,0`, and the next save must upgrade it to 8/9 fields without losing the photo column.
2. **`photo` empty for a PENDING spot** → `split("\\|", -1)` must keep the empty field so `DIRTY|…|PENDING||lat|lng` parses correctly.
3. **A 6 MB photo, or a `.exe` renamed to `.jpg`** → rejected with a clear message, nothing written to `data/photos/`.
4. **`name=../../config.txt` on the photo reader** → rejected; no path traversal outside `data/photos/`.
5. **Storage full (100 spots / 50 events / 200 logs)** → the existing `IllegalStateException` path must still fire **before** points are awarded.

---

### Task 1: Tolerant loading of both line widths

**Files:** Modify `backend/src/FileManager.java` (`loadSpots`, `loadEvents`)

**Interfaces:**
- Consumes: `BinSpot(...6 args)`, `DirtySpot(...8 args)`, `CleanupEvent(...7 args)` from Member 1.
- Produces: nothing new; guaranteed ability to load 6-, 7-, 8- and 9-field lines.

- [ ] **Step 1:** In `loadSpots`, accept `parts.length >= 6`; BIN when `>= 8` reads `parts[6]`, `parts[7]` as doubles, otherwise `0, 0`; DIRTY when `>= 9` reads `parts[7]`, `parts[8]` the same way. Parse with a private `double parseCoord(String text)` that returns `0` on `NumberFormatException` and sanitises NaN/Infinity.
- [ ] **Step 2:** In `loadEvents`, accept `>= 7`; when `>= 9` pass `parts[7]`, `parts[8]`; keep `parts[4]` as `maxCapacity` and `parts[6]` as the participant CSV.
- [ ] **Step 3:** Verify with three hand-written files in a throw-away folder: one legacy `spots.txt` (6/7 fields), one new (8/9), one with a corrupt coordinate `abc`. Expected: all load, corrupt coordinate becomes `0,0`, no stack trace.
- [ ] **Step 4:** Commit: `fix(io): load spot and event lines with or without coordinates`

---

### Task 2: `data/photos/` store in `FileManager`

**Files:** Modify `backend/src/FileManager.java`

**Interfaces:**
- Produces (used by Member 3's `/api/photo` and `/api/cleanSpot`):
  - `String storePhoto(byte[] bytes, String spotId)` → `"S002_1732.jpg"`, or `null` when rejected.
  - `byte[] readPhoto(String fileName)` → bytes, or `null` when missing/unsafe.
  - `boolean hasPhoto(String fileName)`.
  - `static final long MAX_PHOTO_BYTES = 5L * 1024 * 1024;`

- [ ] **Step 1:** Create `data/photos` in the constructor next to `data/`, warning (not throwing) when it cannot be made.
- [ ] **Step 2:** Implement `storePhoto`: reject `null`, empty, `> MAX_PHOTO_BYTES`; detect JPEG (`FF D8 FF`) or PNG (`89 50 4E 47`) by magic bytes and pick the extension from that, ignoring what the client claims; name = `sanitise(spotId) + "_" + System.currentTimeMillis() + "." + ext`; write with `FileOutputStream`, return the name.
- [ ] **Step 3:** Implement `readPhoto`/`hasPhoto` with a name check that rejects any of `/ \ : ..` and any name not ending in `.jpg`/`.jpeg`/`.png`.
- [ ] **Step 4:** Verify: store a real 200 KB JPEG, read it back byte-identical; store a text file → `null`; read `../../config.txt` → `null`; store 6 MB → `null`.
- [ ] **Step 5:** Commit: `feat(io): store and read proof photos inside data/photos`

---

### Task 3: Manager overloads that accept coordinates

**Files:** Modify `backend/src/BaliEcoManager.java`

**Interfaces:**
- Produces:
  - `BinSpot addBinSpot(String userId, String area, String desc, String bins, double lat, double lng)`
  - `DirtySpot reportDirtySpot(String userId, String area, String desc, double lat, double lng)`
  - `CleanupEvent createEvent(String userId, String title, String category, String date, int maxCap, double lat, double lng)`
  - Old 4/3/5-argument versions stay and delegate with `0, 0` (so `ConsoleMenu` and `SmokeTest` keep compiling).
  - `String storeSpotPhoto(byte[] bytes, String spotId)` → `fileManager.storePhoto(...)`.

- [ ] **Step 1:** Add the overloads; each validates with `BaliSpot.isValidCoordinate(lat, lng)` and falls back to `0, 0` (never rejects the whole report because of a bad pin).
- [ ] **Step 2:** Keep every rule and save call identical to today's method — only the constructor call changes.
- [ ] **Step 3:** `verifyDirtySpot`: when the incoming `photoPath` is a bare stored name (no separator) and `fileManager.hasPhoto(name)` is true, keep it as-is; when it is a Windows path, accept it only for backwards compatibility and store `Path`-free name via `storePhoto(Files.readAllBytes(...))` **without** using `java.util`. If neither, throw `MissingEvidenceException` as today.
- [ ] **Step 4:** Verify: register a GOV (U-role), add a bin with real coordinates, report a dirty spot with coordinates, restart the app, `/api/spots` still shows both with the same decimals.
- [ ] **Step 5:** Commit: `feat(core): accept coordinates on spot and event creation`

---

### Task 4: Regression pass — points, capacity, reports

**Files:** Modify `backend/src/SmokeTest.java` only if Member 1 has not already updated it (coordinate first; it is their file).

- [ ] **Step 1:** Run the full flow end to end on empty `data/`: register LOCAL + GOV + ORGANIZER → report dirty (coordinates) → GOV verify with photo → `+15` reporter / `+30` verifier → create event → join (Tourist `+20`) → log 4.5 kg (`45`, Level 1, Bali Scout) → `generateSummaryReport()`.
- [ ] **Step 2:** Verify numbers and the two `.txt` files by hand; confirm `cleanup_report.txt` and `ai_log.txt` still appear only when those actions run.
- [ ] **Step 3:** Verify commands:

```bash
cd WIX1002-Knights-of-Bali
javac -d backend/out $(find backend/src -name '*.java') && echo COMPILE-OK
grep -rnE 'java\.util\.(ArrayList|LinkedList|HashMap|HashSet|TreeMap|TreeSet|Vector|List|Map|Set|Collections)|org\.json|com\.google\.gson|com\.fasterxml\.jackson' backend/src && echo BAN-FAIL || echo "PASS: Zero banned collections or JSON libs"
java -cp backend/out SmokeTest
```

- [ ] **Step 4:** Commit: `test(core): verify points and photo flow with coordinates`

---

## Definition of done

- Legacy and new data files both load; saving upgrades lines in place.
- Photos live only under `data/photos/`, ≤ 5 MB, jpg/png by content.
- Old method signatures still work (Member 3's API work can proceed without touching the CLI).
- Full verification output pasted in the PR handoff.
