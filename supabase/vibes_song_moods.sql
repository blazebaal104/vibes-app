-- Moods of songs ("Che mood ti dà?") and the community mood radio. Applied to ilfncbirzbolanxqfckr as migration vibes_song_moods.
create table public.vibes_song_moods (
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  song_key text not null check (song_key ~ '^deezer:[0-9]{1,20}$'),
  mood text not null check (mood in ('allegro','triste','rilassato','energico','romantico','malinconico','arrabbiato','concentrato','festa','notturno')),
  song jsonb not null check (jsonb_typeof(song) = 'object' and length(song::text) < 1500),
  created_at timestamptz not null default now(),
  primary key (user_id, song_key, mood)
);
create index vibes_song_moods_mood_song_idx on public.vibes_song_moods (mood, song_key);
alter table public.vibes_song_moods enable row level security;
revoke all on public.vibes_song_moods from anon;
grant select, insert, delete on public.vibes_song_moods to authenticated;

create policy "moods read own" on public.vibes_song_moods for select to authenticated using (user_id = (select auth.uid()));
create policy "moods insert own" on public.vibes_song_moods for insert to authenticated
  with check (user_id = (select auth.uid()) and not (select public.vibes_is_banned()));
create policy "moods delete own" on public.vibes_song_moods for delete to authenticated using (user_id = (select auth.uid()));

-- Community songs of a mood, without saying who tagged them. More votes = more likely to be picked.
create function public.vibes_mood_radio(p_mood text, p_lim integer default 80)
returns table (song jsonb, votes integer, mine boolean)
language sql volatile security definer set search_path = '' as $$
  select (array_agg(m.song order by m.created_at))[1], count(*)::integer, bool_or(m.user_id = (select auth.uid()))
  from public.vibes_song_moods m
  where m.mood = p_mood and (select auth.uid()) is not null
  group by m.song_key
  order by -ln(1 - random()) / count(*)
  limit least(greatest(coalesce(p_lim, 80), 1), 200);
$$;

create function public.vibes_mood_counts()
returns table (mood text, songs integer, mine integer)
language sql stable security definer set search_path = '' as $$
  select m.mood, count(distinct m.song_key)::integer, (count(*) filter (where m.user_id = (select auth.uid())))::integer
  from public.vibes_song_moods m where (select auth.uid()) is not null group by m.mood;
$$;
revoke all on function public.vibes_mood_radio(text, integer) from public, anon;
revoke all on function public.vibes_mood_counts() from public, anon;
grant execute on function public.vibes_mood_radio(text, integer) to authenticated;
grant execute on function public.vibes_mood_counts() to authenticated;
