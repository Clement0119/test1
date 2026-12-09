# Member 3 — API Bridge, CLI & AI (Map Endpoints) Implementation Plan

> **For agentic workers:** Follow the order. `API_CONTRACT.md` is updated **before** code for every endpoint change (repo rule, `AGENTS.md` §1). Each task ends with a compile + a real `curl` reply pasted into the handoff.

**Goal:** Expose the new coordinates and the photo store over `http://localhost:8080` in the same plain-text style the GUI already parses, without breaking any existing endpoint.

**Architecture:** `ApiServer.route()` gains one path (`/api/photo`, GET + POST). Three existing endpoints accept new optional parameters (`reportDirty`, `createEvent`, `cleanSpot`), and two list endpoints grow fields at the end (`spots`, `events`). Everything stays `|`-delimited UTF-8 text; no JSON, no new jar.

**Tech Stack:** `com.sun.net.httpserver.HttpServer`, `InputStream`/`OutputStream`, `Integer.parseInt`/`Double.parseDouble`, 4-thread executor as today.

**Spec:** `docs/plans/member-1-models.md` (line formats), `docs/plans/member-2-core-logic.md` (manager overloads and `FileManager.storePhoto/readPhoto`), `docs/plans/member-4-gui.md` (what the client consumes).

## Global Constraints

- Only edit `ApiServer.java`, `ConsoleMenu.java`, `Main.java`, `AIHelper.java`, `AIServiceException.java`, `config.example.txt`, `API_CONTRACT.md`.
- **No `java.util` collections, no JSON library** — the ban check must keep printing `PASS`. Query parsing stays the existing `split("&")` + `param()` loop.
- Every reply keeps the existing shapes: `OK|…`, `ERROR|<ExceptionName>|<message>`, `FALLBACK|…`, `EMPTY`. Only `/api/photo` GET returns bytes.
- Keep `synchronized (manager)` around every non-AI route and the 4-thread executor (a slow `/api/askAI` must not freeze reports).
- Never log or echo an API key; `config.txt` stays untracked.
- Change the contract file first, then code, then `SmokeTest`/curl notes.

## Review Focus

1. **`GET /api/photo?name=../../config.txt`** → `ERROR|NotFound|No such photo`, never file bytes.
2. **`POST /api/photo` with 12 MB** → `ERROR|InvalidInput|Photo too large`, no partial file left in `data/photos/`.
3. **Old client asking for `/api/spots`** → rows now have 8/9 fields; anything that indexes fields 0–6 still works because the new fields are last.
4. **`lat=abc` or `lat=999`** → never a 500; falls back to `0,0` and the report still succeeds.
5. **Server under two simultaneous reports** → no `ArrayIndexOutOfBounds`; the manager lock keeps the plain arrays safe.

---

### Task 1: Update `API_CONTRACT.md` first

**Files:** Modify `API_CONTRACT.md`

- [ ] **Step 1:** Record the new field counts:
  - `/api/spots` → `BIN|id|area|desc|categories|NONE|lat|lng` (8) and `DIRTY|id|area|desc|reporter|status|photo|lat|lng` (9). State that `lat=lng=0` means unknown.
  - `/api/events` → `EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng` (9), `MaxCap` stays index 4 and `Count` index 5.
