# Member 2 Checkpoint — Passwords, sessions, credential I/O (2026-12-07)

Handoff record for the public-auth hardening plan
(`docs/plans/2026-12-07-public-auth-hardening.md`, Member 2 scope).
Branch: `feat/public-auth`. Not committed — the branch carries other
members' uncommitted work in the tree, so my changes are left in the
working tree for the integrator (or commit them alone with
`git add backend/src/PasswordUtil.java backend/src/FileManager.java
backend/src/BaliEcoManager.java` + this file).

## What was done

Exactly the Member 2 scope from the plan (§4 / §6 Files Touched):

| File | Change |
| :--- | :--- |
| `backend/src/PasswordUtil.java` | **new** — `newSalt()` (16 SecureRandom bytes → 32 hex), `newToken()` (same, for sessions), `hash(password, salt)` (SHA-256 over salt+password → 64 hex), `verify(password, salt, expectedHash)` (constant-time compare, blank hash always false) |
| `backend/src/FileManager.java` | `loadUsers` now branches on line width: 7-field lines rebuild credentials, old 5-field lines load as legacy accounts. `createUser` gained salt/hash params and passes them via `setPasswordCredentials` (see deviation note). Saves were already 7-field via Member 1's `toFileString()` — untouched. |
| `backend/src/BaliEcoManager.java` | `registerUser(name, role, password)` (min 6 chars enforced); 2-arg `registerUser(name, role)` kept as legacy overload → password-less registration; `authenticate(userId, password)` with legacy first-login self-service migration; session store: parallel `String[]`/`long[]` + `int` counter, 24-hour expiry, `createSession(userId)` / `resolveSession(token)` / `invalidateSession(token)`, expiry pruning + oldest-eviction via the left-shift idiom |

### Deviation from the plan (one, deliberate)

The plan said FileManager would use "Member 1's 5-arg constructor
overload". Member 1's checkpoint then confirmed the four **subclasses
stay untouched** — they only expose 3-arg constructors (`super(userId,
name, points)`), and the 5-arg overload lives on the **abstract**
`User`, which cannot be instantiated directly. So `createUser` builds
the role subclass with the 3-arg constructor and then attaches
credentials via `user.setPasswordCredentials(salt, hash)` — the exact
API Member 1's checkpoint documented for Members 2/3. Same file
format, same object state, no Member 1 file touched twice.

## API of the new code (what Members 3/4 should call)

- `PasswordUtil.newToken()` — 32 hex chars; ApiServer may use this for
  the session token, or just take the token `createSession` returns.
- `manager.registerUser(name, role, password)` — returns the User, or
  `null` for: blank name, unknown role, or password < 6 chars
  (`password == null` means "no password": legacy-style account that
  sets its password at first login). Still throws
  `IllegalStateException` when the user store is full — unchanged.
- `manager.registerUser(name, role)` — old signature kept so the tree
  compiles today (ApiServer/ConsoleMenu/SmokeTest still call it until
  Member 3 rewires them). Registers without credentials.
- `manager.authenticate(userId, password)` — returns the User on
  success, `null` on any failure (unknown ID, wrong password, null
  password, too-short setup password). **Note for ApiServer:**
  a legacy user's first successful login *stores* the offered
  password; report this to the user ("password set on first login")
  if the contract wants the distinction. Recommend replying with a
  generic "invalid user ID or password" on failure so IDs can't be
  probed.
- `manager.createSession(userId)` — returns the token (32 hex), or
  `null` when the userId doesn't exist. Memory-only: a restart logs
  everyone out (safe default; no file format change needed).
- `manager.resolveSession(token)` — returns the userId, or `null` for
  unknown/expired/revoked/blank tokens. This is the single check
  every token-authenticated endpoint needs.
- `manager.invalidateSession(token)` — logout; no-op for unknown
  tokens.
