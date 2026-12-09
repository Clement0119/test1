# Member 1 Checkpoint — User credentials model (2026-12-07)

Handoff record for the public-auth hardening plan
(`docs/plans/2026-12-07-public-auth-hardening.md`, Member 1 scope).
Branch: `feat/public-auth`. Not yet committed — the branch has other
members' uncommitted work in the tree, so the change is left staged-in-
working-tree for the integrator (or commit it alone with
`git add backend/src/User.java` + this file).

## What was done

One file changed, exactly the Member 1 scope from the plan
(§4 "Member 1 (Models & OOP)" / §6 Files Touched):

| File | Change |
| :--- | :--- |
| `backend/src/User.java` | Added private `passwordSalt` / `passwordHash` fields; `toFileString()` appends them as fields 6–7; new 5-arg constructor overload; `setPasswordCredentials(salt, hash)`; getters; `hasPassword()` |

The four subclasses (`LocalVolunteer`, `TouristVolunteer`,
`Organizer`, `GovEmployee`) are **untouched** — they still call the
3-arg `super(...)`, which now initialises the credential fields to
`""`. Inheritance/polymorphism demo preserved.

### API of the new code (what Members 2/3 should call)

- `new User(userId, name, points)` — unchanged behaviour; credentials
  start empty (`""`/`""`).
- `new User(userId, name, points, passwordSalt, passwordHash)` —
  overload for `FileManager` to rebuild users from 7-field
  `users.txt` lines. For old 5-field lines, pass `""` for both (or
  use the 3-arg constructor — same result).
- `setPasswordCredentials(String salt, String hash)` — Member 2 calls
  this from `registerUser(...)` (with `PasswordUtil` output) and from
  the first-login legacy migration. `null` is normalised to `""`, so
  a null can never print the text `null` into `data/users.txt`.
- `getPasswordSalt()` / `getPasswordHash()` — read-only access for
  `authenticate(userId, password)` verification.
- `boolean hasPassword()` — `false` while the account has no stored
  credentials; Member 2 uses it to tell "legacy user, offer the
  first-login password setup" apart from "wrong password".

### File format contract

`toFileString()` now emits **7 fields**:
`ROLE|UserID|Name|Points|Level|passwordSalt|passwordHash`
(e.g. `GOV|U003|Gov DesignCheck|0|1|a1b2c3|deadbeef`).
A user without a password writes two **empty trailing fields**
(`...|0|1||`), never a shorter line, so `split("\\|", -1)` always
sees the same width. Salt/hash are plain hex from `PasswordUtil`
(only `0-9a-f`), so the pipe format stays safe. Old 5-field lines
still load with the **current** `FileManager` (its
`parts.length >= 5` check passes and fields 6–7 are ignored), but
credentials on a 7-field line are dropped on reload until Member 2
wires the new overload into `loadUsers`/`createUser` — that is their
step, not mine.

## Verified (real commands, real output)

Run from the repo root, after the change:

1. `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
   → `COMPILE-OK` (exit 0).
2. `java -cp backend/out SmokeTest` →
   `RESULT: 45 passed, 0 failed` (all 45 assertions; includes the
   restart-from-`data/` reload run and the capacity boundary run).
3. Ban-check grep over `backend/src` for
   `java.util.(ArrayList|…|Collections)|org.json|gson|jackson`
   → `PASS: Zero banned collections or JSON libs`.
4. `git ls-files --error-unmatch config.txt` → not tracked
   (`PASS: config.txt is not tracked`).
5. Scratch program (created, run, then deleted) loading the legacy
   5-field `data/users.txt` and exercising the new members:
   - 3 users loaded; each legacy line serialises as 7 fields with
     empty trailing pair, `hasPassword()==false`.
   - `setPasswordCredentials("a1b2c3","deadbeef")` →
     `GOV|U003|Gov DesignCheck|0|1|a1b2c3|deadbeef`,
     `hasPassword()==true`.
   - `setPasswordCredentials(null,null)` → normalised back to
     empty fields, `hasPassword()==false`.
   - `data/users.txt` byte-identical after the run (the scratch app
     never triggered a save).

## Incident + recovery: SmokeTest wiped the seed data

`SmokeTest` deliberately deletes `data/*.txt` at start **and** end of
its run (see its `deleteFile(...)` calls). The `data/` folder is
gitignored, so the seeded demo state (3 users, 3 spots, 2 events, 0
logs — the phase-8 "final state") existed only on disk and was gone
after the verification run.

Recovered it as follows, and current `data/` matches the phase-8
snapshot counts:

- `users.txt` — from the file content read before the run:
  `LOCAL|U001|Kadek DesignCheck|0|1`, `ORGANIZER|U002|Org DesignCheck|100|2`,
  `GOV|U003|Gov DesignCheck|0|1`.
- `spots.txt` + `events.txt` — fetched from the user's own
  still-running backend on `http://localhost:8080`
  (`/api/spots`, `/api/events`; those responses are verbatim
  `toFileString()` lines, and the server pre-dates this change, so
  they equal the old 5/8/9-field file bytes exactly):
  KUTA bin S001, SANUR dirty S002, CANGGU dirty S003, events E001
  Sunrise Beach Sweep (20 cap), E002 Coral Reef Cleanup (15 cap).
  Trailing newlines restored (`PrintWriter.println` writes them).
- `logs.txt` — recreated empty (0 logs per the phase-8 state).
- `data/photos/` — already empty; untouched.

**Heads-up for Members 2/3 (their scope, not done here):** before
running `SmokeTest` in future sessions, snapshot `data/` (the
phase-8 sessions did this); it eats the seed files by design.

## Notes for the next member (Member 2 — core logic)

- `PasswordUtil.java` should produce hex-only salt + hash; the model
  stores them opaquely and never hashes anything itself.
- In `FileManager.loadUsers`, branch on `parts.length`: `>= 7` →
  build with the new 5-arg `createUser(..., parts[5], parts[6])`;
  5-field legacy lines → 3-arg path (equivalent to passing `""`).
  Always save via `toFileString()` (now always 7 fields).
- `BaliEcoManager.authenticate(userId, password)`: use
  `hasPassword()` first — `false` means the legacy first-login
  migration path (accept-and-set), `true` means
  `PasswordUtil.verify(password, salt, hash)` against the getters.
- `registerUser` should call `setPasswordCredentials(...)` right
  after constructing the subclass instance.

## Definition of done for this scope — met

- `User.java` updated; subclasses untouched; no files outside
  Member 1 ownership modified (scratch `CredCheck.java` was created
  under `build-scratch/` and deleted after the run).
- Compile, SmokeTest 45/45, ban-check, secret check: all pass with
  real output above.
