# Supabase Setup for Knights of Bali (5 minutes)

Supabase is a free cloud Postgres database. This app uses it as a shared
copy of the `data/*.txt` files so every user sees the same map, and it
keeps working fully offline (local files stay the source of truth; a
journal syncs up when the network returns).

## Steps

1. **Create a free account** at https://supabase.com (Sign in with
   GitHub works; the free tier is plenty for a hackathon).

2. **New project**: any name (e.g. `knights-of-bali`), generate a
   database password (not needed by the app), pick the region closest
   to you, wait ~1 minute for provisioning.

3. **Create the tables**: open **SQL Editor** in the left sidebar, click
   **New query**, paste the whole of `docs/supabase/schema.sql`, click
   **Run**. Expected: "Success. No rows returned". You should then see
   four tables (`users`, `spots`, `events`, `trash_logs`) under
   **Table Editor**.

4. **Get the keys**: **Project Settings → API**. Copy the **Project URL**
   and the **anon public** key (the `anon` one, NOT the `service_role`
   key — that one bypasses all access rules and must never leave the
   server).

5. **Add to config.txt** (project root; same file as your ILMU API key):

   ```
   SUPABASE_URL=https://xxxx.supabase.co
   SUPABASE_ANON_KEY=eyJhbGci...
   ```

6. **Restart the app** (`Run Knights of Bali.bat`). The console prints
   a sync heartbeat status; with no keys the app runs exactly as
   before — Supabase is fully optional.

## Already have a project? Add the Subak columns (once)

Projects created before 8 Dec 2026 lack the columns for profile pictures
and event points / organizer / completed status. In the Supabase
dashboard open **SQL Editor → New query**, paste the whole of
`docs/supabase/migration-subak.sql`, click **Run**. The running app picks
the columns up within a few seconds (the console prints
`[Sync] Cloud has the Subak columns`). Until then everything else syncs
and those fields simply stay on each machine.

The same file also adds the **streak and poster columns**
(`users.streak_days`, `users.last_streak_date`, `events.poster_photo`).
If you ran an older copy of the migration, run the current file once
more: it only adds what is missing. The console then prints
`[Sync] Cloud has the streak and poster columns`. Favorite events are
never synced; they stay in `data/favorites.txt` on each computer.

## How sync works (for evaluators)

- **Offline**: the app keeps writing `data/*.txt` through FileManager,
  exactly the original WIX1002 design. Every change is also appended to
  `data/pending_sync.txt` (one pipe-delimited line per change).
- **Online**: changes are pushed straight to Supabase and the journal
  stays empty.
- **Reconnect**: within one heartbeat (~5 s) the journal is replayed to
  Supabase, then remote changes are pulled back into the local files.
- **Conflicts**: last-write-wins by the row's `updated_at` timestamp
  (every local change stamps its row with the current time), with two
  exceptions — a spot marked `CLEANED` never goes back to `PENDING`, and an
  event marked `COMPLETED` never reopens.
- **Photos**: stored in the Supabase `photos` bucket when online; kept
  in `data/photos/` when offline and uploaded on reconnect.

## Turning it off

Add an empty `SUPABASE_URL=` line to `config.txt`. The app degrades to the
plain file-based behaviour with zero code changes. (A `config.txt` with
no `SUPABASE_URL` line at all — e.g. one holding only the ILMU `API_KEY` —
uses the team project from `config.example.txt`.)

## Other devices (no setup needed)

The team's Supabase URL and publishable key are committed in
`config.example.txt` — they are public by design (the same key ships in
every browser that opens the web app). So a fresh clone on any device
syncs out of the box: `SupabaseConfig` falls back to `config.example.txt`
when `config.txt` has no `SUPABASE_*` lines. Only add lines to
`config.txt` to override the project (e.g. your own test project).
