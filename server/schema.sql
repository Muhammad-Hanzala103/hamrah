-- SPDX-License-Identifier: LicenseRef-Hamrah
--
-- The whole server of Hamrah: tables, rules and functions. Run it once in the SQL editor of a new Supabase project; it can
-- be run again after a change, because it only creates what is missing and replaces the functions.
--
-- What the server knows:     accounts, chosen names and figures, groups and who is in them, times.
-- What it cannot read:       records, shares, gifts and files. They arrive sealed and are opened on phones only.
-- What it decides by itself: who may write to whom, who belongs to a group, when a gift opens, how much one account may store.
--
-- Everything lives in the schema "hamrah", which is not reachable from outside. Phones call the functions in "public" and
-- read or delete their own rows of "records"; there is no other way in.

create schema if not exists hamrah;
revoke all on schema hamrah from public, anon, authenticated;

-- ---------------------------------------------------------------------------------------------------------------- tables

-- Limits that whoever runs the server may change with a plain update.
create table if not exists hamrah.limits (name text primary key, value bigint not null);
insert into hamrah.limits (name, value) values
  ('group_members', 30), ('groups_per_person', 20),
  ('invite_days', 7), ('invite_uses', 10), ('code_tries_per_hour', 10),
  ('record_bytes', 262144), ('records_bytes_per_person', 20971520), ('records_per_call', 500),
  ('share_bytes', 262144), ('gift_bytes', 262144), ('gifts_waiting', 100),
  ('files_bytes_per_person', 52428800), ('nudges_per_hour', 20),
  ('khatms_per_group', 5), ('goals_per_group', 5),
  ('questions_per_day', 30), ('questions_per_day_all', 1400)
on conflict (name) do nothing;

create table if not exists hamrah.people (
  id uuid primary key references auth.users (id) on delete cascade,
  name text not null check (char_length(name) between 1 and 40),
  avatar int not null default 0 check (avatar between 0 and 99),
  -- The public half of the keys of the account; empty after "start again" until the phone has sent the new one.
  key text not null default '' check (char_length(key) <= 200),
  -- The day a child turns 13. Never the date of birth, and only for children.
  child_until date,
  guardian uuid references hamrah.people (id) on delete set null,
  -- Goes up with everything new for this person. Holding this row also keeps parallel writes in order.
  tick bigint not null default 0,
  used_bytes bigint not null default 0,
  made_at timestamptz not null default now()
);
create index if not exists people_guardian on hamrah.people (guardian);

create table if not exists hamrah.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 1 and 40),
  made_at timestamptz not null default now()
);

create table if not exists hamrah.members (
  group_id uuid not null references hamrah.groups (id) on delete cascade,
  person_id uuid not null references hamrah.people (id) on delete cascade,
  is_admin boolean not null default false,
  joined_at timestamptz not null default clock_timestamp(),
  primary key (group_id, person_id)
);
create index if not exists members_person on hamrah.members (person_id);

-- Codes are kept as hashes only, so that nobody who sees the table can use them.
create table if not exists hamrah.codes (
  hash bytea primary key,
  group_id uuid unique references hamrah.groups (id) on delete cascade,
  child_id uuid unique references hamrah.people (id) on delete cascade,
  ends_at timestamptz not null,
  uses_left int not null,
  check ((group_id is null) <> (child_id is null))
);

create table if not exists hamrah.tries (person_id uuid not null references hamrah.people (id) on delete cascade, at timestamptz not null default clock_timestamp());
create index if not exists tries_person on hamrah.tries (person_id, at);

create table if not exists public.records (
  owner uuid not null default auth.uid() references hamrah.people (id) on delete cascade,
  kind text not null check (kind ~ '^[a-z]{1,20}$'),
  name text not null check (char_length(name) between 1 and 100),
  data text not null,
  server_ms bigint not null,
  primary key (owner, kind, name)
);
create index if not exists records_new on public.records (owner, kind, server_ms, name);

create table if not exists hamrah.shares (
  owner uuid not null references hamrah.people (id) on delete cascade,
  recipient uuid not null references hamrah.people (id) on delete cascade,
  category text not null check (category ~ '^[A-Z_]{1,20}$'),
  version int not null,
  until_ms bigint,
  -- Null once the owner has stopped it. The row stays, so that an old permission of another phone cannot bring it back.
  data text,
  primary key (owner, recipient, category),
  check (owner <> recipient)
);
create index if not exists shares_recipient on hamrah.shares (recipient);

create table if not exists hamrah.gifts (
  id text primary key check (char_length(id) between 1 and 64),
  sender uuid not null references hamrah.people (id) on delete cascade,
  recipient uuid not null references hamrah.people (id) on delete cascade,
  unlock_ms bigint not null,
  stub text not null,
  inside text,
  deleted boolean not null default false,
  server_ms bigint not null,
  check (sender <> recipient)
);
create index if not exists gifts_recipient on hamrah.gifts (recipient, server_ms);
create index if not exists gifts_sender on hamrah.gifts (sender);

create table if not exists hamrah.nudges (
  sender uuid not null references hamrah.people (id) on delete cascade,
  recipient uuid not null references hamrah.people (id) on delete cascade,
  at timestamptz not null default clock_timestamp(),
  primary key (sender, recipient)
);
create index if not exists nudges_recipient on hamrah.nudges (recipient);

