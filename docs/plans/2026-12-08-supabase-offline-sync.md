# Supabase Cloud Sync Implementation Plan

> **For agentic workers:** Execute this plan task-by-task. Steps use
> checkbox (`- [ ]`) syntax for tracking. After each task, run its tests
> and verify the checklist before moving to the next.

**Goal:** Add Supabase (Postgres + Storage) as a shared cloud backend so
every user sees the same data (e.g. a spot the government marked CLEANED
disappears from every volunteer's map), while the app keeps working fully
offline on the existing `data/*.txt` files and syncs up when the network
returns.

**Architecture:** Local-first with a sync journal. `FileManager` and
`BaliEcoManager` stay the single source of truth while offline (WIX1002
plain-arrays/files style is untouched). A new `SupabaseClient` talks to
the Supabase REST API over Java's built-in `HttpClient`. A new
`SyncManager` owns a `data/pending_sync.txt` journal plus a heartbeat
loop: when online it pushes journal entries up and pulls remote changes
down (last-write-wins on `updated_at`, CLEANED status is sticky); when
offline the journal grows and nothing else changes. The C# GUI keeps
talking to the Java `ApiServer` only; the web frontend optionally listens
to Supabase Realtime for live updates.

**Tech Stack:** Java 27 (no external libraries — `java.net.http.HttpClient`
and a hand-rolled minimal JSON reader, matching course constraints),
Supabase Postgres via its REST API (`/rest/v1/`), Supabase Storage for
photos, vanilla JS `supabase-js` (CDN) for web realtime only.

**Spec:** This plan. The user requirement it implements: "today government
has done the dirty spot and it cleaned the marked. Other user or volunteers
can see the spot has been removed... store data one in supabase one in file
manager, so that if the apps go offline file manager can continue do their
work, and once online is back send all the data from file manager to
supabase."

## Global Constraints

- No external Java libraries: `SupabaseClient` uses `java.net.http.HttpClient`
  and a private minimal JSON value reader inside `SupabaseClient.java`.
- `config.txt` stays the single config file; add `SUPABASE_URL` and
  `SUPABASE_ANON_KEY` there. Never commit it (already in `.gitignore`).
  Update `config.example.txt` with placeholder lines and setup comments.
- Supabase Auth is NOT used — the app's own password hashing
  (`PasswordUtil`, `User.getPasswordSalt()/getPasswordHash()`) stays.
- The app must remain 100% functional with no `config.txt` Supabase keys,
  no network, or Supabase unreachable (journal just grows; nothing throws).
- All money paths stay in the existing thread model: `ApiServer` request
  threads call `BaliEcoManager`; `SyncManager` runs its own daemon thread
  and only writes through a small synchronized set of methods.
- File formats on disk do not change shape: the journal is a NEW file
  (`data/pending_sync.txt`), never a modification of the existing
  `users/spots/events/logs.txt` layouts.
- SmokeTest keeps passing (80/80) with Supabase disabled.

## Review Focus

Most likely real-world failure modes the task tests do not already cover:

1. **Journal replay after Supabase returns an HTTP 4xx/5xx for one entry** —
   a reasonable person expects the remaining entries to still be attempted,
   the failing entry retried next cycle, and no data lost. Pinned in
   Task 5, Step 1 (`testReplayStopsAtFirstErrorRemainsQueued`).
2. **Two machines edit the same spot while both offline** — expected:
   last-write-wins by `updated_at`, except `CLEANED` never reverts to
   `PENDING`. Pinned in Task 6, Step 1 (`testCleanedIsSticky`).
3. **Journal entry references a photo file that no longer exists on disk**
   (user cleaned `data/photos` while offline). Expected: sync logs a
   warning and continues, does not block the rest of the flush. Pinned in
   Task 8, Step 1 (`testMissingPhotoDoesNotBlockFlush`).
4. **Supabase returns a row whose `updated_at` is missing or not ISO-8601**
   — expected: row is skipped with a warning, not a crash of the pull.
   Pinned in Task 6, Step 1 (`testPullSkipsRowWithBadTimestamp`).
5. **Heartbeat fires while `ApiServer` is writing through
   `BaliEcoManager`** — expected: no interleaved partial state reaches
   Supabase (journal append is atomic and ordered). Pinned in Task 4,
   Step 1 (`testConcurrentAppendKeepsLinesIntact`).

---

### Task 1: Supabase project + schema SQL

**Files:**
- Create: `docs/supabase/schema.sql`
- Create: `docs/supabase/setup.md`

**Interfaces:**
- Consumes: existing file formats (below) so column names map 1:1.
- Produces: a live Supabase project (URL + anon key in `config.txt`) and
  tables `users`, `spots`, `events`, `trash_logs` that Tasks 4-8 read and
  write through the REST API. Every table gets `updated_at timestamptz`
  and `machine_id text` columns for sync; the file formats stay:

```
users.txt:   ROLE|UserId|Name|Points|PasswordSalt|PasswordHash
spots.txt:   BIN|SpotID|Area|Desc|Bins|NONE|lat|lng
             DIRTY|SpotID|Area|Desc|ReporterID|Status|Photo|lat|lng
events.txt:  EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng
logs.txt:    LogID|UserID|EventID|TrashType|WeightKg|PointsEarned
```

- [ ] **Step 1: Write `docs/supabase/schema.sql`**

Four tables with primary keys matching the file ID columns
(`users.user_id` etc. — spot PK is `spot_id` with a `spot_type` column
for BIN/DIRTY, one table not two). `points_earned` integer,
`weight_kg double precision`, `lat/lng double precision`. Every table:
`updated_at timestamptz not null default now()`, `machine_id text not
null default ''`. `trash_logs` also gets `log_id` PK. No foreign keys
(sync arrives out of order; referential joins are the app's job).

- [ ] **Step 2: Write `docs/supabase/setup.md`**

Numbered steps: create free account at supabase.com (GitHub login), New
Project, open SQL Editor, paste `schema.sql`, Run; copy Project URL and
anon key into `config.txt` as `SUPABASE_URL=` / `SUPABASE_ANON_KEY=`;
include the plan's conflict rules ("CLEANED is sticky",
last-write-wins) as documentation for evaluators.

- [ ] **Step 3: Run the SQL in the Supabase SQL editor and verify**

Expected: "Success. No rows returned", and the four tables appear under
Table Editor with the columns above.

- [ ] **Step 4: Commit**

```bash
git add docs/supabase/schema.sql docs/supabase/setup.md
git commit -m "feat(sync): supabase schema and setup guide"
```

### Task 2: Config loading for Supabase keys

**Files:**
- Modify: `config.example.txt` (append Supabase section)
- Create: `backend/src/SupabaseConfig.java`
- Test: extended `backend/src/SmokeTest.java` (new `=== RUN 5: supabase config ===` section)

**Interfaces:**
- Consumes: the `config.txt` key=value parsing pattern already in
  `AIHelper.readConfigValue()` (read that method; reuse its tolerance:
  missing file, blank lines, `#` comments).
- Produces: `public static SupabaseConfig load()` returning
  `SupabaseConfig` with `String url`, `String anonKey`,
  `boolean enabled()` (true only when url and anonKey are both non-blank
  and url starts with `https://`).

- [ ] **Step 1: Write failing tests appended to SmokeTest's main (RUN 5 section)**

Three checks: (a) write a `config.txt` with both keys → `enabled()` true
and fields parse back; (b) config with only the URL → `enabled()` false;
(c) no config.txt → `enabled()` false, and nothing throws. Delete the
temp `config.txt` afterwards so later runs start clean.

- [ ] **Step 2: Run to verify it fails**

Run: `javac -encoding UTF-8 -d <build> backend/src/*.java backend/src/exceptions/*.java && java -cp <build> SmokeTest`
Expected: FAIL with "cannot find symbol: class SupabaseConfig".

- [ ] **Step 3: Implement `SupabaseConfig.java`**

Static `load()`, private constructor; reads `config.txt` line by line
(same tolerance rules as `AIHelper`), trims values, strips a surrounding
`=` only on the first occurrence.

- [ ] **Step 4: Run the smoke test, expected PASS (83/83)**

- [ ] **Step 5: Commit** — `feat(sync): supabase config loader`

### Task 3: `SupabaseClient` — REST calls

**Files:**
- Create: `backend/src/SupabaseClient.java`
- Test: `backend/src/SupabaseClientTest.java` (new standalone main-style test class, not part of SmokeTest — it hits the network and must be runnable separately)

**Interfaces:**
- Consumes: `SupabaseConfig.load()`.
- Produces (all instance methods on `new SupabaseClient(config)`; all
  return `null`-free values or throw `SupabaseUnavailableException` —
  new class in `backend/src/exceptions/`):
  - `boolean reachable()` — HEAD or tiny GET with 2s timeout; never throws.
  - `String upsert(String table, String jsonRow)` — POST
    `/rest/v1/{table}` with `Prefer: resolution=merge-duplicates`; JSON
    row string built by caller.
  - `String[][] select(String table, String columnsCsv, String filter)` —
    GET `/rest/v1/{table}?select={columnsCsv}&{filter}` (filter may be
    empty), parsed to rows of raw string values (null JSON → empty string).
  - `String uploadPhoto(String fileName, byte[] bytes)` / `byte[] downloadPhoto(String fileName)`
    — Storage API `/storage/v1/object/photos/{fileName}`.
  - `public static String jsonString(String value)` and
    `public static String jsonNumber(double v)` — escaping/encoding
    helpers other classes use to build row JSON.

- [ ] **Step 1: Write `SupabaseClientTest.main` tests**

Checks (skipped with a printed "SKIPPED - no config" exit 0 when
`SupabaseConfig.load().enabled()` is false): upsert one row into
`users`, select it back by `user_id=eq.<id>`, assert the field values
round-trip; `reachable()` true; delete the row via `upsert` of a
tombstone is NOT tested (deletes come later, see Task 7).

- [ ] **Step 2: Run with no config, expected "SKIPPED", exit 0**

- [ ] **Step 3: Implement the minimal JSON reader + the four call methods**

The reader handles only what this app sends/receives: object, string
(with `\"` `\\` `\/` escapes), number, `true/false/null`, arrays,
nested one level. One recursive-descent method per nonterminal, ~120
lines inside `SupabaseClient.java` as private statics. All HTTP through
one `HttpClient` with `connectTimeout(3s)`; headers `apikey` and
`Authorization: Bearer` both set to the anon key.

- [ ] **Step 4: Run with a real config (manual: paste keys first), expected PASS**

Run: `java -cp <build> SupabaseClientTest`

- [ ] **Step 5: Commit** — `feat(sync): supabase rest client with minimal json`

### Task 4: `SyncJournal` — the offline queue

**Files:**
- Create: `backend/src/SyncJournal.java`
- Test: extended SmokeTest (RUN 6 section, no network needed)

**Interfaces:**
- Consumes: nothing new.
- Produces: class `SyncJournal` with
  `void append(String table, String rowId, String jsonRow, String photoFile)` —
  thread-safe (synchronized), appends one line
  `table|rowId|jsonRow|photoFile` to `data/pending_sync.txt` (jsonRow has
  its pipes escaped as `\p` so the line splits cleanly);
  `int size()`, `JournalEntry next()` / `void remove()` (cursor-style
  consumption), `void clearAll()`.

- [ ] **Step 1: Write failing tests (SmokeTest RUN 6)**

`testConcurrentAppendKeepsLinesIntact` (Review Focus #5): append 200
entries from 4 threads; assert `size()==200` and every line splits into
exactly 4 fields after un-escaping. Also: round-trip a row containing
`|` and `\p` in values and assert the parse is lossless; `next()`/
`remove()` consume in FIFO order.

- [ ] **Step 2: Run, expected FAIL (class missing)**

- [ ] **Step 3: Implement `SyncJournal`**

Plain `synchronized` methods over a `FileWriter` opened in append mode
per call (matches FileManager's no-long-lived-handles style); re-read
the file when `size()`/`next()` are called (crash-safe: nothing cached).

- [ ] **Step 4: Run, expected PASS (total checks grow by 4)**

- [ ] **Step 5: Commit** — `feat(sync): pending-sync journal`

### Task 5: `SyncManager` — heartbeat, push, pull

**Files:**
- Create: `backend/src/SyncManager.java`
- Create: `backend/src/exceptions/SupabaseUnavailableException.java` (if not created in Task 3)
- Test: `backend/src/OfflineSyncTest.java` (standalone main, simulates offline by constructing SyncManager with a client whose `reachable()` is stubbed false)

**Interfaces:**
- Consumes: `SupabaseClient` (Task 3), `SyncJournal` (Task 4),
  `BaliEcoManager`'s array readers (`getUserAt(i)/getUserCount()` etc.),
  `FileManager.saveUsers/saveSpots/saveEvents/saveLogs`.
- Produces: class `SyncManager`:
  - `static SyncManager attach(BaliEcoManager manager, FileManager fm)` —
    reads `SupabaseConfig`; if disabled, returns a no-op instance
    (single shared `SyncManager.DISABLED`).
  - `void recordChange(String table, String rowId, String jsonRow, String photoFile)`
    — called by `BaliEcoManager` after each save; when online tries
    direct `upsert` first, on failure appends to the journal.
  - `void startHeartbeat(long periodMs)` — daemon thread: if
    `client.reachable()`, `flushJournal()` then `pullRemote()`.
  - `int flushJournal()` — returns entries successfully pushed; stops at
    the first entry that fails (Review Focus #1), retries next cycle.
  - `void pullRemote()` — `select` each table ordered by `updated_at`,
    merge into local arrays via new `BaliEcoManager` merge methods (see
    Task 6), rewrite files through `FileManager`, and push local rows
    that are NEWER than remote (last-write-wins upsert).
  - `boolean isOnline()` — last heartbeat result, for the GUI banner.

- [ ] **Step 1: Write `OfflineSyncTest.main` tests**

`testReplayStopsAtFirstErrorRemainsQueued`: stub client whose upsert
fails for rowId "S002" only; append 3 entries, flush; assert return 1
(first pushed), `size()==2`, and a second flush after un-stubbing
pushes both. `testOfflineAppendsWithHeartbeat`: reachable()=false,
`recordChange` 3 times, run heartbeat once, assert journal size 3 and
no exceptions. Assert `attach()` with no config returns DISABLED whose
`recordChange` is a silent no-op (app still runs: Global Constraint).

- [ ] **Step 2: Run, expected FAIL**

- [ ] **Step 3: Implement `SyncManager`**

Constructor takes a `SupabaseClient` + journal + manager + fm so the
test can inject the stub. Heartbeat thread is daemon, catches ALL
throwables per cycle, sleeps `periodMs`. Merge-up methods live in
Task 6; until then `pullRemote` is package-visible and can be empty —
the test in this task does not call it.

- [ ] **Step 4: Run, expected PASS**

- [ ] **Step 5: Commit** — `feat(sync): sync manager with offline journal and heartbeat`

### Task 6: Conflict-aware merge into local arrays

**Files:**
- Modify: `backend/src/BaliEcoManager.java` (add merge methods, ~lines 128-135 area)
- Test: extended `OfflineSyncTest`

**Interfaces:**
- Consumes: remote rows as `String[][]` from `SupabaseClient.select`.
- Produces on `BaliEcoManager`:
  - `void mergeRemoteUser(String userId, String role, String name, int points, String salt, String hash, java.time.Instant updatedAt)`
  - `void mergeRemoteSpot(String spotId, String type, String area, String desc, String bins, String reporterId, String status, String photo, double lat, double lng, java.time.Instant updatedAt)`
  - `void mergeRemoteEvent(String eventId, String title, String category, String date, int maxCap, String participantsCsv, double lat, double lng, java.time.Instant updatedAt)`
  - `void mergeRemoteLog(String logId, String userId, String eventId, String type, double weight, int points, java.time.Instant updatedAt)`
  - `java.time.Instant spotUpdatedAt(String spotId)` (and the same for
    the other three) — for last-write-wins comparisons.
- Every model class gets a `java.time.Instant getUpdatedAt()` /
  `setUpdatedAt(Instant)` pair (new field, NOT persisted to file — the
    journal carries timestamps; local-only default `Instant.EPOCH`).

- [ ] **Step 1: Write failing tests**

`testCleanedIsSticky` (Review Focus #2): local spot S001 CLEANED at
T2; remote row S001 PENDING with `updated_at` T3 (newer) → after
`mergeRemoteSpot`, local stays CLEANED. Reverse case: local PENDING T3,
remote CLEANED T2 → becomes CLEANED regardless of age. Also
`testPullSkipsRowWithBadTimestamp` (Review Focus #4): `SyncManager.pullRemote`
with a stubbed client returning a row whose `updated_at` is `not-a-date`
→ row skipped, no throw, other rows merged. Last-write-wins: local user
U001 points 50 T2, remote points 70 T1 → stays 50; remote T3 → becomes 70.

- [ ] **Step 2: Run, expected FAIL**

- [ ] **Step 3: Implement**

Merge = find by id in the plain arrays (existing `findUserById` style
loops); if remote newer: update fields in place for existing, or
`addLoaded*` for new; if local newer: mark row as "push needed" by
appending to the journal (the pull loop calls `recordChange`). Spots:
`if ("CLEANED".equals(local.status) || "CLEANED".equals(remote.status)) status = "CLEANED"`.
Timestamps compare with `Instant.compareTo`.

- [ ] **Step 4: Run all tests, expected PASS (plus SmokeTest still 83+/83+)**

- [ ] **Step 5: Commit** — `feat(sync): last-write-wins merge with sticky cleaned status`

### Task 7: Wire changes into `BaliEcoManager` writes + deletions

**Files:**
- Modify: `backend/src/BaliEcoManager.java` — `registerUser`,
  `addBinSpot`, `reportDirtySpot`, `verifyDirtySpot`, `createEvent`,
  `joinEvent`, `logTrash`, `storeSpotPhoto`
- Modify: `backend/src/ApiServer.java` — construct `SyncManager.attach(...)`
  in `main`/constructor, pass to manager
- Modify: `backend/src/SmokeTest.java` — SmokeTest runs with
  SyncManager.DISABLED implicitly (no config in test env) — add one
  check that `BaliEcoManager` still saves with a DISABLED sync manager
  attached (no exception).

**Interfaces:**
- Consumes: `SyncManager.recordChange` (Task 5), the exact JSON row
  strings for each table built with `SupabaseClient.jsonString/
  jsonNumber` and the schema columns from Task 1.
- Produces: every public write method on `BaliEcoManager` additionally
  calls `sync.recordChange(...)` after the local file save (fire and
  forget — it internally queues on failure). `SyncManager` gains
  `void recordDelete(String table, String rowId)` — journal line with
  empty jsonRow; flush performs `DELETE /rest/v1/{table}?id=eq.{rowId}`.
  Nothing is deleted in the current app flow, so this exists only for
  the sticky-CLEANED design (spots are updated, not deleted) — YAGNI
  check: implement only if a task test needs it; otherwise skip.

- [ ] **Step 1: Write failing test**

`OfflineSyncTest`: with a stub client that queues everything
(reachable=false), call `registerUser("Sync Tester","LOCAL","pw123")`,
`reportDirtySpot(...)` and `logTrash(...)` on a fresh manager; assert
journal size 3 and the three `rowId`s are a new user id, a new spot id,
and a log id; assert each line's jsonRow contains the right table
columns (e.g. `"role":"LOCAL"`, `"status":"PENDING"`).

- [ ] **Step 2: Run, expected FAIL (journal stays empty)**

- [ ] **Step 3: Implement the recordChange calls**

One line per write method, after the existing
`fileManager.save*(this)` call; JSON built inline with the static
helpers; `manager.setSync(sync)` setter added (package-visible field).
Pass the `SyncManager` into `BaliEcoManager` via a new
`BaliEcoManager(FileManager, SyncManager)` constructor overload; the
old single-arg constructor delegates with `SyncManager.DISABLED`.

- [ ] **Step 4: Run, expected PASS; SmokeTest unchanged at 83+**

- [ ] **Step 5: Commit** — `feat(sync): record every write to the journal`

### Task 8: Photo storage upload/download

**Files:**
- Modify: `backend/src/BaliEcoManager.java` — `storeSpotPhoto` (Task 7
  already touches it) and `readSpotPhoto`
- Test: extended `OfflineSyncTest`

**Interfaces:**
- Consumes: `SupabaseClient.uploadPhoto/downloadPhoto` (Task 3).
- Produces: `storeSpotPhoto` tries `sync.uploadPhoto(fileName, bytes)`
  after saving locally (best effort — journal gets a photo entry on
  failure, same `photoFile` field as other entries);
  `readSpotPhoto(fileName)` returns local bytes if the file exists,
  else downloads from Supabase Storage and caches it into
  `data/photos/` before returning.

- [ ] **Step 1: Write failing test**

`testMissingPhotoDoesNotBlockFlush` (Review Focus #3): journal with
entry A (photo file that does not exist) then entry B (row only);
flush with stub upsert-ok; assert B pushed, A remains, size()==1, and
a warning was printed (capture stdout or just assert no exception).
Also `readSpotPhoto` offline-miss path returns null (existing
behaviour preserved when Supabase is disabled).

- [ ] **Step 2: Run, expected FAIL**

- [ ] **Step 3: Implement**

Flush checks `entry.photoFile` — if set and the file is missing, print
warning, skip entry (leave queued for next cycle). Upload path only
when `config.enabled()`.

- [ ] **Step 4: Run, expected PASS**

- [ ] **Step 5: Commit** — `feat(sync): photo storage with local cache fallback`

### Task 9: Web frontend realtime (optional layer)

**Files:**
- Modify: `frontend/web/js/app.js` (and `frontend/web/index.html` for the
  CDN script tag)
- Test: manual browser check per `docs/plans/phase5-checkpoint.md` style
  (evidence screenshot into `docs/plans/evidence/`)

**Interfaces:**
- Consumes: `SUPABASE_URL`/`SUPABASE_ANON_KEY` served by a new
  `GET /api/supabaseConfig` endpoint on `ApiServer` (returns
  `OK|url|anonKey` or `ERROR|Disabled`), `supabase-js` v2 from CDN.
- Produces: when config is enabled, the web map subscribes to
  postgres_changes on the `spots` table and re-fetches `/api/spots` on
  every event (simple, no client-side row merging); an offline banner
  toggled by `SyncManager.isOnline()` exposed via
  `GET /api/syncStatus` → `OK|ONLINE` or `OK|OFFLINE|<queue size>`.

- [ ] **Step 1: Add the two endpoints to `ApiServer`** (`supabaseConfig`,
  `syncStatus`) — pure reads, no test beyond manual curl during demo;
  SmokeTest untouched.

- [ ] **Step 2: Wire `frontend/web/js/app.js`**

If `supabaseConfig` returns `ERROR|Disabled`, skip subscription
silently (app works exactly as today). Otherwise
`supabase.channel('spots').on('postgres_changes', {event:'*',
table:'spots'}, refetchSpots)`.

- [ ] **Step 3: Manual browser verification**

Two browser windows, one logged in as GOV marking a spot cleaned on
machine A → window B's map updates within ~2s. Save screenshot to
`docs/plans/evidence/sync-realtime.png`. Also: stop Wi-Fi, confirm the
OFFLINE banner appears and reporting still works; re-enable, confirm
the banner clears and data syncs.

- [ ] **Step 4: Commit** — `feat(sync): web realtime updates and offline banner`

---

## Verification commands

```bash
javac -encoding UTF-8 -d build backend/src/*.java backend/src/exceptions/*.java
java -cp build SmokeTest            # 80 base + new RUN 5/6 checks
java -cp build OfflineSyncTest      # offline/stub-based sync tests
java -cp build SupabaseClientTest   # SKIPPED without config.txt; full round-trip with keys
```

## Demo script (for the hackathon)

1. Two machines (or two browsers), one as GOV. Volunteer reports a dirty
   spot → pin appears on both maps (realtime).
2. GOV marks it CLEANED → pin disappears from both maps within seconds
   (the user's headline requirement).
3. Kill the network on machine B. Volunteer reports another spot, joins
   an event, logs trash — everything still works locally.
4. Restore the network. Within one heartbeat the journal flushes; machine
   A sees the new spot. Show `data/pending_sync.txt` shrinking to 0 lines.

## Course-constraint note

WIX1002 grading values plain arrays/files/OOP. The local path is
untouched: every array, file format, and the 80-check SmokeTest stay.
Supabase is an additive layer an evaluator can disable by deleting two
lines from `config.txt` — the app degrades to exactly today's behaviour.
