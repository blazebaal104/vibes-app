-- Vibes: "chi ha ascoltato" for your own published songs.
-- Run once in Supabase → SQL Editor (project perlospam696@gmail.com).
--
-- vibes_listens is (rightly) readable only by its owner, so the publisher cannot
-- count other people's listens with a plain select. This RPC runs as definer but
-- returns rows ONLY when the caller is the user who published the track:
-- anyone else (or a track that does not exist) gets an empty list.
--
-- A "listen" here is a vibes_listens row: the app only writes one after at least
-- a third of the song was really heard, and never during a private session.

alter table public.vibes_profiles add column if not exists avatar_url text;

-- uploads are played with track id "vup:<upload id>", so listens carry
-- song_key "deezer:vup:<upload id>" (matched by suffix, whatever the prefix)
create index if not exists vibes_listens_song_key_idx
  on public.vibes_listens (song_key);

create or replace function public.vibes_track_listeners(item uuid)
returns table (
  user_id uuid,
  username text,
  display_name text,
  avatar_color text,
  avatar_emoji text,
  avatar_url text,
  plays bigint,
  minutes bigint,
  last_at bigint
)
language sql stable security definer set search_path = public as $$
  select l.user_id,
         p.username,
         p.display_name,
         p.avatar_color,
         p.avatar_emoji,
         p.avatar_url,
         count(*) as plays,
         (coalesce(sum(l.ms), 0) / 60000) as minutes,
         max(l.at) as last_at
  from vibes_listens l
  join vibes_profiles p on p.id = l.user_id
  where exists (
          select 1 from vibes_uploads u
          where u.id = item and u.user_id = (select auth.uid())
        )
    and l.song_key like '%:vup:' || item::text
  group by l.user_id, p.username, p.display_name, p.avatar_color, p.avatar_emoji, p.avatar_url
  order by plays desc, last_at desc
  limit 100;
$$;

revoke execute on function public.vibes_track_listeners(uuid) from public, anon;
grant execute on function public.vibes_track_listeners(uuid) to authenticated;