-- One reading of the whole Quran, shared out among a group.
create table if not exists hamrah.khatms (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references hamrah.groups (id) on delete cascade,
  title text not null default '' check (char_length(title) <= 60),
  ends_on date,
  made_by uuid references hamrah.people (id) on delete set null,
  made_at timestamptz not null default now()
);
create index if not exists khatms_group on hamrah.khatms (group_id);
create table if not exists hamrah.khatm_parts (
  khatm_id uuid not null references hamrah.khatms (id) on delete cascade,
  part int not null check (part between 1 and 30),
  person_id uuid references hamrah.people (id) on delete set null,
  is_done boolean not null default false,
  primary key (khatm_id, part)
);

-- A number that a group reaches together. Who has added how much is nobody's business: only the sum leaves the server.
create table if not exists hamrah.goals (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references hamrah.groups (id) on delete cascade,
  kind text not null check (kind ~ '^[A-Z_]{1,20}$'),
  title text not null default '' check (char_length(title) <= 60),
  target bigint not null check (target between 1 and 1000000000),
  ends_on date,
  made_by uuid references hamrah.people (id) on delete set null,
  made_at timestamptz not null default now()
);
create index if not exists goals_group on hamrah.goals (group_id);
create table if not exists hamrah.goal_counts (
  goal_id uuid not null references hamrah.goals (id) on delete cascade,
  person_id uuid not null references hamrah.people (id) on delete cascade,
  amount bigint not null check (amount >= 0),
  primary key (goal_id, person_id)
);

create table if not exists hamrah.questions (
  person_id uuid not null references hamrah.people (id) on delete cascade,
  day date not null,
  asked int not null,
  primary key (person_id, day)
);

alter table hamrah.limits enable row level security;
alter table hamrah.people enable row level security;
alter table hamrah.groups enable row level security;
alter table hamrah.members enable row level security;
alter table hamrah.codes enable row level security;
alter table hamrah.tries enable row level security;
alter table hamrah.shares enable row level security;
alter table hamrah.gifts enable row level security;
alter table hamrah.nudges enable row level security;
alter table hamrah.khatms enable row level security;
alter table hamrah.khatm_parts enable row level security;
alter table hamrah.goals enable row level security;
alter table hamrah.goal_counts enable row level security;
alter table hamrah.questions enable row level security;
revoke all on all tables in schema hamrah from public, anon, authenticated;

alter table public.records enable row level security;
revoke all on public.records from public, anon, authenticated;
grant select, delete on public.records to authenticated;
drop policy if exists "own records are read" on public.records;
create policy "own records are read" on public.records for select to authenticated using (owner = (select auth.uid()));
drop policy if exists "own records are deleted" on public.records;
create policy "own records are deleted" on public.records for delete to authenticated using (owner = (select auth.uid()));

-- --------------------------------------------------------------------------------------------------------------- helpers

create or replace function hamrah.most(what text) returns bigint language sql stable set search_path = '' as $$
  select value from hamrah.limits where name = what
$$;

-- "42501" reaches the phone as "refused".
create or replace function hamrah.refuse(why text) returns void language plpgsql set search_path = '' as $$
begin
  raise exception '%', why using errcode = '42501';
end $$;

create or replace function hamrah.is_child(person hamrah.people) returns boolean language sql stable set search_path = '' as $$
  select person.child_until is not null and person.child_until > current_date
$$;

-- The caller. Refused without a profile, and for a child that no grown-up has agreed for unless [waiting] is allowed.
create or replace function hamrah.me(waiting boolean default false) returns hamrah.people language plpgsql stable security definer set search_path = '' as $$
declare found_one hamrah.people;
begin
  select * into found_one from hamrah.people where id = auth.uid();
  if found_one.id is null then perform hamrah.refuse('no profile'); end if;
  if not waiting and hamrah.is_child(found_one) and found_one.guardian is null then perform hamrah.refuse('a parent has to agree first'); end if;
  return found_one;
end $$;

create or replace function hamrah.together(one uuid, other uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from hamrah.members a join hamrah.members b on a.group_id = b.group_id where a.person_id = one and b.person_id = other and one <> other
  )
$$;

-- The next moment for one person: never the same twice and never going back, whatever else runs at the same time.
create or replace function hamrah.touch(person uuid) returns bigint language sql security definer set search_path = '' as $$
  update hamrah.people set tick = greatest(tick + 1, (extract(epoch from clock_timestamp()) * 1000)::bigint) where id = person returning tick
$$;

create or replace function hamrah.touch_group(which uuid) returns void language plpgsql security definer set search_path = '' as $$
declare someone uuid;
begin
  -- Always in the same order, so that two groups never wait for each other.
  for someone in select person_id from hamrah.members where group_id = which order by person_id loop perform hamrah.touch(someone); end loop;
end $$;

-- Ten signs without those that look alike. gen_random_uuid() takes its bytes from the random source of the system.
create or replace function hamrah.new_code() returns text language plpgsql volatile set search_path = '' as $$
declare
  signs constant text := 'ABCDEFGHJKMNPQRSTVWXYZ0123456789';
  bytes bytea := uuid_send(gen_random_uuid());
  code text := '';
