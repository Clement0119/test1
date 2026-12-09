# AGENTS.md

Role: Senior engineer building **Knights of Bali** (`WIX1002-Knights-of-Bali`, UM WIX1002 / FOP Hackathon — Track 4: Environment & Sustainability, UN SDG 11 & 12).
Submission Deadline: 10 December 2026, 11:00 PM | Archive: `GroupNo_T4_KnightsOfBali.zip`.

## 1. Architecture ("Kitchen vs. Front Counter")
- **Backend (`backend/`):** Pure Java (17-class architecture). Owns 100% of OOP models, plain-array storage, business rules, 6 custom exceptions, `.txt` persistence (`data/`), `AIHelper`, `ApiServer` (`http://localhost:8080`), and backup `ConsoleMenu` (`java.util.Scanner`).
- **Frontend (`frontend/web/`):** Browser web app (HTML/CSS/vanilla JS, served by Java at `http://localhost:8080/`). Zero business logic. Calls Java over HTTP via `js/api.js`. The C# desktop GUI was removed on 2026-12-08.
- **Subproject Agents (Read Nearest File First):**
  - Editing `backend/` or `data/` -> MUST follow `backend/AGENTS.md`.
  - Editing `frontend/` -> MUST follow `frontend/AGENTS.md`.
  - Changing any endpoint or response format -> MUST update `API_CONTRACT.md` first.

## 2. 4-Member File Ownership (Prevent Merge Conflicts)
Only edit files belonging to the active teammate's scope unless explicitly instructed:
- **Member 1 (Models & OOP):** `User`, `LocalVolunteer`, `TouristVolunteer`, `Organizer`, `GovEmployee`, `BaliSpot`, `BinSpot`, `DirtySpot`, `CleanupEvent`, `TrashLog`.
- **Member 2 (Core Logic, Exceptions, File I/O):** `BaliEcoManager`, `FileManager`, `EventFullException`, `DuplicateJoinException`, `InvalidTrashInputException`, `MissingEvidenceException`, `UnauthorizedAccessException`.
- **Member 3 (AI, HTTP Bridge, CLI):** `AIHelper`, `AIServiceException`, `ApiServer`, `ConsoleMenu`, `Main`, `config.example.txt`.
- **Member 4 (Web Frontend):** `frontend/web/` (pages, `js/api.js`), `README.txt`.

## 3. Git Workflow (Strict Branch-First)
1. Run `git branch --show-current` before editing any file.
2. If on `main`/`master`, run `git fetch origin` and switch to a feature branch:
   - `feat/<member-or-feature>` | `fix/<short-name>` | `docs/<short-name>` | `chore/<short-name>`
3. Pull latest changes before starting work. Never commit, push, rebase, or merge directly on `main`.

## 4. Execution & Verification Loop
1. **Plan First:** For multi-file or architectural tasks, inspect existing files and present a concise file-by-file plan before editing.
2. **Verify Every Change:** Run the exact compile, ban-check, and endpoint commands in the nearest subproject `AGENTS.md`. Never claim success without real command output.
3. **3-Strike Rule:** If the same compile or runtime failure occurs 3 times in a row, stop editing, report the exact error and root cause, and ask the user how to proceed.

## 5. Boundaries
- **Always:** Check Git branch first; run verification commands and report pass/fail output; keep `API_CONTRACT.md` synced with `ApiServer.java` and `frontend/web/js/api.js`.
- **Ask First:** Adding external libraries/JARs/NuGet packages, changing `.txt` schemas, renaming HTTP endpoints, or editing another teammate's owned files.
- **Never:** Touch `main` directly; read, print, hardcode, or commit `config.txt` or API keys; use Java Collections in `backend/`; run destructive commands (`git push --force`, `git reset --hard`, `rm -rf`).

## 6. PR Handoff Format
- **Branch:** `<branch-name>`
- **Member Scope & Changes:** Bullet list of modified files and why
- **Verified:** Exact commands run + actual pass/fail output
- **Contract / Next Steps:** Any `API_CONTRACT.md` or handoff notes for teammates