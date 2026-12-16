-- Swoll tables for an existing Supabase project. Everything is prefixed swoll_ and touches nothing else.
-- Idempotent: safe to run more than once. Times are epoch milliseconds (bigint) to match the app.

create or replace function public.swoll_owner_policy(tbl text) returns void language plpgsql as $$
begin
  execute format('alter table public.%I enable row level security', tbl);
  execute format('drop policy if exists "owner" on public.%I', tbl);
  execute format(
    'create policy "owner" on public.%I for all to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id)',
    tbl);
  execute format('create index if not exists %I on public.%I (user_id, updated_at)', tbl || '_updated_idx', tbl);
end $$;

create table if not exists public.swoll_user_profile (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  name text not null default '',
  goals text not null default '',
  experience text not null default '',
  days_per_week int not null default 3,
  session_minutes int not null default 45,
  injuries text not null default '',
  units text not null default 'LB',
  current_location text not null default 'GYM',
  body_weight_kg double precision,
  onboarded boolean not null default false,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);
-- Added in app 0.4.0; idempotent so the whole file can be re-run.
alter table public.swoll_user_profile add column if not exists birth_year int;
alter table public.swoll_user_profile add column if not exists sex text;
alter table public.swoll_user_profile add column if not exists height_cm double precision;
-- Added in app 0.5.0.
alter table public.swoll_user_profile add column if not exists birth_date date;
-- Added in app 0.13.0: Coach-saved warm-ups; null uses the app's built-in routine.
alter table public.swoll_user_profile add column if not exists gym_warmup jsonb;
alter table public.swoll_user_profile add column if not exists home_warmup jsonb;

create table if not exists public.swoll_location_equipment (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  location text not null,
  equipment jsonb not null default '[]',
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_programs (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  name text not null,
  description text not null default '',
  weeks int not null,
  is_active boolean not null,
  source text not null,
  created_at bigint not null,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_program_days (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  program_id text not null,
  day_index int not null,
  name text not null,
  focus text not null default '',
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_program_slots (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  day_id text not null,
  position int not null,
  pattern text not null,
  exercise_id text not null,
  sets int not null,
  rep_low int not null,
  rep_high int not null,
  notes text not null default '',
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_workout_sessions (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  program_day_id text,
  name text not null,
  location text not null,
  started_at bigint not null,
  ended_at bigint,
  warmup_done boolean not null default false,
  readiness text not null default 'NORMAL',
  energy int,
  soreness int,
  notes text not null default '',
  active_kcal double precision,
  total_kcal double precision,
  health_connect_record_id text,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);
-- Added in app 0.4.0.
alter table public.swoll_workout_sessions add column if not exists activity text;

create table if not exists public.swoll_session_exercises (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  session_id text not null,
  position int not null,
  slot_id text,
  exercise_id text not null,
  target_sets int not null,
  rep_low int not null,
  rep_high int not null,
  target_weight_kg double precision,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);
-- Added in app 0.18.0: warm-up sets Coach planned; null means none.
alter table public.swoll_session_exercises add column if not exists warmup_sets jsonb;

create table if not exists public.swoll_set_logs (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  session_id text not null,
  session_exercise_id text not null,
  exercise_id text not null,
  set_index int not null,
  weight_kg double precision not null,
  reps int not null,
  rpe int,
  is_warmup boolean not null default false,
  completed_at bigint not null,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_readiness_checkins (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  epoch_day bigint not null,
  energy int not null,
  soreness int not null,
  scale text not null,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

create table if not exists public.swoll_daily_recovery (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  epoch_day bigint not null,
  sleep_minutes int,
  resting_heart_rate double precision,
  hrv_rmssd_ms double precision,
  avg_heart_rate double precision,
  steps bigint,
  weight_kg double precision,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

-- Added in app 0.16.0: every Health Connect metric per day (HealthDays in the app), for Coach and the MCP server.
create table if not exists public.swoll_health_days (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null,
  epoch_day bigint not null,
  data jsonb not null default '{}'::jsonb,
  updated_at bigint not null,
  deleted_at bigint,
  primary key (user_id, id)
);

select public.swoll_owner_policy(t) from unnest(array[
  'swoll_user_profile', 'swoll_location_equipment', 'swoll_programs', 'swoll_program_days',
  'swoll_program_slots', 'swoll_workout_sessions', 'swoll_session_exercises', 'swoll_set_logs',
  'swoll_readiness_checkins', 'swoll_daily_recovery', 'swoll_health_days'
]) as t;

-- Shared exercise library: readable by any signed-in user, written only by the seed script.
create table if not exists public.swoll_exercises (
  id text primary key,
  name text not null,
  pattern text not null,
  primary_muscles jsonb not null,
  secondary_muscles jsonb not null,
  equipment jsonb not null,
  load_type text not null,
  is_compound boolean not null,
  joint_friendly boolean not null,
  setup text not null,
  execution text not null,
  breathing text not null,
  mistake1 text not null,
  mistake2 text not null,
  rep_range_low int not null,
  rep_range_high int not null,
  start_weight_kg double precision not null,
  video_url text
);
alter table public.swoll_exercises enable row level security;
drop policy if exists "read" on public.swoll_exercises;
create policy "read" on public.swoll_exercises for select to authenticated using (true);