begin
  -- Bytes 6 and 8 hold the version of the uuid and are left out.
  for place in 0..5 loop code := code || substr(signs, (get_byte(bytes, place) & 31) + 1, 1); end loop;
  for place in 10..13 loop code := code || substr(signs, (get_byte(bytes, place) & 31) + 1, 1); end loop;
  return substr(code, 1, 5) || '-' || substr(code, 6);
end $$;

create or replace function hamrah.hash_of(code text) returns bytea language sql immutable set search_path = '' as $$
  -- However it was typed: small letters, spaces, the letter O for zero, I or L for one.
  select sha256(convert_to(translate(regexp_replace(upper(code), '[^A-Z0-9]', '', 'g'), 'OILU', '011V'), 'UTF8'))
$$;

-- Looks a code up and counts the try, so that codes cannot be guessed.
create or replace function hamrah.use_code(code text, for_child boolean) returns hamrah.codes language plpgsql security definer set search_path = '' as $$
declare found_one hamrah.codes;
begin
  delete from hamrah.tries where at < now() - interval '1 hour';
  if (select count(*) from hamrah.tries where person_id = auth.uid()) >= hamrah.most('code_tries_per_hour') then return null; end if;
  select * into found_one from hamrah.codes c
    where c.hash = hamrah.hash_of(code) and c.ends_at > now() and c.uses_left > 0 and (c.child_id is not null) = for_child for update;
  if found_one.hash is null then
    insert into hamrah.tries (person_id) values (auth.uid());
    return null;
  end if;
  update hamrah.codes c set uses_left = c.uses_left - 1 where c.hash = found_one.hash;
  return found_one;
end $$;

-- ------------------------------------------------------------------------------------------- what happens by itself

-- Two people without a common group have nothing to do with each other any more.
create or replace function hamrah.part(one uuid, other uuid) returns void language plpgsql security definer set search_path = '' as $$
declare gift record;
begin
  if hamrah.together(one, other) then return; end if;
  delete from hamrah.shares where (owner = one and recipient = other) or (owner = other and recipient = one);
  delete from hamrah.nudges where (sender = one and recipient = other) or (sender = other and recipient = one);
  for gift in
    select id, recipient from hamrah.gifts
    where not deleted and unlock_ms > extract(epoch from now()) * 1000 and ((sender = one and recipient = other) or (sender = other and recipient = one))
  loop
    update hamrah.gifts set deleted = true, inside = null, server_ms = coalesce(hamrah.touch(gift.recipient), server_ms) where id = gift.id;
  end loop;
end $$;

create or replace function hamrah.after_leaving() returns trigger language plpgsql security definer set search_path = '' as $$
declare someone uuid;
begin
  for someone in select person_id from hamrah.members where group_id = old.group_id order by person_id loop
    perform hamrah.part(old.person_id, someone);
    perform hamrah.touch(someone);
  end loop;
  perform hamrah.touch(old.person_id);
  -- What was taken and not read is free for others again.
  update hamrah.khatm_parts p set person_id = null from hamrah.khatms k
    where k.id = p.khatm_id and k.group_id = old.group_id and p.person_id = old.person_id and not p.is_done;
  if not exists (select 1 from hamrah.members where group_id = old.group_id) then
    delete from hamrah.groups where id = old.group_id;
  elsif not exists (select 1 from hamrah.members where group_id = old.group_id and is_admin) then
    -- Somebody has to be able to invite and remove: the longest member, a grown-up if there is one.
    update hamrah.members set is_admin = true where group_id = old.group_id and person_id = (
      select m.person_id from hamrah.members m join hamrah.people p on p.id = m.person_id
      where m.group_id = old.group_id order by hamrah.is_child(p), m.joined_at limit 1
    );
  end if;
  return null;
end $$;
drop trigger if exists after_leaving on hamrah.members;
create trigger after_leaving after delete on hamrah.members for each row execute function hamrah.after_leaving();

-- When the account of a grown-up goes, the children it answered for need another one.
create or replace function hamrah.after_consent() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if old.guardian is not null and new.guardian is null and hamrah.is_child(new) then
    delete from hamrah.members where person_id = new.id;
  end if;
  return null;
end $$;
drop trigger if exists after_consent on hamrah.people;
create trigger after_consent after update of guardian on hamrah.people for each row execute function hamrah.after_consent();

-- How much of the server one account uses. Kept as a sum, because counting everything at every call would be slow.
create or replace function hamrah.count_added() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update hamrah.people p set used_bytes = p.used_bytes + n.bytes from (select owner, sum(octet_length(data))::bigint as bytes from added group by owner) n where p.id = n.owner;
  return null;
end $$;
create or replace function hamrah.count_gone() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update hamrah.people p set used_bytes = greatest(0, p.used_bytes - n.bytes) from (select owner, sum(octet_length(data))::bigint as bytes from gone group by owner) n where p.id = n.owner;
  return null;
end $$;
create or replace function hamrah.count_changed() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  update hamrah.people p set used_bytes = greatest(0, p.used_bytes + n.bytes) from (
    select owner, sum(bytes)::bigint as bytes
    from (select owner, octet_length(data) as bytes from added union all select owner, -octet_length(data) from gone) both_sides group by owner
  ) n where p.id = n.owner;
  return null;
