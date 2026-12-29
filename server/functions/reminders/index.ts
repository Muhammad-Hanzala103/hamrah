// SPDX-License-Identifier: LicenseRef-Hamrah
// The optional private reminder by email. Needs no library and no build, and is tested with plain Node.
//
// STATE: not in use. There is no free sender with a verified domain yet, so the app shows "Setup incomplete"
// and never uploads a job. Until a sender exists this function answers "no_sender" and sends nothing.
//
// What the server ever knows about a job: an id that says nothing, the owner, when it is due, until when it
// is worth sending, the language and a revision. Never a date of a cycle, a reason, a name or an estimate.

export const LANGUAGES = {
  en: { rtl: false, subject: 'Your private reminder', greeting: 'Assalamu alaikum,', body: 'You asked for a reminder today. Open the app to review it privately.', button: 'Open app', footer: 'Manage reminders' },
  ur: { rtl: true, subject: 'آپ کی نجی یاد دہانی', greeting: 'السلام علیکم،', body: 'آپ نے آج یاد دہانی مانگی تھی۔ نجی طور پر دیکھنے کے لیے ایپ کھولیں۔', button: 'ایپ کھولیں', footer: 'یاد دہانیاں بدلیں' },
  'ur-Latn': { rtl: false, subject: 'Aap ki niji yaad dihani', greeting: 'Assalam o alaikum,', body: 'Aap ne aaj yaad dihani maangi thi. Niji taur par dekhne ke liye app kholein.', button: 'App kholein', footer: 'Yaad dihaniyan badlein' },
  ar: { rtl: true, subject: 'تذكيرك الخاص', greeting: 'السلام عليكم،', body: 'طلبت تذكيرًا اليوم. افتحي التطبيق للاطلاع عليه بخصوصية.', button: 'فتح التطبيق', footer: 'إدارة التذكيرات' },
};

const HOUR = 3_600_000;
/** Later than this after its time, a reminder is only noise and is dropped. */
export const WORTH_HOURS = 6;

const safe = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);

// One column, system fonts, no picture, nothing loaded from anywhere: opening it tells nobody anything.
export function render(language, links) {
  const t = LANGUAGES[language] ?? LANGUAGES.en, dir = t.rtl ? 'rtl' : 'ltr', side = t.rtl ? 'right' : 'left';
  const lang = LANGUAGES[language] ? language : 'en';
  const html = `<!DOCTYPE html>
<html lang="${lang}" dir="${dir}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark"><title>${safe(t.subject)}</title></head>
<body style="margin:0;padding:24px 12px;background:#f3f6f1;font-family:system-ui,'Segoe UI',Roboto,Arial,sans-serif;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr><td align="center">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" dir="${dir}" style="max-width:480px;background:#fffdf7;border-top:6px solid #0b5d44;border-radius:16px;">
<tr><td style="padding:28px 24px;text-align:${side};color:#1b2a24;font-size:17px;line-height:1.7;">
<h1 style="margin:0 0 14px;font-size:22px;line-height:1.4;color:#0b5d44;">${safe(t.subject)}</h1>
<p style="margin:0 0 8px;">${safe(t.greeting)}</p>
<p style="margin:0 0 22px;">${safe(t.body)}</p>
<a href="${safe(links.open)}" style="display:inline-block;padding:14px 26px;background:#0b5d44;color:#ffffff;text-decoration:none;border-radius:12px;font-weight:600;">${safe(t.button)}</a>
<p style="margin:26px 0 0;font-size:14px;"><a href="${safe(links.manage)}" style="color:#0b5d44;">${safe(t.footer)}</a></p>
</td></tr></table></td></tr></table></body></html>`;
  const text = `${t.greeting}\n\n${t.body}\n\n${t.button}: ${links.open}\n\n${t.footer}: ${links.manage}\n`;
  return { subject: t.subject, html, text, language: lang };
}

const key = (job) => `${job.owner}|${job.revision}|${job.slot}`;

/**
 * Takes over what the phone wants now. Everything still waiting from an earlier revision is cancelled,
 * so a corrected or finished forecast never sends its old reminder. The same slot is never stored twice.
 */
export function replace(jobs, owner, revision, wanted) {
  const kept = jobs.map((job) => (job.owner === owner && job.state === 'waiting' && job.revision !== revision ? { ...job, state: 'cancelled' } : job));
  const known = new Set(kept.map(key));
  const fresh = [];
  for (const one of wanted) {
    const job = { id: one.id, owner, revision, slot: one.slot, due: one.due, expires: one.due + WORTH_HOURS * HOUR, state: 'waiting' };
    if (known.has(key(job))) continue;
    known.add(key(job));
    fresh.push(job);
  }
  return [...kept, ...fresh];
}

/** Whether a due job may still go out. Asked again right before sending, not only when it was planned. */
export function verdict(job, member, now) {
  if (job.state !== 'waiting' || now < job.due) return 'wait';
  if (!member || member.id !== job.owner || !member.optedIn || !member.addressVerified) return 'cancelled';
  if (member.revision !== job.revision) return 'cancelled';
  return now > job.expires ? 'missed' : 'send';
}

/** `claim(id)` must turn waiting into sending in one step and say whether this caller did it. */
export async function deliver({ jobs, memberOf, claim, finish, sender, now, links }) {
  const report = { sent: 0, cancelled: 0, missed: 0, failed: 0 };
  for (const job of jobs) {
    const member = await memberOf(job.owner), what = verdict(job, member, now);
    if (what === 'wait') continue;
    if (what !== 'send') {
      await finish(job.id, what);
      report[what]++;
      continue;
    }
    if (!(await claim(job.id))) continue;
    try {
      // The id lets the sender drop a repetition, too.
      await sender({ to: member.address, id: job.id, ...render(member.language, links) });
      await finish(job.id, 'sent');
      report.sent++;
    } catch {
      // Not tried again: better no reminder than two. The one on the phone is still there.
      await finish(job.id, 'failed');
      report.failed++;
    }
  }
  return report;
}

/** For development: keeps every message and sends none. */
export function sink() {
  const box = [];
  return { box, sender: async (message) => { box.push(message); } };
}

export async function handle() {
  return new Response(JSON.stringify({ error: 'no_sender' }), { status: 503, headers: { 'content-type': 'application/json' } });
}

if (globalThis.Deno) globalThis.Deno.serve(handle);
