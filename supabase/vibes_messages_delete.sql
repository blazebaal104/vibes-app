-- Vibes: lets the sender delete their own chat messages (for both people).
-- Without this policy the app still lets users delete messages, but only from their own device.
drop policy if exists "vibes delete own messages" on public.vibes_messages;
create policy "vibes delete own messages" on public.vibes_messages
  for delete to authenticated using (sender_id = (select auth.uid()));
