-- ==================== Subak migration (run ONCE) ====================
-- Adds the columns the Subak web app needs so these also sync between
-- users: profile pictures, daily streaks (🔥), and each event's reward
-- points, organizer, completed status and cover poster.
--
-- How: Supabase dashboard -> SQL Editor -> New query -> paste this whole
-- file -> Run. Expected: "Success. No rows returned". Safe to run twice.
-- The running app notices the new columns within a few seconds; no
-- restart needed.
--
-- The columns are deliberately nullable with NO default: NULL means "not
-- sent yet" (rows written before this migration), so the app never
-- overwrites a local picture or event points with blanks. The app itself
-- always sends a value:
--   avatar_photo   stored photo name, or 'NONE' for no picture
--   reward_points  0..200 points paid to each volunteer on completion
--   organizer_id   user id of the organizer, or 'NONE'
--   status         'OPEN' or 'COMPLETED' (COMPLETED never goes back)
--   streak_days    consecutive days with a trash log (0 = none)
--   last_streak_date  last lit day as yyyy-MM-dd (Bali time), or 'NONE'
--   poster_photo   stored photo name of the event's cover poster, or 'NONE'

alter table public.users  add column if not exists avatar_photo  text;
alter table public.events add column if not exists reward_points integer;
alter table public.events add column if not exists organizer_id  text;
alter table public.events add column if not exists status        text;

-- Added with the streak / poster update. If you already ran the lines
-- above, running the whole file again only adds these three.
alter table public.users  add column if not exists streak_days      integer;
alter table public.users  add column if not exists last_streak_date text;
alter table public.events add column if not exists poster_photo     text;

-- Make the REST API see the new columns straight away.
notify pgrst, 'reload schema';
