# AI_HANDOFF.md — Knights of Bali, project context for AI agents

> **Why this file exists:** you (the receiving AI agent) are being given this document
> so you understand what this project is, how it is built, how to run it, and where it
> currently hurts — **without having to reverse-engineer the codebase first.**
> Your most likely job is **not routine coding**: the owner mainly wants to discuss
> *current issues, bottlenecks, and ideas* — e.g. "the app can't realistically be used
> by everyone because it requires a local Java backend" — and wants your brainstorming
> on how to fix that, or how to reshape the idea to make it better. A dedicated section
> at the end lists the known pain points to react to. Please **do not self-assume**
> facts that contradict this file; ask the owner when something here is unclear.

---

## 1. What this project is

**Knights of Bali** (`WIX1002-Knights-of-Bali`) is a group submission for the
**WIX1002 FOP Hackathon at Universiti Malaya**.

- **Track:** Track 4 — Environment & Sustainability (UN SDG 11 & 12).
- **Theme:** a gamified Bali eco-cleanup app. Users report dirty spots (with photo
  proof), volunteers join cleanup events and log collected trash, organizers create
  events and generate impact reports, and government employees manage bin spots and
  verify cleanups. Points, levels and badges reward participation. An AI "Waste
  Sorter" (ILMU API, a Malaysian LLM by YTL AI Labs) tells users which Bali bin an
  item belongs in, and a multimodal photo check rejects "rubbish reports" whose photo
  shows no rubbish.
- **Team:** 4 members, each owning a slice of the codebase (see §5).
- **Deadline:** **10 December 2026, 11:00 PM.** Submission archive format:
  `GroupNo_T4_KnightsOfBali.zip`.
- **Repo:** GitHub `25003036-ai/WIX1002-Knights-of-Bali`. Current checked-out branch:
  `feat/public-auth` with **uncommitted work-in-progress** on top (the git status
  shows many modified backend files plus untracked `README.txt`, `Run Knights of
  Bali.bat`, `backend/src/PasswordUtil.java`, `docs/DEPLOYMENT.md`). Treat the
  working tree, not the last commit, as the current state.

**The one-sentence summary:** a pure-Java "kitchen" backend that owns 100% of the
logic and data, serving a plain-text HTTP API on `localhost:8080`, consumed by two
thin clients — a C# Windows Forms desktop GUI and a vanilla HTML/JS web frontend.

## 2. Architecture ("Kitchen vs. Front Counter")

### Backend (`backend/`) — pure Java, no external libraries
- 17-class architecture in `backend/src/` plus a small `exceptions/` package.
- Owns **all** OOP models, business rules, plain-array storage (no Java Collections —
  there is a ban-check grep for this), `.txt` persistence in `data/`, the
  `AIHelper` (ILMU API client), and `ApiServer` (hand-rolled HTTP server on
  `http://localhost:8080`).
- `ConsoleMenu.java` is a `java.util.Scanner` text menu kept as a backup/graded
  interface; `SmokeTest.java` is the backend self-check.
- Persistence: `data/users.txt`, `spots.txt`, `events.txt`, `trashlog.txt`,
  `ai_log.txt`, photos in `data/photos/`. All gitignored; created on first save.

### Frontends (`frontend/`) — thin clients, zero business logic
- `frontend/KnightsOfBaliUI/` — C# (.NET 8, Windows Forms) desktop GUI styled like a
  phone app: Welcome/Sign-in → Map (OpenStreetMap via Leaflet inside WebView2,
  refreshed every 5 s from `/api/spots`), Events, Eco (leaderboard + impact report),
  AI sorter, Profile. Webcam capture via AForge DirectShow; GPS via Windows location
  with a tap-the-map fallback. A local `session.txt` in
  `%LOCALAPPDATA%\KnightsOfBali` remembers the login **token** (never the password)
  for auto-login.
- `frontend/web/` — a browser frontend served by the same Java server at
  `http://localhost:8080/` (`StaticServer.java`). It speaks the exact same pipe
  protocol as the C# client; no endpoint differences.
