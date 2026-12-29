-- SPDX-License-Identifier: LicenseRef-Hamrah
--
-- Tries the rules of schema.sql with four invented people, in the SQL editor of the project or with psql.
-- It always ends with an error on purpose: that undoes everything it did. The message says what was found.
do $test$
declare
  a constant uuid := '00000000-0000-4000-8000-00000000000a';
  b constant uuid := '00000000-0000-4000-8000-00000000000b';
  c constant uuid := '00000000-0000-4000-8000-00000000000c';
  k constant uuid := '00000000-0000-4000-8000-00000000000d';
  person uuid; answer jsonb; code text; group_id uuid; project uuid; n int; ok int := 0; bad text := ''; what text; sql text; who uuid;
  far constant bigint := 4102444800000;
begin
  foreach person in array array[a, b, c, k] loop insert into auth.users (id, email) values (person, person || '@example.invalid'); end loop;

  execute 'set local role authenticated';
  foreach person in array array[a, b, c] loop
    perform set_config('request.jwt.claims', json_build_object('sub', person, 'role', 'authenticated')::text, true);
    perform public.set_profile('Test ' || right(person::text, 1), 1, 'key-' || right(person::text, 1));
  end loop;
  perform set_config('request.jwt.claims', json_build_object('sub', k, 'role', 'authenticated')::text, true);
  perform public.set_profile('Test child', 1, 'key-k', current_date + 900);

  -- A group of A, which B joins with the code. A wrong code opens nothing.
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  answer := public.create_group('Test group');
  group_id := (answer -> 'groups' -> 0 ->> 'id')::uuid;
  code := public.invite(group_id);
  perform set_config('request.jwt.claims', json_build_object('sub', b, 'role', 'authenticated')::text, true);
  if public.join_group('AAAAA-AAAAA') ? 'wrong' then ok := ok + 1; else bad := bad || ' [wrong code accepted]'; end if;
  answer := public.join_group(lower(code));
  if jsonb_array_length(answer -> 'people') = 1 and jsonb_array_length(answer -> 'groups' -> 0 -> 'members') = 2 then ok := ok + 1; else bad := bad || ' [join]'; end if;

  -- What belongs to A stays with A; a share arrives only where it was sent.
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  perform public.put_records('[{"kind":"test","name":"one","data":"sealed"},{"kind":"test","name":"two","data":"sealed"}]');
  perform public.put_records('[{"kind":"test","name":"one","data":"sealed again"}]');
  select count(*) into n from public.records;
  if n = 2 then ok := ok + 1; else bad := bad || ' [own records ' || n || ']'; end if;
  delete from public.records where name = 'two';
  perform public.put_share(b, 'PRAYERS', 1, null, 'sealed');
  perform public.put_gift('test-gift', b, far, 'wrapping', 'inside');
  answer := public.start_khatm(group_id, 'Test', null);
  project := (answer -> 'khatms' -> 0 ->> 'id')::uuid;
  answer := public.start_goal(group_id, 'DUROOD', '', 1000, null);
  perform public.add_to_goal((answer -> 'goals' -> 0 ->> 'id')::uuid, 40);

  perform set_config('request.jwt.claims', json_build_object('sub', b, 'role', 'authenticated')::text, true);
  select count(*) into n from public.records;
  if n = 0 then ok := ok + 1; else bad := bad || ' [B reads records of A]'; end if;
  if jsonb_array_length(public.shares_for_me()) = 1 then ok := ok + 1; else bad := bad || ' [share did not arrive]'; end if;
  if jsonb_array_length(public.gifts_for_me()) = 1 and not (public.gifts_for_me() -> 0) ? 'inside' and public.open_gift('test-gift') is null then ok := ok + 1; else bad := bad || ' [gift opens too early]'; end if;
  perform public.set_part(project, 1, 'TAKE');
  perform public.set_part(project, 2, 'DONE');
  answer := public.add_to_goal((public.my_projects() -> 'goals' -> 0 ->> 'id')::uuid, 2) -> 'goals' -> 0;
  if (answer ->> 'total')::int = 42 and (answer ->> 'mine')::int = 2 then ok := ok + 1; else bad := bad || ' [goal ' || answer::text || ']'; end if;

  perform set_config('request.jwt.claims', json_build_object('sub', c, 'role', 'authenticated')::text, true);
  select count(*) into n from public.records;
  if n = 0 and jsonb_array_length(public.shares_for_me()) = 0 and jsonb_array_length(public.gifts_for_me()) = 0 and public.my_projects() = '{"goals": [], "khatms": []}'
    and jsonb_array_length(public.my_circle() -> 'people') = 0 then ok := ok + 1; else bad := bad || ' [a stranger sees something]'; end if;

  -- Everything here has to be refused.
  for who, what, sql in select * from (values
    (c, 'a stranger shares with A', format('select public.put_share(%L, ''PRAYERS'', 1, null, ''x'')', a)),
    (c, 'a stranger sends a gift', format('select public.put_gift(''g2'', %L, 1, ''x'', ''x'')', a)),
    (c, 'a stranger nudges', format('select public.nudge(%L)', a)),
    (c, 'a stranger invites', format('select public.invite(%L)', group_id)),
    (c, 'a stranger takes a part', format('select public.set_part(%L, 3, ''TAKE'')', project)),
    (c, 'a stranger ends the khatm', format('select public.end_khatm(%L)', project)),
    (b, 'a member invites', format('select public.invite(%L)', group_id)),
    (b, 'a member removes the admin', format('select public.remove_member(%L, %L)', group_id, a)),
    (b, 'a member makes himself admin', format('select public.set_admin(%L, %L, true)', group_id, b)),
    (b, 'a member ends the khatm of another', format('select public.end_khatm(%L)', project)),
    (a, 'the last admin resigns', format('select public.set_admin(%L, %L, false)', group_id, a)),
    (a, 'a part of somebody else', format('select public.set_part(%L, 1, ''TAKE'')', project)),
    (a, 'other keys for the account', 'select public.set_profile(''Test a'', 1, ''another key'')'),
    (a, 'a record that is too large', 'select public.put_records(jsonb_build_array(jsonb_build_object(''kind'', ''test'', ''name'', ''big'', ''data'', repeat(''x'', 262145))))'),
    (a, 'writing records directly', format('insert into public.records values (%L, ''test'', ''x'', ''x'', 1)', a)),
    (a, 'changing records directly', 'update public.records set data = ''x'''),
    (a, 'reading the people', 'select count(*) from hamrah.people'),
    (a, 'reading the shares', 'select count(*) from hamrah.shares'),
    (a, 'reading the codes', 'select count(*) from hamrah.codes'),
    (a, 'changing the limits', 'update hamrah.limits set value = 9'),
    (a, 'calling an inner function', format('select hamrah.touch(%L)', b)),
    (k, 'a child creates a group', 'select public.create_group(''x'')'),
    (k, 'a child joins without consent', format('select public.join_group(%L)', code)),
    (k, 'a child stores without consent', 'select public.put_records(''[]'')')
  ) as t (who, what, sql) loop
    perform set_config('request.jwt.claims', json_build_object('sub', who, 'role', 'authenticated')::text, true);
    begin
      execute sql;
      bad := bad || ' [allowed: ' || what || ']';
    exception when insufficient_privilege then ok := ok + 1;
      when others then bad := bad || ' [' || what || ': ' || sqlerrm || ']';
    end;
  end loop;

  -- A parent agrees, then the child may join, and is taken out again when the consent ends.
  perform set_config('request.jwt.claims', json_build_object('sub', k, 'role', 'authenticated')::text, true);
  sql := public.child_code();
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  answer := public.approve_child(sql);
  if jsonb_array_length(answer -> 'me' -> 'children') = 1 then ok := ok + 1; else bad := bad || ' [consent]'; end if;
  perform set_config('request.jwt.claims', json_build_object('sub', k, 'role', 'authenticated')::text, true);
  if jsonb_array_length(public.join_group(code) -> 'people') = 2 then ok := ok + 1; else bad := bad || ' [child joins]'; end if;
  if not public.count_question() then ok := ok + 1; else bad := bad || ' [a child asks the AI]'; end if;
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  perform public.release_child(k);
  if jsonb_array_length(public.my_circle() -> 'people') = 1 then ok := ok + 1; else bad := bad || ' [child stays without consent]'; end if;

  -- Leaving takes back what was shared, the waiting gift and the open part; what was read stays counted.
  perform set_config('request.jwt.claims', json_build_object('sub', b, 'role', 'authenticated')::text, true);
  perform public.leave_group(group_id);
  if jsonb_array_length(public.shares_for_me()) = 0 and (public.gifts_for_me() -> 0 ->> 'deleted')::boolean then ok := ok + 1; else bad := bad || ' [leaving]'; end if;
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  answer := public.my_projects() -> 'khatms' -> 0 -> 'parts';
  if answer -> 0 ->> 'person' is null and answer -> 1 ->> 'person' = b::text then ok := ok + 1; else bad := bad || ' [parts after leaving]'; end if;

  -- Without signing in there is nothing at all.
  perform set_config('request.jwt.claims', '{"role":"anon"}', true);
  execute 'set local role anon';
  foreach sql in array array['select public.my_circle()', 'select public.pulse()', 'select count(*) from public.records', 'select public.set_profile(''x'', 1, ''x'')'] loop
    begin
      execute sql;
      bad := bad || ' [allowed without signing in: ' || sql || ']';
    exception when insufficient_privilege then ok := ok + 1;
    end;
  end loop;

  -- Deleting the account leaves nothing behind.
  execute 'set local role authenticated';
  perform set_config('request.jwt.claims', json_build_object('sub', a, 'role', 'authenticated')::text, true);
  perform public.delete_account();
  execute 'reset role';
  select (select count(*) from auth.users where id = a) + (select count(*) from hamrah.people where id = a) + (select count(*) from public.records where owner = a)
    + (select count(*) from hamrah.groups g where g.id = group_id) into n;
  if n = 0 then ok := ok + 1; else bad := bad || ' [' || n || ' rows left after deleting the account]'; end if;
  if (select bool_and(relrowsecurity) from pg_class where relnamespace in ('hamrah'::regnamespace) and relkind = 'r') then ok := ok + 1; else bad := bad || ' [a table without row level security]'; end if;

  raise exception 'RULES: % passed, failed:%', ok, coalesce(nullif(bad, ''), ' none') using errcode = 'P0001', hint = 'This error is wanted: it undoes the test.';
end $test$;
