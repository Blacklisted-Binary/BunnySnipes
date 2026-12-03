-- BunnySnipes casual leaderboard.
-- Public client-side score submissions are forgeable; use this only for casual scores.

create table if not exists public.bunnysnipes_scores (
  id uuid primary key default gen_random_uuid(),
  player_name text not null
    check (char_length(btrim(player_name)) between 1 and 8),
  score integer not null
    check (score >= 0),
  mode text not null default 'classic',
  created_at timestamptz not null default now()
);

alter table public.bunnysnipes_scores
  add column if not exists mode text not null default 'classic';

alter table public.bunnysnipes_scores
  drop constraint if exists bunnysnipes_scores_mode_check;
alter table public.bunnysnipes_scores
  add constraint bunnysnipes_scores_mode_check
  check (mode in ('classic', 'time-attack', 'endurance', 'workshop'));

create index if not exists bunnysnipes_scores_mode_score_created_idx
  on public.bunnysnipes_scores (mode, score desc, created_at asc);

alter table public.bunnysnipes_scores enable row level security;

drop policy if exists "Read BunnySnipes leaderboard" on public.bunnysnipes_scores;
create policy "Read BunnySnipes leaderboard"
  on public.bunnysnipes_scores
  for select
  to anon
  using (true);

drop policy if exists "Submit BunnySnipes scores" on public.bunnysnipes_scores;
create policy "Submit BunnySnipes scores"
  on public.bunnysnipes_scores
  for insert
  to anon
  with check (
    char_length(btrim(player_name)) between 1 and 8
    and score >= 0
    and mode in ('classic', 'time-attack', 'endurance', 'workshop')
  );

grant usage on schema public to anon;
grant select, insert on public.bunnysnipes_scores to anon;

-- Anonymous per-level timings power optional local-vs-worldwide game stats.
create table if not exists public.bunnysnipes_level_stats (
  id bigint generated always as identity primary key,
  mode text not null
    check (mode in ('classic', 'time-attack', 'endurance')),
  level_number integer not null
    check (level_number between 1 and 10000),
  duration_ms integer not null
    check (duration_ms between 1 and 86400000),
  created_at timestamptz not null default now()
);

create index if not exists bunnysnipes_level_stats_mode_level_idx
  on public.bunnysnipes_level_stats (mode, level_number);

alter table public.bunnysnipes_level_stats enable row level security;

drop policy if exists "Read BunnySnipes level timings" on public.bunnysnipes_level_stats;
create policy "Read BunnySnipes level timings"
  on public.bunnysnipes_level_stats
  for select
  to anon
  using (true);

drop policy if exists "Submit BunnySnipes level timings" on public.bunnysnipes_level_stats;
create policy "Submit BunnySnipes level timings"
  on public.bunnysnipes_level_stats
  for insert
  to anon
  with check (
    mode in ('classic', 'time-attack', 'endurance')
    and level_number between 1 and 10000
    and duration_ms between 1 and 86400000
  );

grant select, insert on public.bunnysnipes_level_stats to anon;

create or replace view public.bunnysnipes_level_averages
with (security_invoker = true) as
select
  mode,
  level_number,
  count(*)::integer as sample_size,
  round(avg(duration_ms))::integer as average_ms,
  min(duration_ms)::integer as best_ms
from public.bunnysnipes_level_stats
group by mode, level_number;

grant select on public.bunnysnipes_level_averages to anon;
