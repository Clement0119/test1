# Backend Agent Instructions (Java — Knights of Bali FOP Rubric)

Applies to all files under `backend/` and `data/`.

## 1. Zero-Tolerance Java Restrictions
1. **NO Java Collections Framework:**
   - NEVER import or use `ArrayList`, `LinkedList`, `HashMap`, `HashSet`, `TreeMap`, `TreeSet`, `Vector`, `List`, `Map`, `Set`, or `Collections`.
   - Use fixed-size plain arrays + `int` counters everywhere:
     - `BaliEcoManager`: `User[100]`, `BaliSpot[100]`, `CleanupEvent[50]`, `TrashLog[200]`
     - `CleanupEvent`: `String[] participantIds` + `int participantCount`
   - Use `for` loops for searching, Bubble Sort on a copied array for leaderboard ranking, and left-shifting for deletion.
2. **NO External Libraries (Zero JARs):**
   - HTTP server: `com.sun.net.httpserver.HttpServer` (port `8080`).
   - AI HTTP calls: `java.net.HttpURLConnection`.
   - JSON building & parsing: plain `String` concatenation + `indexOf()` / `substring()` ONLY (no Gson/Jackson/org.json).
   - File I/O: `java.io` (`PrintWriter`, `FileWriter`, `BufferedReader`, `FileReader`) and `java.util.Scanner`.

## 2. Exact Domain Rules & OOP Spec (17 Classes)
- **Hierarchy 1 (`User` abstract):** `LocalVolunteer` (`LOCAL`, +15 `"REPORT_VERIFIED"`), `TouristVolunteer` (`TOURIST`, +20 `"JOIN_EVENT"`), `Organizer` (`ORGANIZER`, `canCreateEvent()=true`, +50 `"HOST_EVENT"`), `GovEmployee` (`GOV`, `canVerifyCleanup()=true`, +30 `"VERIFY_CLEANUP"`).
  - Progression in `User.addPoints(int pts)`: `level = (points / 100) + 1`.
  - Badges in `User.getBadgeName()`: `>= 300` -> `"Knight of Bali"`, `>= 150` -> `"Beach Guardian"`, else `"Bali Scout"`.
- **Hierarchy 2 (`BaliSpot` abstract):** `BinSpot` (`BIN`, `binCategories`), `DirtySpot` (`DIRTY`, `reportedByUserId`, `status` = `PENDING`/`CLEANED`, `evidencePhotoPath`).
- **Models:** `CleanupEvent`, `TrashLog`.
- **6 Custom Exceptions (`extends Exception`):**
  - `UnauthorizedAccessException`: non-Organizer creates event, or non-GovEmployee adds bin / verifies cleanup.
  - `MissingEvidenceException`: `photoPath` is null/blank or does not end with `.jpg`, `.jpeg`, or `.png`.
  - `EventFullException`: `event.isFull()` on join.
  - `DuplicateJoinException`: `event.hasParticipant(userId)` on join.
  - `InvalidTrashInputException`: `weightKg <= 0.0 || weightKg > 500.0`. Base points = `(int)(weightKg * 10)`.
  - `AIServiceException`: `config.txt` missing/blank or HTTP/network failure. Must never crash the app; catch and return an offline Bali waste-sorting fallback message.

## 3. Persistent `.txt` File Schemas (`data/`, Pipe-Delimited `|`)
Save immediately after any state mutation and auto-load on startup:
- `data/users.txt`: `ROLE|UserID|Name|Points|Level`
- `data/spots.txt`:
  - `BIN|SpotID|AreaName|Description|BinCategories|NONE`
  - `DIRTY|SpotID|AreaName|Description|ReportedByUserID|Status|EvidencePhotoPath`
- `data/events.txt`: `EventID|Title|Category|Date|MaxCap|ParticipantCount|P1,P2`
- `data/logs.txt`: `LogID|UserID|EventID|TrashType|WeightKg|PointsEarned`
- `data/ai_log.txt`: Append every successful AI reply with timestamp and queried item.
- `data/cleanup_report.txt`: Summary written by `generateSummaryReport()` (total kg, cleaned spots, top volunteers).

## 4. AI Security Rules (`AIHelper.java`)
- Route every AI call exclusively through `public String ask(String prompt) throws AIServiceException`.
- Read `API_KEY` from local `config.txt` (gitignored). Maintain `config.example.txt` with `API_KEY=PASTE_YOUR_KEY_HERE`.

## 5. Mandatory Verification Commands (Windows PowerShell)
Run ALL checks after any backend edit and report actual output:

1. **Compile cleanly:**
   `New-Item -ItemType Directory -Force -Path backend/out | Out-Null; javac -d backend/out (Get-ChildItem -Path backend/src -Recurse -Filter *.java | ForEach-Object { $_.FullName })`

2. **Ban-check Java Collections & JSON libs (must return PASS):**
   `$hits = Select-String -Path (Get-ChildItem -Path backend/src -Recurse -Filter *.java) -Pattern "java\.util\.(ArrayList|LinkedList|HashMap|HashSet|TreeMap|TreeSet|Vector|List|Map|Set|Collections)|org\.json|com\.google\.gson|com\.fasterxml\.jackson"; if ($hits) { $hits; exit 1 } else { "PASS: Zero banned collections or JSON libs" }`

3. **Secret check (must return PASS):**
   `if (git ls-files --error-unmatch config.txt 2>$null) { "FAIL: config.txt is tracked by git!"; exit 1 } else { "PASS: config.txt is not tracked" }`

4. **Bridge & persistence smoke test:**
   Start `java -cp backend/out Main`, verify `Invoke-RestMethod "http://localhost:8080/api/spots"` returns pipe-delimited data, mutate a record, restart `Main`, and confirm reload from `data/*.txt`.