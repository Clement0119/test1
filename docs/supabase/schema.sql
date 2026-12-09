-- ==================== Supabase schema for Knights of Bali ====================
-- Run this once in the Supabase SQL Editor (docs/supabase/setup.md, step 3).
--
-- Column names map 1:1 to the pipe-delimited fields in data/*.txt so the
-- Java SyncManager can translate rows without a mapping layer:
--   users.txt:   ROLE|UserId|Name|Points|Level|Salt|Hash|AvatarPhoto
--   spots.txt:   BIN|SpotID|Area|Desc|Bins|NONE|lat|lng
--                DIRTY|SpotID|Area|Desc|ReporterID|Status|Photo|lat|lng
--   events.txt:  EventID|Title|Category|Date|MaxCap|Count|P1,P2|lat|lng|
--                RewardPoints|OrganizerID|OPEN/COMPLETED
--   logs.txt:    LogID|UserID|EventID|TrashType|WeightKg|PointsEarned
-- (A project created from an older copy of this file: run
--  migration-subak.sql once to add the avatar/event columns.)
--
-- Every table carries updated_at + machine_id for offline sync:
--   last-write-wins by updated_at, and CLEANED spot status is sticky.
-- No foreign keys: journal entries can arrive out of referential order
-- (a trash log may sync before the event it belongs to).

create table if not exists users (
    user_id       text primary key,
    role          text not null,            -- LOCAL | TOURIST | ORGANIZER | GOV
    name          text not null,
    points        integer not null default 0,
    password_salt text not null default '',
    password_hash text not null default '',
    avatar_photo  text,                     -- photo name | 'NONE' | NULL = not sent yet
    streak_days      integer,               -- days in a row with a trash log | NULL = not sent yet
    last_streak_date text,                  -- yyyy-MM-dd (UTC+8) | 'NONE' | NULL
    updated_at    timestamptz not null default now(),
    machine_id    text not null default ''
);

create table if not exists spots (
    spot_id        text primary key,
    spot_type      text not null,           -- BIN | DIRTY
    area           text not null default '',
    description    text not null default '',
    bin_categories text not null default '',-- BIN only ('' for DIRTY)
    reporter_id    text not null default '',-- DIRTY only ('' for BIN)
    status         text not null default '',-- DIRTY only: PENDING | CLEANED
    photo_name     text not null default '',-- file name in data/photos/
    lat            double precision not null default 0,
    lng            double precision not null default 0,
    updated_at     timestamptz not null default now(),
    machine_id     text not null default ''
);

create table if not exists events (
    event_id      text primary key,
    title         text not null,
    category      text not null default '',
    event_date    text not null default '', -- ISO date string, e.g. 2026-12-04
    max_capacity  integer not null default 1,
    participants  text not null default 'NONE', -- CSV of user ids or NONE
    lat           double precision not null default 0,
    lng           double precision not null default 0,
    reward_points integer,                  -- 0..200, NULL = not sent yet
    organizer_id  text,                     -- user id | 'NONE' | NULL
    status        text,                     -- OPEN | COMPLETED | NULL
    poster_photo  text,                     -- cover poster photo name | 'NONE' | NULL
    updated_at    timestamptz not null default now(),
    machine_id    text not null default ''
);

create table if not exists trash_logs (
    log_id        text primary key,
    user_id       text not null,
    event_id      text not null default '',
    trash_type    text not null default '',
    weight_kg     double precision not null default 0,
    points_earned integer not null default 0,
    updated_at    timestamptz not null default now(),
    machine_id    text not null default ''
);

-- Storage bucket for evidence photos (created via SQL for one-shot setup;
-- public read so the web map can render pins' photos without a signed URL).
insert into storage.buckets (id, name, public)
values ('photos', 'photos', true)
on conflict (id) do nothing;

-- Storage access policies: the app talks to the bucket with the
-- publishable/anon key (the Java backend is the business-rule gatekeeper,
-- the cloud is a shared mirror), so anon/authenticated may read, write,
-- update and delete objects in the photos bucket.
create policy "photos public write"  on storage.objects for insert to anon, authenticated with check (bucket_id = 'photos');
create policy "photos public update" on storage.objects for update to anon, authenticated using (bucket_id = 'photos');
create policy "photos public read"   on storage.objects for select to anon, authenticated using (bucket_id = 'photos');
create policy "photos public delete" on storage.objects for delete to anon, authenticated using (bucket_id = 'photos');

-- Realtime: broadcast every change on the sync tables so the web map's
-- pins update on all connected machines instantly (sync.js subscribes to
-- postgres_changes on spots).
alter publication supabase_realtime add table public.users;
alter publication supabase_realtime add table public.spots;
alter publication supabase_realtime add table public.events;
alter publication supabase_realtime add table public.trash_logs;