end $$;
drop trigger if exists count_added on public.records;
create trigger count_added after insert on public.records referencing new table as added for each statement execute function hamrah.count_added();
drop trigger if exists count_gone on public.records;
create trigger count_gone after delete on public.records referencing old table as gone for each statement execute function hamrah.count_gone();
drop trigger if exists count_changed on public.records;
create trigger count_changed after update on public.records referencing new table as added old table as gone for each statement execute function hamrah.count_changed();

-- ------------------------------------------------------------------------------------------------- account and groups

-- The caller, their groups, and the people in them. Nothing in it says what anybody shares.
create or replace function public.my_circle() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'me', (
      select jsonb_build_object(
        'id', p.id, 'name', p.name, 'key', p.key, 'isChild', hamrah.is_child(p), 'isApproved', not hamrah.is_child(p) or p.guardian is not null, 'guardian', p.guardian,
        'children', coalesce((
          select jsonb_agg(jsonb_build_object('id', c.id, 'name', c.name, 'avatar', c.avatar, 'key', c.key, 'isChild', true) order by c.name)
          from hamrah.people c where c.guardian = p.id and hamrah.is_child(c)
        ), '[]'::jsonb)
      ) from hamrah.people p where p.id = auth.uid()
    ),
    'groups', coalesce((
      select jsonb_agg(jsonb_build_object('id', g.id, 'name', g.name, 'members', (
        select jsonb_agg(jsonb_build_object('id', m.person_id, 'isAdmin', m.is_admin) order by m.joined_at) from hamrah.members m where m.group_id = g.id
      )) order by g.made_at)
      from hamrah.groups g join hamrah.members mine on mine.group_id = g.id where mine.person_id = auth.uid()
    ), '[]'::jsonb),
    'people', coalesce((
      select jsonb_agg(jsonb_build_object('id', p.id, 'name', p.name, 'avatar', p.avatar, 'key', p.key, 'isChild', hamrah.is_child(p)) order by p.name)
      from hamrah.people p where hamrah.together(auth.uid(), p.id)
    ), '[]'::jsonb)
  )
$$;