- Constraints: `MIN_PASSWORD_CHARS = 6` (matches the contract's
  "minimum 6 characters"), `MAX_SESSIONS = 500`, session lifetime
  24 h, sessions pruned on create, oldest evicted when full — logins
  can never fail because inactive sessions piled up.

### File format contract (unchanged from Member 1's checkpoint)

`users.txt` line: `ROLE|UserID|Name|Points|Level|salt|hash`
(7 fields; hex-only extras, so `|` can never appear inside them).
Old 5-field lines still load; they reserialise as `...|1||` (empty
trailing pair) on the next save. A legacy account writes empty
fields until its first successful login.

## Verified (real commands, real output)

`data/` seed was snapshotted to `data-backup-m2/` before any test run
(SmokeTest deletes it by design) and restored byte-identical after.

1. `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
   → `COMPILE-OK` (exit 0), re-run after all changes → `FINAL-COMPILE-OK`.
2. Scratch `AuthCheck.java` (45 checks, created in `build-scratch/`,
   deleted after the run): salt/token/hash shape (32/64 hex),
   determinism, salt uniqueness, verify right/wrong/null/blank,
   constant-time path; register with password (plaintext never in
   `users.txt`, 7-field hex line written); short-password rejection;
   legacy 5-field→first-login migration incl. persistence of salt+hash
   and re-login enforcement; session create/resolve/invalidate/
   unknown-user/restart-kills-sessions; ID continuation after restart.
   → `RESULT: 45 passed, 0 failed`.
   (Two initial FAILs were a scratch-test bug — `PrintWriter` writes
   `\r\n` on Windows and the test split on `\n`; fixed the test, not
   the code.)
3. `java -cp backend/out SmokeTest` (regression, all 45 original
   checks incl. restart + capacity boundaries) →
   `RESULT: 45 passed, 0 failed`.
4. Scratch `LegacyLoad.java` against a hand-written **old 5-field**
   `users.txt`: 3 users loaded, `hasPassword()==false`,
   `toFileString()` → `LOCAL|U001|Kadek DesignCheck|0|1||`,
   next ID `U004` (no collision), first-login migrate works and
   persists → all observed in output. Scratch deleted.
5. Ban-check grep over `backend/src` for
   `java.util.(ArrayList|…|Collections)|org.json|gson|jackson`
   → `PASS: Zero banned collections or JSON libs` (PasswordUtil uses
   only `java.security.*` + `java.nio.charset`, which is JDK built-in,
   per the plan §1).
6. `git ls-files --error-unmatch config.txt` →
   `PASS: config.txt is not tracked`.

### Plan item "verify the grow-by-copy array idiom scales"

Checked by inspection + existing tests: every store in
`BaliEcoManager` is fixed-capacity with a clean rejection
(`IllegalStateException`) at the boundary — never grow-by-copy —
and SmokeTest already exercises the 100-user and 200-log boundaries
(including the no-phantom-points check). The new session store
follows the same pattern (fixed 500, evict-oldest after pruning).
Nothing needed changing; the "array-growth case" test the plan lists
under Member 3's SmokeTest extension still applies.

## Not done (out of my scope, per the plan)

- `ApiServer` login/register/token wiring (Member 3) —
  `/api/login` still ignores passwords; nothing on the HTTP surface
  changed yet. Everything they need is listed above.
- `ConsoleMenu` password prompts (Member 3).
- `SmokeTest` auth-case extensions (Member 3) — I ran them in scratch
  instead; feel free to lift the checks into `SmokeTest`.
- Frontends / README demo passwords (Member 4).
- Step 0 contract update (`API_CONTRACT.md`) is still un-started;
  Member 3 leads it.

## Definition of done for this scope — met

- Three files (one new, two edited) within Member 2 ownership only;
  Member 1's `User.java` and all four subclasses untouched.
- Compile, scratch auth suite 45/45, SmokeTest regression 45/45,
  legacy-file migration check, ban-check, secret check: all pass
  with real output above.
- Seed `data/` restored byte-identical; no scratch files left
  (`build-scratch/` and `data-backup-m2/` deleted).