- All client↔server communication goes through one pipe-delimited text protocol
  (see §4). All points/levels/badges are computed **only in Java**; clients just
  echo them.

### Roles & permissions (enforced in Java, mirrored in the UI)
- **LOCAL / TOURIST volunteers:** report dirty spots (with photo), join events, log
  trash.
- **ORGANIZER:** create events (+50 pts), impact report, event location.
- **GOV employee:** add bin spots, verify cleanups with photo proof (+30 pts).
- User hierarchy: abstract `User` + subclasses `LocalVolunteer`, `TouristVolunteer`,
  `Organizer`, `GovEmployee`.

## 3. How to run it (Windows, from the project root)

1. **Compile the Java backend**
   `javac -d backend/out backend/src/*.java backend/src/exceptions/*.java`
2. **Start the backend** (keep the window open; serves port 8080 + console menu)
   `java -cp backend/out Main`
   It prints: `[ApiServer] Running at http://localhost:8080/api/`
3. **Build and launch the C# GUI** (second window)
   `dotnet run --project frontend/KnightsOfBaliUI`
   Requires the .NET 8 SDK on Windows 10 20H1+. NuGet packages: `Microsoft.Web.WebView2`
   (map view) and `AForge.Video.DirectShow` (webcam). If .NET 8 was installed
   per-user (`%USERPROFILE%\.dotnet`), always launch via `dotnet run` or set
   `DOTNET_ROOT=%USERPROFILE%\.dotnet` — the built exe fails with "You must install
   .NET" otherwise. The app is DPI-unaware by design (fixed 96-dpi layout, Windows
   scales the whole window).
4. **Or just the web frontend:** with the backend running, open
   `http://localhost:8080/` in any browser. Leaflet is vendored locally; map *tiles*
   need internet (pins still render offline, with a notice).