create or replace function public.set_profile(new_name text, new_avatar int, new_key text, child_until date default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  before hamrah.people;
  clean text := left(btrim(regexp_replace(coalesce(new_name, ''), '[[:cntrl:]]', '', 'g')), 40);
  someone uuid;
begin
  if auth.uid() is null then perform hamrah.refuse('not signed in'); end if;
  if clean = '' then clean := '–'; end if;
  select * into before from hamrah.people where id = auth.uid();
  if before.id is null then
    insert into hamrah.people (id, name, avatar, key, child_until) values (auth.uid(), clean, new_avatar, new_key, set_profile.child_until);
  else
    -- Another phone of the same account must not replace the keys unseen: that is what start_again() is for.
    if before.key <> '' and before.key <> new_key then perform hamrah.refuse('the account has other keys'); end if;
    update hamrah.people p set
      name = clean, avatar = new_avatar, key = new_key,
      -- A child does not grow up by typing another date.
      child_until = case when hamrah.is_child(before) then greatest(before.child_until, set_profile.child_until) else set_profile.child_until end
    where p.id = before.id;
    if before.name <> clean or before.avatar <> new_avatar or before.key <> new_key then
      for someone in select distinct b.person_id from hamrah.members a join hamrah.members b on a.group_id = b.group_id where a.person_id = before.id order by 1 loop
        perform hamrah.touch(someone);
      end loop;
    end if;
    -- Whoever turns out to be a child needs consent like every other child.
    if not hamrah.is_child(before) and exists (select 1 from hamrah.people p where p.id = before.id and hamrah.is_child(p) and p.guardian is null) then
      delete from hamrah.members where person_id = before.id;
    end if;
  end if;
  return public.my_circle();
end $$;

-- After the recovery code was lost. Nobody can open what was sealed with the old keys, so it goes.
create or replace function public.start_again(new_key text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(true); someone uuid;
begin
  delete from public.records where owner = self.id;
  delete from hamrah.shares where owner = self.id or recipient = self.id;
  delete from hamrah.gifts where sender = self.id or recipient = self.id;
  update hamrah.people set key = new_key where id = self.id;
  for someone in select distinct b.person_id from hamrah.members a join hamrah.members b on a.group_id = b.group_id where a.person_id = self.id order by 1 loop
    perform hamrah.touch(someone);
  end loop;
  return public.my_circle();
end $$;

create or replace function hamrah.room_for(person uuid) returns void language plpgsql security definer set search_path = '' as $$
begin
  if (select count(*) from hamrah.members where person_id = person) >= hamrah.most('groups_per_person') then perform hamrah.refuse('too many groups'); end if;
end $$;

create or replace function hamrah.admin_of(which uuid) returns void language plpgsql stable security definer set search_path = '' as $$
begin
  perform hamrah.me();
  if not exists (select 1 from hamrah.members where group_id = which and person_id = auth.uid() and is_admin) then perform hamrah.refuse('only an admin may do that'); end if;
end $$;

create or replace function public.create_group(new_name text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); made uuid;
begin
  if hamrah.is_child(self) then perform hamrah.refuse('a grown-up creates the group'); end if;
  perform 1 from hamrah.people where id = self.id for update;
  perform hamrah.room_for(self.id);
  insert into hamrah.groups (name) values (left(btrim(new_name), 40)) returning id into made;
  insert into hamrah.members (group_id, person_id, is_admin) values (made, self.id, true);
  return public.my_circle();
end $$;

create or replace function public.rename_group(which uuid, new_name text) returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  perform hamrah.admin_of(which);
  update hamrah.groups set name = left(btrim(new_name), 40) where id = which;
  perform hamrah.touch_group(which);
  return public.my_circle();
end $$;

create or replace function public.invite(which uuid) returns text language plpgsql security definer set search_path = '' as $$
declare code text := hamrah.new_code();
begin
  perform hamrah.admin_of(which);
  delete from hamrah.codes where group_id = which or ends_at < now();
  insert into hamrah.codes (hash, group_id, ends_at, uses_left)
    values (hamrah.hash_of(code), which, now() + make_interval(days => hamrah.most('invite_days')::int), hamrah.most('invite_uses')::int);
  return code;
end $$;

create or replace function public.join_group(code text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); found_one hamrah.codes;
begin
  found_one := hamrah.use_code(code, false);
  -- A wrong code answers with an empty value instead of an error, because an error would also undo the counting of the try.
  if found_one.hash is null then return jsonb_build_object('wrong', true); end if;
  if not exists (select 1 from hamrah.members where group_id = found_one.group_id and person_id = self.id) then
    perform 1 from hamrah.groups where id = found_one.group_id for update;
    perform hamrah.room_for(self.id);
    if (select count(*) from hamrah.members where group_id = found_one.group_id) >= hamrah.most('group_members') then perform hamrah.refuse('the group is full'); end if;
    insert into hamrah.members (group_id, person_id) values (found_one.group_id, self.id);
    perform hamrah.touch_group(found_one.group_id);
  end if;
  return public.my_circle();
end $$;

create or replace function public.leave_group(which uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  delete from hamrah.members where group_id = which and person_id = auth.uid();
  return public.my_circle();
end $$;

create or replace function public.remove_member(which uuid, person uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  perform hamrah.admin_of(which);
  delete from hamrah.members where group_id = which and person_id = person;
  -- The code that let them in does not let them back.
  delete from hamrah.codes where group_id = which;
  return public.my_circle();
end $$;

create or replace function public.set_admin(which uuid, person uuid, is_on boolean) returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  perform hamrah.admin_of(which);
  if is_on and exists (select 1 from hamrah.people p where p.id = person and hamrah.is_child(p)) then perform hamrah.refuse('a child is no admin'); end if;
  if not is_on and not exists (select 1 from hamrah.members where group_id = which and is_admin and person_id <> person) then perform hamrah.refuse('somebody has to be admin'); end if;
  update hamrah.members set is_admin = is_on where group_id = which and person_id = person;
  perform hamrah.touch_group(which);
  return public.my_circle();
end $$;

create or replace function public.child_code() returns text language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(true); code text := hamrah.new_code();
begin
  if not hamrah.is_child(self) or self.guardian is not null then perform hamrah.refuse('no consent is needed'); end if;
  delete from hamrah.codes where child_id = self.id or ends_at < now();
  insert into hamrah.codes (hash, child_id, ends_at, uses_left) values (hamrah.hash_of(code), self.id, now() + interval '1 day', 1);
  return code;
end $$;

create or replace function public.approve_child(code text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); found_one hamrah.codes;
begin
  if hamrah.is_child(self) then perform hamrah.refuse('a grown-up has to agree'); end if;
  found_one := hamrah.use_code(code, true);
  if found_one.hash is null then return jsonb_build_object('wrong', true); end if;
  update hamrah.people set guardian = self.id where id = found_one.child_id and guardian is null;
  perform hamrah.touch(found_one.child_id);
  return public.my_circle();
end $$;

create or replace function public.release_child(child uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
begin
  update hamrah.people set guardian = null where id = child and guardian = auth.uid();
  if found then perform hamrah.touch(child); end if;
  return public.my_circle();
end $$;

-- Everything of the account goes with it. The phone deletes the files first, through the storage service.
create or replace function public.delete_account() returns void language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then perform hamrah.refuse('not signed in'); end if;
  delete from hamrah.members where person_id = auth.uid();
  delete from hamrah.people where id = auth.uid();
  delete from auth.users where id = auth.uid();
end $$;

-- ----------------------------------------------------------------------------------------------------------- records

create or replace function public.put_records(rows jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); moment bigint;
begin
  if jsonb_array_length(rows) > hamrah.most('records_per_call') then perform hamrah.refuse('too many at once'); end if;
  -- Takes the row of the person, so that a second phone waits here and gets a later time.
  moment := hamrah.touch(self.id);
  insert into public.records (owner, kind, name, data, server_ms)
    select distinct on (r.kind, r.name) self.id, r.kind, r.name, r.data, moment from jsonb_to_recordset(rows) as r(kind text, name text, data text)
  on conflict (owner, kind, name) do update set data = excluded.data, server_ms = excluded.server_ms;
  if exists (select 1 from jsonb_to_recordset(rows) as r(data text) where octet_length(r.data) > hamrah.most('record_bytes'))
    or (select used_bytes from hamrah.people where id = self.id) > hamrah.most('records_bytes_per_person') then perform hamrah.refuse('no room left'); end if;
end $$;

create or replace function public.pulse() returns bigint language sql stable security definer set search_path = '' as $$
  select coalesce((select tick from hamrah.people where id = auth.uid()), 0)
$$;

-- ------------------------------------------------------------------------------------------------- shares and gifts

create or replace function public.put_share(to_person uuid, what text, made int, ends_ms bigint default null, content text default null) returns void
language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); before hamrah.shares;
begin
  if content is not null and not hamrah.together(self.id, to_person) then perform hamrah.refuse('no common group'); end if;
  if octet_length(content) > hamrah.most('share_bytes') then perform hamrah.refuse('too large'); end if;
  if not exists (select 1 from hamrah.people where id = to_person) then return; end if;
  select * into before from hamrah.shares where owner = self.id and recipient = to_person and category = what for update;
  -- An older permission never replaces a newer one, and what was stopped starts only with a new permission.
  if before.version > made or (before.version = made and before.data is null and content is not null) then perform hamrah.refuse('there is a newer permission'); end if;
  insert into hamrah.shares (owner, recipient, category, version, until_ms, data) values (self.id, to_person, what, made, ends_ms, content)
    on conflict (owner, recipient, category) do update set version = excluded.version, until_ms = excluded.until_ms, data = excluded.data;
  perform hamrah.touch(to_person);
end $$;

create or replace function public.shares_for_me() returns jsonb language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(jsonb_build_object(
    'owner', s.owner, 'recipient', s.recipient, 'category', s.category, 'version', s.version, 'until_ms', s.until_ms, 'data', s.data
  )), '[]'::jsonb)
  from hamrah.shares s
  where s.recipient = (select (hamrah.me()).id) and s.data is not null and (s.until_ms is null or s.until_ms > extract(epoch from now()) * 1000)
    and hamrah.together(s.recipient, s.owner)
$$;

create or replace function public.put_gift(gift text, to_person uuid, opens_ms bigint, wrapping text, inside text, gone boolean default false) returns void
language plpgsql security definer set search_path = '' as $$
declare
  self hamrah.people := hamrah.me();
  before hamrah.gifts;
  now_ms bigint := (extract(epoch from now()) * 1000)::bigint;
begin
  if octet_length(wrapping) + octet_length(coalesce(put_gift.inside, '')) > hamrah.most('gift_bytes') then perform hamrah.refuse('too large'); end if;
  select * into before from hamrah.gifts g where g.id = gift for update;
  if before.id is not null then
    if before.sender <> self.id or before.recipient <> to_person then perform hamrah.refuse('not your gift'); end if;
    -- What has opened stays as it was given. Sending it once more is no mistake: the phone may have missed the answer.
    if before.unlock_ms <= now_ms and not gone then return; end if;
    if before.deleted then return; end if;
  elsif gone then
    return;
  end if;
  if not gone and not hamrah.together(self.id, to_person) then perform hamrah.refuse('no common group'); end if;
  if before.id is null and (select count(*) from hamrah.gifts g where g.sender = self.id and not g.deleted and g.unlock_ms > now_ms) >= hamrah.most('gifts_waiting') then
    perform hamrah.refuse('too many gifts');
  end if;
  insert into hamrah.gifts as g (id, sender, recipient, unlock_ms, stub, inside, deleted, server_ms)
    values (gift, self.id, to_person, opens_ms, wrapping, case when gone then null else put_gift.inside end, gone, hamrah.touch(to_person))
  on conflict (id) do update set unlock_ms = excluded.unlock_ms, stub = excluded.stub, inside = excluded.inside, deleted = excluded.deleted, server_ms = excluded.server_ms;
end $$;

create or replace function public.gifts_for_me(since_ms bigint default 0) returns jsonb language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(jsonb_build_object(
    'id', g.id, 'sender', g.sender, 'recipient', g.recipient, 'unlock_ms', g.unlock_ms, 'stub', g.stub, 'deleted', g.deleted, 'server_ms', g.server_ms
  ) order by g.server_ms), '[]'::jsonb)
  from hamrah.gifts g where g.recipient = (select (hamrah.me()).id) and g.server_ms > since_ms
$$;

-- Null before its time, by the clock of the server.
create or replace function public.open_gift(gift text) returns text language sql stable security definer set search_path = '' as $$
  select g.inside from hamrah.gifts g where g.id = gift and g.recipient = (select (hamrah.me()).id) and not g.deleted and g.unlock_ms <= extract(epoch from now()) * 1000
$$;

create or replace function public.nudge(to_person uuid) returns void language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me();
begin
  if not hamrah.together(self.id, to_person) then perform hamrah.refuse('no common group'); end if;
  if exists (select 1 from hamrah.nudges where sender = self.id and recipient = to_person and at > now() - interval '1 hour')
    or (select count(*) from hamrah.nudges where sender = self.id and at > now() - interval '1 hour') >= hamrah.most('nudges_per_hour') then
    perform hamrah.refuse('once an hour is enough');
  end if;
  insert into hamrah.nudges (sender, recipient) values (self.id, to_person) on conflict (sender, recipient) do update set at = clock_timestamp();
  perform hamrah.touch(to_person);
end $$;

create or replace function public.nudges_for_me() returns jsonb language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(jsonb_build_object('sender', n.sender, 'at_ms', (extract(epoch from n.at) * 1000)::bigint)), '[]'::jsonb)
  from hamrah.nudges n where n.recipient = (select (hamrah.me()).id) and n.at > now() - interval '1 day'
$$;

-- ------------------------------------------------------------------------------------------------- khatm and goals

create or replace function hamrah.member_of(which uuid) returns void language plpgsql stable security definer set search_path = '' as $$
begin
  perform hamrah.me();
  if which is null or not exists (select 1 from hamrah.members where group_id = which and person_id = auth.uid()) then perform hamrah.refuse('not in this group'); end if;
end $$;

create or replace function hamrah.maker_or_admin(which uuid, maker uuid) returns void language plpgsql stable security definer set search_path = '' as $$
begin
  perform hamrah.member_of(which);
  if maker is distinct from auth.uid() then perform hamrah.admin_of(which); end if;
end $$;

create or replace function public.my_projects() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object(
    'khatms', coalesce((
      select jsonb_agg(jsonb_build_object('id', k.id, 'group', k.group_id, 'title', k.title, 'ends', k.ends_on, 'by', k.made_by, 'parts', (
        select jsonb_agg(jsonb_build_object('part', p.part, 'person', p.person_id, 'done', p.is_done) order by p.part) from hamrah.khatm_parts p where p.khatm_id = k.id
      )) order by k.made_at desc)
      from hamrah.khatms k join hamrah.members m on m.group_id = k.group_id where m.person_id = auth.uid()
    ), '[]'::jsonb),
    'goals', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', g.id, 'group', g.group_id, 'kind', g.kind, 'title', g.title, 'target', g.target, 'ends', g.ends_on, 'by', g.made_by,
        'total', (select coalesce(sum(c.amount), 0) from hamrah.goal_counts c where c.goal_id = g.id),
        'mine', (select coalesce(sum(c.amount), 0) from hamrah.goal_counts c where c.goal_id = g.id and c.person_id = auth.uid())
      ) order by g.made_at desc)
      from hamrah.goals g join hamrah.members m on m.group_id = g.group_id where m.person_id = auth.uid()
    ), '[]'::jsonb)
  )