- [ ] **Step 2:** Document the new parameters and endpoint (exact text in Task 2's table).
- [ ] **Step 3:** Add the note "the C# client parses both old and new widths" so nobody 'fixes' the extra fields away.
- [ ] **Step 4:** Commit: `docs(api): document coordinates and photo endpoints`

---

### Task 2: `/api/photo` (upload + serve) and coordinate parameters

**Files:** Modify `backend/src/ApiServer.java`

**Interfaces:**
- Consumes: `fileManager.storePhoto(byte[], String)`, `fileManager.readPhoto(String)`, manager overloads from Member 2.
- Produces (contract Member 4 codes against):

| Endpoint | Params | Reply |
|---|---|---|
| `POST /api/photo` | `userId`, body = raw jpg/png ≤ 5 MB | `OK|S002_1732000123.jpg` |
| `GET /api/photo` | `name` | image bytes, `Content-Type: image/jpeg` or `image/png`; `ERROR|NotFound|No such photo` |
| `GET /api/reportDirty` | `userId, area, desc, lat?, lng?, photo?` | `OK|S002|Dirty spot reported` |
| `GET /api/createEvent` | `userId, title, category, date, maxCap, lat?, lng?` | `OK|E001|Event created` |
| `GET /api/cleanSpot` | `userId, spotId, photo` | `OK|Spot marked CLEANED` |
| `GET /api/spots` | – | rows with `|lat|lng` |
| `GET /api/events` | – | rows with `|lat|lng` |

- [ ] **Step 1:** Add `/api/photo` to `route()` **before** the manager lock, as its own branch: GET serves bytes, POST reads the body.
- [ ] **Step 2:** POST handler: reject `Content-Length > 5 MB` with `ERROR|InvalidInput|Photo too large`; read the body fully into a `byte[]` with a growing-copy loop (no `ByteArrayOutputStream` restriction applies — it is `java.io`, but a plain array keeps the "no collections" style); call `storePhoto`; `null` → `ERROR|InvalidInput|Unsupported photo format (jpg or png only)`.
- [ ] **Step 3:** GET handler: `readPhoto(name)`; `null` → `ERROR|NotFound|No such photo`; otherwise `sendBytes(exchange, bytes, contentTypeFromName(name))`. Keep the existing text `sendText` untouched.
- [ ] **Step 4:** Add `private double coord(String query, String name)` → `0.0` on missing/`NumberFormatException`/NaN/Infinity/out-of-range; use it in `reportDirty` and `createEvent` and pass the values to the manager overloads. Optional `photo` on `reportDirty` is passed through unchanged.
- [ ] **Step 5:** Verify:

```bash
# backend running: java -cp backend/out Main
curl -s "http://localhost:8080/api/reportDirty?userId=U001&area=Kuta%20Beach&desc=Plastic%20bottle&lat=-8.718&lng=115.1686"
curl -s "http://localhost:8080/api/spots"
printf '\xff\xd8\xff\xe0fakejpg' > /tmp/t.jpg
curl -s --data-binary @/tmp/t.jpg "http://localhost:8080/api/photo?userId=U001"
curl -s -o /tmp/back.jpg -w '%{content_type}\n' "http://localhost:8080/api/photo?name=<name-from-previous-reply>"
curl -s "http://localhost:8080/api/photo?name=../../config.txt"
```

Expected: `OK|S00x|Dirty spot reported`, a spots line ending in `|-8.718000|115.168600`, `OK|<name>.jpg`, `image/jpeg`, then `ERROR|NotFound|No such photo`.

- [ ] **Step 6:** Commit: `feat(api): coordinate params and photo upload/serve endpoints`

---

### Task 3: `ConsoleMenu` and `Main` still work

**Files:** Modify `backend/src/ConsoleMenu.java` (only if Member 2's overloads were not backwards compatible), `backend/src/Main.java`

- [ ] **Step 1:** Confirm the CLI compiles unchanged against the old 3/4/5-argument manager methods; if a signature changed, update the menu to pass `0, 0` and say so in the handoff.
- [ ] **Step 2:** Add a menu line (optional, only if cheap) "5. Show spots on a map" that prints area + coordinates as text — useful when the GUI is not running.
- [ ] **Step 3:** Verify the CLI on empty `data/`: register, report, join, log, exit, restart, `data/*.txt` reload with the same numbers.
- [ ] **Step 4:** Commit: `fix(cli): keep console menu in step with coordinate overloads`

---

### Task 4: Integration with Member 4

**Files:** none (message only)

- [ ] **Step 1:** Post the exact sample replies (from Task 2's curl output) to Member 4 in the PR handoff; the client will switch from area-name pins to real coordinates only when these are live.
- [ ] **Step 2:** Confirm to Member 4 that `/api/spots` keeps fields 0–6 stable and that `0|0` means "unknown".
- [ ] **Step 3:** Verify final state:

```bash
cd WIX1002-Knights-of-Bali
javac -d backend/out $(find backend/src -name '*.java') && echo COMPILE-OK
grep -rnE 'java\.util\.(ArrayList|LinkedList|HashMap|HashSet|TreeMap|TreeSet|Vector|List|Map|Set|Collections)|org\.json|com\.google\.gson|com\.fasterxml\.jackson' backend/src && echo BAN-FAIL || echo "PASS: Zero banned collections or JSON libs"
git ls-files --error-unmatch config.txt >/dev/null 2>&1 && echo TRACKED-FAIL || echo "PASS: config.txt is not tracked"
```

- [ ] **Step 4:** Commit: `chore(api): hand off map contract to frontend`

---

## Definition of done

- `API_CONTRACT.md` matches the server exactly (field counts, params, replies).
- All seven rows of Task 2's table verified with real `curl` output in the handoff.
- Existing endpoints unchanged for old callers (`/api/login`, `/api/register`, `/api/leaderboard`, `/api/joinEvent`, `/api/logTrash`, `/api/pendingCount`, `/api/report`, `/api/askAI`).