5. **AI features (optional):** copy `config.txt` from `config.example.txt` in the
   project root and set `API_KEY=sk-...` (ILMU API key from
   https://console.ilmu.ai). `config.txt` is gitignored and must never be committed.
   Without a key everything still works; AI endpoints reply `FALLBACK|<offline advice>`.
6. **`Run Knights of Bali.bat`** (project root) automates the startup sequence.
7. **Convenience scripts:** `java -cp backend/out SmokeTest` runs the backend
   self-check; `dotnet test frontend/KnightsOfBaliUI.Tests` runs the C# parsing tests.
8. **Deployment beyond one machine** is documented in `docs/DEPLOYMENT.md`: copy the
   folder to a small Linux VM, JDK 17+, set `SERVER_HOST=0.0.0.0` + `API_KEY` in
   `config.txt`, open port 8080, run under `nohup`. TLS is deliberately *not* in the
   Java code — put Caddy/nginx in front if HTTPS is ever needed.

**Demo accounts** (seeded in `data/users.txt`, password set on first login, min 6
chars, stored as salted SHA-256):
`U001` LOCAL `bali001` · `U002` ORGANIZER `bali002` · `U003` GOV `bali003`.
With a fresh empty `data/` folder there are no users at all — register from the
Welcome screen.

## 4. The API contract (the heart of the project)

`API_CONTRACT.md` in the repo root is the **authoritative, must-stay-in-sync**
specification. Summary so you can reason without opening it:

- Base URL `http://localhost:8080`. URL-encode all query values.
- **Response conventions:** success `OK|field|field|...`; lists are one
  pipe-delimited record per line or `EMPTY`; errors `ERROR|<ExceptionName>|<message>`
  (exception name shown verbatim to the user); AI offline `FALLBACK|<advice>`.
- **Auth:** login = user ID + password → `OK|role|userId|name|points|level|badge|token`
  (token = 32 hex chars, valid 24 h, **memory-only**: a backend restart logs everyone
  out). Every state-changing endpoint takes `token=`. A bare `userId=` bypass is
  accepted **only when the server is bound to localhost** (so ConsoleMenu/SmokeTest
  keep working); with `SERVER_HOST=0.0.0.0` the bypass is off and tokens are
  mandatory.
- **Main endpoints:** `/api/login`, `/api/register`, `/api/logout`,
  `/api/leaderboard`, `/api/spots` (BIN rows = 8 fields, DIRTY rows = 9 fields, with
  `|lat|lng` always last), `/api/addBin`, `/api/reportDirty`, `/api/verifyPhoto`
  (AI verdict `rubbish|clean|unsure`), `/api/cleanSpot`, `POST /api/photo` (raw
  jpg/png body, max 5 MB, magic-byte checked), `GET /api/photo`, `/api/events`,
  `/api/createEvent`, `/api/joinEvent`, `/api/logTrash`, `/api/askAI`,
  `/api/pendingCount`, `/api/report` (organizer impact summary).
- Coordinates are decimal degrees, 6 decimals; `0|0` means "location unknown" and
  the client falls back to area-name placement.
- Read-only endpoints are public; everything state-changing requires auth.
- Photo filenames are portable names inside `data/photos/`, never absolute paths.

## 5. Course constraints (WIX1002 compliance — do not break these)

These are **graded requirements**, not stylistic preferences:

1. **Pure Java backend, zero external libraries/JARs.** Hashing uses only the JDK
   (`MessageDigest`/`SecureRandom` in `PasswordUtil.java`).
2. **Plain arrays + int counters, no `java.util` collections** in the backend
   (there is a grep ban-check for this in `backend/AGENTS.md`).
3. **`.txt` file persistence**, reloaded on every restart.
4. **A `Scanner` text menu** (`ConsoleMenu.java`) must keep working.
5. **Custom exceptions with graceful handling**:
   `UnauthorizedAccessException`, `InvalidTrashInputException`,
   `MissingEvidenceException`, `EventFullException`, `DuplicateJoinException`,
   `AIServiceException`.
6. **Abstract `User` + polymorphic subclasses** (role rules via overrides).
7. **`AIHelper.ask(String)` with an `AIServiceException` fallback** and
   `ai_log.txt` logging — offline fallback is an intended, graded behavior.
8. C# side may use only the approved NuGet packages (WebView2, AForge).

Any proposal you make should either respect these constraints or explicitly flag
which constraint it breaks and why that trade-off is worth it (e.g. "for a real
product after the hackathon, replace X").

## 6. Team file ownership & working rules (from AGENTS.md)

- **Member 1 (Models & OOP):** `User`, `LocalVolunteer`, `TouristVolunteer`,
  `Organizer`, `GovEmployee`, `BaliSpot`, `BinSpot`, `DirtySpot`, `CleanupEvent`,
  `TrashLog`.
- **Member 2 (Core logic, exceptions, file I/O):** `BaliEcoManager`, `FileManager`,
  all custom exceptions except `AIServiceException`.
- **Member 3 (AI, HTTP bridge, CLI):** `AIHelper`, `AIServiceException`,
  `ApiServer`, `ConsoleMenu`, `Main`, `config.example.txt`.
- **Member 4 (C# GUI):** everything under `frontend/`, `README.txt`.
- Workflow: strict branch-first git (never commit on `main`), pull before work,
  update `API_CONTRACT.md` *before* changing any endpoint, verify every change with
  the real compile/run commands, never read/commit `config.txt` or API keys, never
  use destructive git commands. `AGENTS.md` (root) and `backend/AGENTS.md` /
  `frontend/AGENTS.md` hold the full rules — read the nearest one before editing.

## 7. Known issues & bottlenecks — the part you will most likely be asked about

The owner's stated focus: *"the crashing idea and technical [reality] that this app
cannot be applicable to everyone due to the Java backend — brainstorm how to fix
this or what we can modify on our idea to make it better."* The honest starting
facts:

1. **Reachability bottleneck (the big one).** The whole app depends on one
   hand-written Java HTTP server that someone must compile and run on a machine.
   Out of the box it binds to `localhost`, so *only the machine running the backend*
   can use the app (the desktop GUI talks to `localhost:8080`). Real end users —
   tourists with phones, volunteers in the field — would each need to run a JDK and
   the backend themselves, which is unrealistic. Mitigations that already exist but
   are only partial: `SERVER_HOST=0.0.0.0` + LAN access, the browser web frontend
   (so phones at least need no install), and `docs/DEPLOYMENT.md` (a small cloud VM
   running the Java server). The app is still a single server, single point of
   failure, one machine's `.txt` files.
2. **No real deployment/hosting yet.** No cloud instance, domain, or CI. Sessions
   are memory-only (backend restart logs everyone out). Data is flat `.txt` files
   with no concurrency control beyond the single-threaded server — fine for a demo,
   not for real scale.
3. **Platform lock-in on the desktop client.** The C# WinForms GUI is Windows-only
   (.NET 8 SDK, WebView2 runtime, AForge webcam, Windows location service). The web
   frontend is the cross-platform story, but it depends on the same Java backend.
4. **Plain HTTP, no TLS, demo-grade auth.** Passwords are salted SHA-256 hashes
   (good for the course rules), but transport is plain HTTP and tokens live in
   memory. `DEPLOYMENT.md` itself calls this out: for anything beyond the hackathon,
   a reverse proxy (Caddy/nginx) is needed.
5. **External dependencies for full features:** map tiles and the ILMU AI API need
   internet; both degrade gracefully (pins still render; `FALLBACK|` advice) but the
   AI photo verification is skipped when offline — a "clean photo" can then never be
   auto-rejected.
6. **Hackathon-constraint tension.** The very rules that make it a good WIX1002
   submission (no external libraries, plain arrays, `.txt` files, hand-rolled HTTP
   server) are what make it hard to productionize. Any "make it usable by everyone"
   proposal likely has to either (a) work within the constraints for the graded
   version and propose a separate post-hackathon architecture, or (b) consciously
   break a constraint and say so. The owner is aware of this tension and wants ideas
   on both sides.
7. **Timeline pressure.** Deadline is 10 Dec 2026 (this handoff is written
   8 Dec 2026) and the working tree has uncommitted WIP on `feat/public-auth` — big
   architectural rewrites are probably out of scope for the submission itself;
   pitch ideas that can be *presented/documented* now even if built later.

**What the owner wants from you:** brainstorming — how to fix or work around the
"everyone must run Java" problem (e.g. hosting options compatible with the
constraints, architecture changes, pivoting/reshaping the product idea), plus
identification of other weaknesses and concrete improvement suggestions. When
something is not stated here or in the repo docs, **ask the owner instead of
assuming.**

## 8. Key files cheat-sheet

| File | What it is |
| :--- | :--- |
| `README.md` | Short how-to-run guide (compile backend → start it → `dotnet run` the GUI) |
| `README.txt` | Member 4's long, detailed feature/build/demo doc — the richest single doc |
| `AGENTS.md` | Working rules, member ownership, git workflow, verification loop |
| `API_CONTRACT.md` | **Authoritative** HTTP API spec (endpoints, auth, formats) |
| `backend/AGENTS.md`, `frontend/AGENTS.md` | Per-subproject rules incl. compile/ban-check commands |
| `docs/DEPLOYMENT.md` | How to host the Java server on a small cloud VM |
| `docs/plans/` | Phase/member checkpoints, plan docs, and evidence screenshots |
| `config.example.txt` | Template for `config.txt` (`API_KEY`, optional `MODEL`, `SERVER_HOST`) |
| `Run Knights of Bali.bat` | One-click Windows launcher |
| `data/` | All runtime data (`users.txt`, `spots.txt`, `events.txt`, `trashlog.txt`, `ai_log.txt`, `photos/`) — gitignored |
| `backend/out/` | Compiled `.class` files (build output, safe to regenerate) |

---

*Written 8 Dec 2026 as a handoff for AI agents. If this file conflicts with the
repo's own docs, trust the repo docs for technical detail and flag the difference
to the owner.*