$$;

create or replace function public.start_khatm(which uuid, new_title text default '', ends date default null) returns jsonb language plpgsql security definer set search_path = '' as $$
declare made uuid;
begin
  perform hamrah.member_of(which);
  if (select count(*) from hamrah.khatms where group_id = which) >= hamrah.most('khatms_per_group') then perform hamrah.refuse('too many'); end if;
  insert into hamrah.khatms (group_id, title, ends_on, made_by) values (which, left(btrim(coalesce(new_title, '')), 60), ends, auth.uid()) returning id into made;
  insert into hamrah.khatm_parts (khatm_id, part) select made, generate_series(1, 30);
  perform hamrah.touch_group(which);
  return public.my_projects();
end $$;

-- [wanted]: TAKE, GIVE_BACK, DONE or NOT_DONE. Everybody only for themselves; whoever comes first has the part.
create or replace function public.set_part(khatm uuid, which_part int, wanted text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare its_group uuid := (select group_id from hamrah.khatms where id = khatm); changed int;
begin
  perform hamrah.member_of(its_group);
  update hamrah.khatm_parts p set
    person_id = case when wanted = 'GIVE_BACK' then null else auth.uid() end,
    is_done = case wanted when 'DONE' then true else false end
  where p.khatm_id = khatm and p.part = which_part and wanted in ('TAKE', 'GIVE_BACK', 'DONE', 'NOT_DONE')
    and (p.person_id = auth.uid() or (p.person_id is null and wanted in ('TAKE', 'DONE')));
  get diagnostics changed = row_count;
  if changed = 0 then perform hamrah.refuse('somebody else has this part'); end if;
  perform hamrah.touch_group(its_group);
  return public.my_projects();
end $$;

create or replace function public.end_khatm(khatm uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare found_one hamrah.khatms;
begin
  select * into found_one from hamrah.khatms where id = khatm;
  perform hamrah.maker_or_admin(found_one.group_id, found_one.made_by);
  delete from hamrah.khatms where id = khatm;
  perform hamrah.touch_group(found_one.group_id);
  return public.my_projects();
end $$;

create or replace function public.start_goal(which uuid, new_kind text, new_title text, new_target bigint, ends date default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
  perform hamrah.member_of(which);
  if (select count(*) from hamrah.goals where group_id = which) >= hamrah.most('goals_per_group') then perform hamrah.refuse('too many'); end if;
  insert into hamrah.goals (group_id, kind, title, target, ends_on, made_by) values (which, new_kind, left(btrim(coalesce(new_title, '')), 60), new_target, ends, auth.uid());
  perform hamrah.touch_group(which);
  return public.my_projects();
end $$;

create or replace function public.add_to_goal(goal uuid, amount bigint) returns jsonb language plpgsql security definer set search_path = '' as $$
declare its_group uuid := (select group_id from hamrah.goals where id = goal);
begin
  perform hamrah.member_of(its_group);
  if abs(add_to_goal.amount) > 1000000 then perform hamrah.refuse('too much at once'); end if;
  insert into hamrah.goal_counts as c (goal_id, person_id, amount) values (goal, auth.uid(), greatest(0, add_to_goal.amount))
    on conflict (goal_id, person_id) do update set amount = greatest(0, c.amount + add_to_goal.amount);
  perform hamrah.touch_group(its_group);
  return public.my_projects();
end $$;

create or replace function public.end_goal(goal uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare found_one hamrah.goals;
begin
  select * into found_one from hamrah.goals where id = goal;
  perform hamrah.maker_or_admin(found_one.group_id, found_one.made_by);
  delete from hamrah.goals where id = goal;
  perform hamrah.touch_group(found_one.group_id);
  return public.my_projects();
end $$;

-- ------------------------------------------------------------------------------------------------------- assistant

-- Asked by the function "rafiq" with the sign-in of the person, before anything is sent on. False when today's share is used up.
create or replace function public.count_question() returns boolean language plpgsql security definer set search_path = '' as $$
declare self hamrah.people := hamrah.me(); mine int;
begin
  -- Free services for texts of others are not made for children.
  if hamrah.is_child(self) then return false; end if;
  delete from hamrah.questions where day < current_date - 2;
  if (select coalesce(sum(asked), 0) from hamrah.questions where day = current_date) >= hamrah.most('questions_per_day_all') then return false; end if;
  insert into hamrah.questions as q (person_id, day, asked) values (self.id, current_date, 1)
    on conflict (person_id, day) do update set asked = q.asked + 1 returning q.asked into mine;
  return mine <= hamrah.most('questions_per_day');
end $$;

-- ----------------------------------------------------------------------------------------------------------- files

-- Recordings and pictures of gifts, sealed on the phone: "<account>/<file>". Whoever is in a group with the owner may fetch
-- a file, but only the phone that was given its key can open it.
insert into storage.buckets (id, name, public, file_size_limit) values ('files', 'files', false, 26214400)
  on conflict (id) do update set public = false, file_size_limit = excluded.file_size_limit;

create or replace function hamrah.may_read_file(path text) returns boolean language sql stable security definer set search_path = '' as $$
  select split_part(path, '/', 1) = auth.uid()::text
    or exists (select 1 from hamrah.members a join hamrah.members b on a.group_id = b.group_id where a.person_id = auth.uid() and b.person_id::text = split_part(path, '/', 1))
$$;

create or replace function hamrah.may_add_file(path text) returns boolean language sql stable security definer set search_path = '' as $$
  select path ~ '^[0-9a-f-]{36}/[A-Za-z0-9_-]{1,64}$' and split_part(path, '/', 1) = auth.uid()::text
    and exists (select 1 from hamrah.people p where p.id = auth.uid() and (not hamrah.is_child(p) or p.guardian is not null))
    and (select coalesce(sum((o.metadata ->> 'size')::bigint), 0) from storage.objects o where o.bucket_id = 'files' and o.name like auth.uid()::text || '/%')
      < hamrah.most('files_bytes_per_person')
$$;

drop policy if exists "hamrah files are read in the group" on storage.objects;
create policy "hamrah files are read in the group" on storage.objects for select to authenticated using (bucket_id = 'files' and hamrah.may_read_file(name));
drop policy if exists "hamrah files are added by their owner" on storage.objects;
create policy "hamrah files are added by their owner" on storage.objects for insert to authenticated with check (bucket_id = 'files' and hamrah.may_add_file(name));
drop policy if exists "hamrah files are replaced by their owner" on storage.objects;
create policy "hamrah files are replaced by their owner" on storage.objects for update to authenticated
  using (bucket_id = 'files' and split_part(name, '/', 1) = (select auth.uid())::text) with check (bucket_id = 'files' and hamrah.may_add_file(name));
drop policy if exists "hamrah files are deleted by their owner" on storage.objects;
create policy "hamrah files are deleted by their owner" on storage.objects for delete to authenticated
  using (bucket_id = 'files' and split_part(name, '/', 1) = (select auth.uid())::text);

-- --------------------------------------------------------------------------------------------- who may call what

-- Nobody gets a function by default. Signed-in accounts get the ones in "public"; the two for files are needed by the policies.
revoke all on all functions in schema hamrah from public, anon, authenticated;
grant usage on schema hamrah to authenticated;
grant execute on function hamrah.may_read_file(text), hamrah.may_add_file(text) to authenticated;

do $$
declare one text;
begin
  foreach one in array array[
    'my_circle()', 'set_profile(text, int, text, date)', 'start_again(text)', 'create_group(text)', 'rename_group(uuid, text)', 'invite(uuid)', 'join_group(text)',
    'leave_group(uuid)', 'remove_member(uuid, uuid)', 'set_admin(uuid, uuid, boolean)', 'child_code()', 'approve_child(text)', 'release_child(uuid)', 'delete_account()',
    'put_records(jsonb)', 'pulse()', 'put_share(uuid, text, int, bigint, text)', 'shares_for_me()', 'put_gift(text, uuid, bigint, text, text, boolean)',
    'gifts_for_me(bigint)', 'open_gift(text)', 'nudge(uuid)', 'nudges_for_me()', 'my_projects()', 'start_khatm(uuid, text, date)', 'set_part(uuid, int, text)',
    'end_khatm(uuid)', 'start_goal(uuid, text, text, bigint, date)', 'add_to_goal(uuid, bigint)', 'end_goal(uuid)', 'count_question()'
  ] loop
    execute format('revoke all on function public.%s from public, anon', one);
    execute format('grant execute on function public.%s to authenticated', one);
  end loop;
end $$;

notify pgrst, 'reload schema';
