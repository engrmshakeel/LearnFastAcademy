import { html, mount, $, get, pct, fmtDate } from '../core.js?v=21';
import { header, batch, isTeacher, state, needBatch, empty, nav } from '../app.js?v=21';
import { urlTabs } from './_ui.js?v=21';

const A = '/app';

/** Simple SVG line chart of percentages (0–100). */
function lineChart(points) {
  if (points.length < 2) return html`<p class="small muted">Take a few more tests to see your progress line.</p>`;
  const w = 600, h = 180, p = 24;
  const xs = points.map((_, i) => p + (i * (w - 2 * p)) / (points.length - 1));
  const ys = points.map((v) => h - p - (Math.max(0, Math.min(100, v.percent)) / 100) * (h - 2 * p));
  const d = xs.map((x, i) => `${i ? 'L' : 'M'}${x.toFixed(1)},${ys[i].toFixed(1)}`).join(' ');
  return html`<svg viewBox="0 0 ${w} ${h}" role="img" aria-label="Score trend" style="width:100%;height:auto">
    <defs><linearGradient id="lg" x1="0" x2="1"><stop offset="0" stop-color="#4F46E5"/><stop offset="1" stop-color="#C026D3"/></linearGradient></defs>
    ${[0, 50, 100].map((v) => html`<line x1="${p}" x2="${w - p}" y1="${h - p - (v / 100) * (h - 2 * p)}" y2="${h - p - (v / 100) * (h - 2 * p)}" stroke="var(--outline-v)"/>
      <text x="0" y="${h - p - (v / 100) * (h - 2 * p) + 4}" font-size="10" fill="var(--muted)">${v}</text>`)}
    <path d="${d}" fill="none" stroke="url(#lg)" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
    ${xs.map((x, i) => html`<circle cx="${x}" cy="${ys[i]}" r="4" fill="#7C3AED"><title>${points[i].test_title}: ${Math.round(points[i].percent)}%</title></circle>`)}</svg>`;
}
const barRow = (label, v, sub = '') => html`<div style="margin:10px 0"><div class="spread small"><span>${label}${sub ? html` <span class="muted">${sub}</span>` : ''}</span><b>${pct(v)}</b></div>
  <div class="bar"><i style="width:${Math.max(2, Math.min(100, v || 0))}%"></i></div></div>`;

