// SPDX-License-Identifier: LicenseRef-Hamrah
// node --test server/functions/reminders/index.test.mjs   (no network, no email, invented addresses)
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const source = fs.readFileSync(new URL('./index.ts', import.meta.url), 'utf8');
const { LANGUAGES, render, replace, verdict, deliver, sink, handle } = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const HOUR = 3_600_000, links = { open: 'https://app.test/open', manage: 'https://app.test/reminders' };
// The forecast of the checkpoint: 28 March 2026, so three and two days before, at nine.
const three = Date.parse('2026-03-25T04:00:00Z'), two = Date.parse('2026-03-26T04:00:00Z');
const wanted = [{ id: 'k3f9', slot: 'a', due: three }, { id: 'p07x', slot: 'b', due: two }];
const member = { id: 'm1', address: 'one@example.test', addressVerified: true, optedIn: true, language: 'en', revision: 1 };

function world(jobs, people = { m1: member }) {
  const out = sink(), store = new Map(jobs.map((j) => [j.id, { ...j }]));
  const run = (now, sender = out.sender) => deliver({
    jobs: [...store.values()], memberOf: async (id) => people[id], sender, now, links,
    claim: async (id) => store.get(id).state === 'waiting' && ((store.get(id).state = 'sending'), true),
    finish: async (id, state) => { store.get(id).state = state; },
  });
  return { out, store, run, states: () => [...store.values()].map((j) => j.state) };
}

test('all four languages carry the same generic words, and nothing that tells what it is about', async () => {
  assert.deepEqual(Object.keys(LANGUAGES), ['en', 'ur', 'ur-Latn', 'ar']);
  const telling = /period|cycle|ovulat|menstr|haiz|flow|pain|estimate|ayyam|mahwari|ماہواری|ایام|حیض|حيض|دورة|الطمث|fertil|pregnan/i;
  for (const language of Object.keys(LANGUAGES)) {
    const w = world(replace([], 'm1', 1, wanted), { m1: { ...member, language } });
    await w.run(three);
    const [mail] = w.out.box;
    assert.equal(mail.subject, LANGUAGES[language].subject);
    for (const part of ['greeting', 'body', 'button', 'footer']) for (const form of [mail.html, mail.text]) assert.ok(form.includes(LANGUAGES[language][part]), language + part);
    assert.doesNotMatch(mail.subject + mail.html + mail.text, telling);
    assert.ok(mail.html.includes(`dir="${LANGUAGES[language].rtl ? 'rtl' : 'ltr'}"`) && mail.html.includes(`lang="${language}"`));
  }
});

test('the page works on a small screen and loads nothing from anywhere', () => {
  const { html } = render('ur', links);
  assert.match(html, /name="viewport"/);
  assert.match(html, /max-width:480px/);
  assert.doesNotMatch(html, /<img|<script|<link|url\(|@import|utm_|pixel/i);
  assert.deepEqual([...html.matchAll(/https?:[^"]+/g)].map((m) => m[0]), [links.open, links.manage]);
  assert.ok(!render('en', { open: 'https://x.test/"><script>', manage: 'https://x.test' }).html.includes('<script>'));
  assert.equal(render('xx', links).language, 'en');
});

test('both reminders go out once, at their own time', async () => {
  const w = world(replace([], 'm1', 1, wanted));
  assert.equal((await w.run(three - 1)).sent, 0);
  assert.equal((await w.run(three)).sent, 1);
  assert.equal((await w.run(three + 60_000)).sent, 0);
  assert.equal((await w.run(two)).sent, 1);
  assert.equal(w.out.box.length, 2);
  assert.deepEqual(w.out.box.map((m) => m.id), ['k3f9', 'p07x']);
});

test('a new revision cancels what was waiting: an early start sends neither', async () => {
  let jobs = replace([], 'm1', 1, wanted);
  jobs = replace(jobs, 'm1', 2, []);
  const w = world(jobs, { m1: { ...member, revision: 2 } });
  await w.run(three); await w.run(two);
  assert.equal(w.out.box.length, 0);
  assert.deepEqual(w.states(), ['cancelled', 'cancelled']);
});

test('the same slot of one revision is stored once, and other owners are left alone', () => {
  const once = replace([], 'm1', 1, wanted);
  assert.equal(replace(once, 'm1', 1, [{ id: 'other', slot: 'a', due: three }]).length, 2);
  const both = replace(once, 'm2', 5, wanted.map((j) => ({ ...j, id: j.id + '2' })));
  assert.deepEqual(both.filter((j) => j.owner === 'm1').map((j) => j.state), ['waiting', 'waiting']);
});

test('everything is asked again right before sending', () => {
  const [job] = replace([], 'm1', 1, wanted);
  assert.equal(verdict(job, member, three), 'send');
  for (const change of [{ optedIn: false }, { addressVerified: false }, { revision: 2 }, { id: 'm2' }]) assert.equal(verdict(job, { ...member, ...change }, three), 'cancelled');
  assert.equal(verdict(job, undefined, three), 'cancelled');
  assert.equal(verdict(job, member, three + 7 * HOUR), 'missed');
  assert.equal(verdict({ ...job, state: 'sending' }, member, three), 'wait');
});

test('two runs at once, or a sender that fails, never send twice', async () => {
  const w = world(replace([], 'm1', 1, wanted));
  await Promise.all([w.run(three), w.run(three)]);
  assert.equal(w.out.box.length, 1);
  const bad = world(replace([], 'm1', 1, wanted));
  assert.equal((await bad.run(three, async () => { throw new Error('down'); })).failed, 1);
  assert.equal((await bad.run(three + HOUR)).sent, 0);
});

test('a job says nothing, and without a sender the function sends nothing', async () => {
  assert.deepEqual(Object.keys(replace([], 'm1', 1, wanted)[0]).sort(), ['due', 'expires', 'id', 'owner', 'revision', 'slot', 'state']);
  const reply = await handle();
  assert.equal(reply.status, 503);
  assert.deepEqual(await reply.json(), { error: 'no_sender' });
});