export async function progress({ el, params, query }) {
  if (!params.id && isTeacher()) { // teachers pick one of their students
    header({ title: 'Student progress', sub: 'Choose a student to see their scores and topics to improve' });
    const list = await get('/students');
    mount(el, list.length ? html`<div class="card flush">${list.map((u) => html`<a class="li" href="/app/progress/${u.id}?name=${encodeURIComponent(u.name)}" data-link><div class="bub sm ocean">${u.name.slice(0, 1)}</div>
      <div class="grow"><div class="t">${u.name}</div><div class="s">${u.roll_no ? '#' + u.roll_no : u.phone || ''}</div></div>›</a>`)}</div>`
      : empty('👥', 'No students yet', 'Students assigned to you appear here.'));
    return;
  }
  const sid = Number(params.id) || state.user.id;
  const tab = ['overview', 'history', 'improve'].includes(query.tab) ? query.tab : 'overview';
  header({ title: params.id ? (query.name || 'Student progress') : 'My progress', sub: 'Scores, ranks and topics to improve', back: params.id ? '/insights' : null });
  const [sb, hist, imp] = await Promise.all([get(`/students/${sid}/scoreboard`), get(`/students/${sid}/history`), get(`/students/${sid}/improvement`)]);
  let body;
  if (tab === 'overview') body = html`<div class="stats">
      <div class="stat ocean"><div class="v">${pct(sb.avg_percent)}</div><div class="l">Average</div></div>
      <div class="stat grape"><div class="v">${pct(sb.best_percent)}</div><div class="l">Best</div></div>
      <div class="stat sunset"><div class="v">${sb.total_xp}</div><div class="l">XP points</div></div>
      <div class="stat mint"><div class="v">${sb.tests_taken}</div><div class="l">Tests taken</div></div></div>
    <div class="sec">Score trend</div><div class="card">${lineChart(imp.progression || [])}</div>
    <div class="sec">Class rank</div><div class="card flush">${(sb.batch_ranks || []).map((r) => html`<div class="li"><div class="bub sunset">🏆</div><div class="grow t">${r.batch_name}</div><b>#${r.rank}</b><span class="small muted">of ${r.of}</span></div>`)}
      ${(sb.batch_ranks || []).length ? '' : html`<div class="li s">No rank yet.</div>`}</div>
    <div class="sec">Subjects</div><div class="card">${(imp.subjects || []).map((s) => barRow(s.subject || 'General', s.accuracy, `${s.answered} answered`))}${(imp.subjects || []).length ? '' : html`<p class="small muted">No answers yet.</p>`}</div>`;
  else if (tab === 'history') body = hist.length ? html`<div class="card flush">${hist.map((a) => html`<a class="li" href="${A}/attempts/${a.attempt_id}" data-link>
      <div class="bub ${a.passed ? 'mint' : 'rose'}">${a.passed ? '✔' : '✘'}</div><div class="grow"><div class="t">${a.test_title || 'Test'}</div><div class="s">${fmtDate(a.submitted_at, true)}${a.subject_name ? ' · ' + a.subject_name : ''} · rank ${a.rank_in_test ?? '—'}</div></div>
      <span class="badge ${a.passed ? 'ok' : 'bad'}">${pct(a.percent)}</span></a>`)}</div>` : empty('📈', 'No tests taken yet');
  else body = html`<div class="sec">Topics to work on</div>${(imp.weak_topics || []).length ? html`<div class="stack">${imp.weak_topics.map((w) => html`<div class="card">
      <div class="spread"><div><div class="t">${w.chapter}</div><div class="small muted">${w.subject}${w.topics?.length ? ' · ' + w.topics.join(', ') : ''}</div></div><span class="badge bad">${pct(w.accuracy)}</span></div>
      <div class="chips" style="margin-top:8px">${(w.materials || []).map((m) => html`<a class="chip" href="${A}/library/books/${m.id}" data-link>📘 ${m.title}</a>`)}
        ${(w.videos || []).map((v) => html`<a class="chip" href="${A}/library/videos/${v.id}" data-link>▶ ${v.title}</a>`)}
        ${(w.citations || []).map((c) => c.material_id ? html`<a class="chip" href="${A}/library/books/${c.material_id}${c.page ? '?page=' + c.page : ''}" data-link>📖 ${c.book_title}${c.page ? ', p. ' + c.page : ''}</a>` : '')}</div></div>`)}</div>`
    : empty('🌟', 'No weak topics', 'Great work — keep practising!')}
    <div class="sec">Chapters</div><div class="card">${(imp.chapters || []).map((c) => barRow(c.chapter || 'Chapter', c.accuracy, c.subject || ''))}${(imp.chapters || []).length ? '' : html`<p class="small muted">No answers yet.</p>`}</div>`;
  const q = params.id ? `&name=${encodeURIComponent(query.name || '')}` : '';
  mount(el, html`<nav class="tabs" style="margin-bottom:14px">${[['overview', 'Overview'], ['history', 'History'], ['improve', 'Improve']].map(([k, l]) => html`<a href="?tab=${k}${q}" data-link class="${tab === k ? 'on' : ''}">${l}</a>`)}</nav>${body}`);
}

export async function leaderboard({ el, query }) {
  const b = batch();
  header({ title: 'Leaderboard', sub: b?.name, batchPicker: true });
  if (!b) { mount(el, needBatch()); return; }
  const metric = query.metric === 'percent' ? 'percent' : 'points';
  const lb = await get('/leaderboard', { scope: 'batch', batch_id: b.id, metric });
  const medal = (r) => r === 1 ? '🥇' : r === 2 ? '🥈' : r === 3 ? '🥉' : '#' + r;
  mount(el, html`<nav class="tabs" style="margin-bottom:14px"><a href="?metric=points" data-link class="${metric === 'points' ? 'on' : ''}">⚡ XP points</a><a href="?metric=percent" data-link class="${metric === 'percent' ? 'on' : ''}">% Average</a></nav>
    ${lb.entries.length ? html`<div class="card flush">${lb.entries.map((e) => html`<div class="li" style="${e.is_me ? 'background:var(--primary-c)' : ''}">
      <div class="bub ${e.rank <= 3 ? 'sunset' : 'royal'}" style="font-size:${e.rank <= 3 ? '1.3rem' : '.9rem'}">${medal(e.rank)}</div>
      <div class="grow"><div class="t">${e.display_name}${e.is_me ? ' (you)' : ''}</div><div class="s">${e.tests_taken} test(s) · accuracy ${pct(e.accuracy)}</div></div>
      <b>${metric === 'points' ? e.points + ' XP' : pct(e.avg_percent)}</b></div>`)}</div>` : empty('🏆', 'No results yet', 'The leaderboard fills up after the first test.')}
    ${!isTeacher() ? html`<p class="small muted" style="margin-top:10px">Want to hide your full name? <a href="${A}/settings" data-link>Change it in Settings</a>.</p>` : ''}`);
}

export async function insights({ el }) {
  const b = batch();
  header({ title: 'Class insights', sub: b?.name, batchPicker: true });
  if (!b) { mount(el, needBatch()); return; }
  const r = await get(`/batches/${b.id}/insights`);
  const o = r.overview || {};
  mount(el, html`<div class="stats"><div class="stat ocean"><div class="v">${o.active_students ?? 0}</div><div class="l">Active students</div></div>
      <div class="stat grape"><div class="v">${pct(o.avg_percent)}</div><div class="l">Average</div></div>
      <div class="stat mint"><div class="v">${pct(o.pass_rate)}</div><div class="l">Pass rate</div></div>
      <div class="stat sunset"><div class="v">${o.attempts ?? 0}</div><div class="l">Attempts</div></div></div>
    <div class="sec">Students who need help</div><div class="card flush">${(r.struggling_students || []).map((s) => html`<a class="li" href="${A}/progress/${s.student_id}?name=${encodeURIComponent(s.name)}" data-link>
      <div class="bub rose">${s.declining ? '📉' : '⚠️'}</div><div class="grow"><div class="t">${s.name}</div><div class="s">Recent: ${(s.recent || []).map((x) => Math.round(x) + '%').join(' → ')}</div></div><span class="badge bad">${pct(s.avg_percent)}</span></a>`)}
      ${(r.struggling_students || []).length ? '' : html`<div class="li s">Nobody is struggling 🎉</div>`}</div>
    <div class="sec">All students</div><div class="card flush">${(r.student_averages || []).map((s) => html`<a class="li" href="${A}/progress/${s.student_id}?name=${encodeURIComponent(s.name)}" data-link>
      <div class="grow"><div class="t">${s.name}</div><div class="s">${s.tests} test(s)</div></div><b>${pct(s.avg_percent)}</b>›</a>`)}</div>
    <div class="sec">Weak chapters</div><div class="card">${(r.low_scoring_chapters || []).map((c) => barRow(c.chapter, c.accuracy, c.subject))}${(r.low_scoring_chapters || []).length ? '' : html`<p class="small muted">Not enough answers yet.</p>`}</div>
    <div class="sec">Most-missed questions</div><div class="card flush">${(r.most_missed_questions || []).map((q) => html`<div class="li"><div class="grow"><div class="t">${q.body}</div><div class="s">${q.test_title} · ${q.wrong}/${q.answered} wrong</div></div><span class="badge bad">${pct(q.wrong_rate * (q.wrong_rate <= 1 ? 100 : 1))}</span></div>`)}
      ${(r.most_missed_questions || []).length ? '' : html`<div class="li s">Nothing yet.</div>`}</div>`);
}
export { nav };
