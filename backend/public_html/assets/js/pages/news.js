// v1.9 News: the academy's latest posts with pictures and videos, for every signed-in user. Admins with the
// "news.manage" permission write, publish, pin and delete posts.
import { html, mount, $, get, post, patch, del, modal, toast, confirmBox, fmtDate, ago, fileUrl, uploadFile } from '../core.js?v=28';
import { header, isAdmin, empty, route, nav, can } from '../app.js?v=28';
import { onClick, urlTabs } from './_ui.js?v=28';
import { eduList } from './edunews.js?v=28';

const A = '/app';
const canWrite = () => isAdmin() && can('news.manage');
const when = (n) => n.published_at ? fmtDate(n.published_at) : 'Draft · ' + ago(n.created_at);

/** Paragraphs and links from plain text (the text is escaped by html``; only http(s) links become anchors). */
const richText = (t) => html`${String(t || '').split(/\n{2,}/).map((p) => html`<p>${p.split(/(https?:\/\/[^\s<]+)/g).map((s, i) => i % 2
  ? html`<a href="${s}" target="_blank" rel="noopener nofollow">${s}</a>` : html`${s.split('\n').map((l, j) => j ? html`<br>${l}` : l)}`)}</p>`)}`;

async function fillMedia(root) {
  root.querySelectorAll('[data-img]').forEach(async (img) => {
    try { img.src = await fileUrl(img.dataset.img); } catch { img.remove(); }
  });
  root.querySelectorAll('[data-vid]').forEach(async (v) => {
    try { v.src = await fileUrl(v.dataset.vid); } catch { v.remove(); }
  });
}

/** /app/news */
export async function news({ el, query }) {
  // v2.0: two tabs — the academy's own posts, and Education updates collected from news websites
  const edu = query.tab === 'edu';
  header({ title: 'News', sub: edu ? 'Jobs, admissions, tests, scholarships, results and more' : 'Latest from Learn Fast Academy',
    actions: canWrite() && !edu ? html`<button class="btn sm" id="newPost">＋ New post</button>` : '' });
  $('#newPost')?.addEventListener('click', () => editor());
  mount(el, html`${urlTabs([['academy', '📰 Academy news'], ['edu', '🗞 Education updates']], edu ? 'edu' : 'academy')}<div id="newsBody"><div class="skel"></div></div>`);
  const box = $('#newsBody', el);
  if (edu) return eduList(box, query);
  const list = await get('/news', { all: canWrite() ? 1 : '', limit: 50 });
  if (!list.length) { mount(box, empty('📰', 'No news yet', canWrite() ? 'Write the first post: admissions, results, events, holidays…' : 'Academy news will appear here.')); return; }
  el = box;
  mount(el, html`<div class="stack news-feed">${list.map((n) => {
    const cover = n.media.find((m) => m.kind === 'image');
    return html`<a class="card news-card" href="${A}/news/${n.id}" data-link>
      ${cover ? html`<img class="news-cover" data-img="${cover.file_id}" alt="">` : n.youtube_id ? html`<img class="news-cover" src="https://i.ytimg.com/vi/${n.youtube_id}/hqdefault.jpg" alt="" loading="lazy" referrerpolicy="no-referrer">` : ''}
      <div class="news-text"><div class="spread"><div class="small muted">${n.is_pinned ? '📌 ' : ''}${when(n)}</div>
        ${n.is_published ? '' : html`<span class="badge warn">Draft</span>`}</div>
        <div class="t" style="font-size:1.1rem">${n.title}</div>
        ${n.summary ? html`<div class="small" style="margin-top:4px">${n.summary}</div>` : ''}
        ${n.media.some((m) => m.kind === 'video') || n.video_url ? html`<div class="small muted" style="margin-top:6px">▶ Video</div>` : ''}</div></a>`;
  })}</div>`);
  fillMedia(el);
}

/** /app/news/:id */
export async function newsPost({ el, params }) {
  header({ title: 'News', back: '/news' });
  const n = await get(`/news/${params.id}`);
  header({ title: n.title, sub: when(n) + (n.author_name ? ' · ' + n.author_name : ''), back: '/news',
    actions: canWrite() ? html`<button class="btn tonal sm" id="edit">Edit</button><button class="btn ghost sm" id="delPost" style="color:#fff">Delete</button>` : '' });
  const images = n.media.filter((m) => m.kind === 'image'), videos = n.media.filter((m) => m.kind === 'video');
  mount(el, html`<article class="card news-article">
    ${n.is_published ? '' : html`<div class="banner info" style="margin-bottom:12px">📝 <span>Draft — only admins can see it. Edit and tick "Publish" to share it with everyone.</span></div>`}
    ${images[0] ? html`<img class="news-hero" data-img="${images[0].file_id}" alt="">` : ''}
    <div class="news-body">${richText(n.body)}</div>
    ${n.youtube_id ? html`<div class="news-video"><iframe src="https://www.youtube-nocookie.com/embed/${n.youtube_id}" title="Video" allow="accelerometer; encrypted-media; gyroscope; picture-in-picture; fullscreen" allowfullscreen loading="lazy"></iframe></div>`
      : n.video_url ? html`<p><a class="btn tonal" href="${n.video_url}" target="_blank" rel="noopener nofollow">▶ Watch the video</a></p>` : ''}
    ${videos.map((v) => html`<video class="news-vid" data-vid="${v.file_id}" controls preload="metadata" playsinline></video>`)}
    ${images.length > 1 ? html`<div class="news-gallery">${images.slice(1).map((m) => html`<img data-img="${m.file_id}" alt="" loading="lazy">`)}</div>` : ''}
  </article>`);
  fillMedia(el);
  el.querySelectorAll('.news-gallery img, .news-hero').forEach((img) => img.addEventListener('click', () => img.src && window.open(img.src, '_blank', 'noopener')));
  $('#edit')?.addEventListener('click', () => editor(n));
  $('#delPost')?.addEventListener('click', async () => {
    if (!(await confirmBox(`Delete "${n.title}"?`, 'The post and its pictures are removed for everyone.'))) return;
    await del(`/news/${n.id}`); toast('Post deleted'); nav('/news', true);
  });
}

/** Write or edit a post: title, text, pictures / video files, a video link, publish and pin. */
function editor(n = null) {
  let media = n ? n.media.map((m) => ({ ...m })) : [];
  const list = () => html`${media.map((m, i) => html`<span class="chip">${m.kind === 'video' ? '🎬' : '🖼'} ${m.name || 'file ' + m.file_id}
      <button type="button" class="icon-btn" data-rmm="${i}" aria-label="Remove" style="width:22px;height:22px">✕</button></span>`)}`;
  modal({ title: n ? 'Edit post' : 'New post', submit: n ? 'Save' : 'Save post', wide: true,
    body: html`<label class="field"><span>Title</span><input class="input" name="title" required maxlength="190" value="${n?.title || ''}" placeholder="e.g. Admissions open for 2027"></label>
      <label class="field"><span>Text</span><textarea class="input" name="body" rows="8" placeholder="Write the news. Links are clickable.">${n?.body || ''}</textarea></label>
      <div class="field"><span>Pictures and videos</span><div class="chips" id="media">${list()}</div>
        <div class="row wrap" style="margin-top:6px"><label class="btn tonal sm">🖼 Add pictures<input type="file" accept="image/*" multiple hidden id="pickImg"></label>
          <label class="btn tonal sm">🎬 Add a video file<input type="file" accept="video/*" hidden id="pickVid"></label><span class="small muted" id="upst"></span></div>
        <div class="hint">Up to 12 files. Pictures up to 10 MB, videos up to 500 MB. The first picture is the cover.</div></div>
      <label class="field"><span>Video link (optional)</span><input class="input" name="video_url" value="${n?.video_url || ''}" placeholder="https://youtu.be/…">
        <div class="hint">YouTube links play inside the post.</div></label>
      <label class="check"><input type="checkbox" name="is_published" ${!n || n.is_published ? 'checked' : ''}> Publish now (everyone gets a notification the first time)</label>
      <label class="check"><input type="checkbox" name="is_pinned" ${n?.is_pinned ? 'checked' : ''}> 📌 Pin to the top</label>`,
    onSubmit: async (fd) => {
      const body = { title: fd.get('title'), body: fd.get('body'), video_url: fd.get('video_url') || '', media_file_ids: media.map((m) => m.file_id),
        is_published: fd.get('is_published') === 'on', is_pinned: fd.get('is_pinned') === 'on' };
      const r = n ? await patch(`/news/${n.id}`, body) : await post('/news', body);
      toast(r.is_published ? 'Post published' : 'Draft saved'); nav(`/news/${r.id}`);
      if (n) route();
    },
    onOpen: (root) => wire(root) });
  function wire(root) {
  const redraw = () => { mount($('#media', root), list()); onClick($('#media', root), '[data-rmm]', (d) => { media.splice(Number(d.rmm), 1); redraw(); }); };
  redraw();
  const up = async (files, purpose, kind) => {
    const st = $('#upst', root);
    for (const f of files) {
      if (media.length >= 12) { toast('Up to 12 files per post', true); break; }
      try {
        st.textContent = `Uploading ${f.name}…`;
        const r = await uploadFile(f, purpose, (p) => { st.textContent = `Uploading ${f.name}… ${Math.round(p * 100)}%`; });
        media.push({ file_id: r.id, kind, name: f.name }); redraw();
      } catch (e) { toast(e.message, true); }
    }
    st.textContent = '';
  };
  $('#pickImg', root).addEventListener('change', (e) => up([...e.target.files], 'news_image', 'image'));
  $('#pickVid', root).addEventListener('change', (e) => up([...e.target.files], 'news_video', 'video'));
  }
}

/**
 * v2.1 Home highlight: the academy's own news (pinned post first, else the newest) in the academy's brand colours,
 * so it never looks like the Education updates collected from other websites.
 */
export async function latestNewsCard() {
  try {
    const [n] = await get('/news', { limit: 1 });
    if (!n) return '';
    return html`<a class="news-highlight" href="${A}/news/${n.id}" data-link>
      <div class="nh-label">📢 Academy News${n.is_pinned ? ' · 📌 Pinned' : ''}</div>
      <div class="nh-title">${n.title}</div>
      ${n.summary ? html`<div class="nh-sum">${n.summary}</div>` : ''}
      <div class="nh-foot"><span>Learn Fast Academy · ${when(n)}</span><span>Read more ›</span></div></a>`;
  } catch { return ''; }
}
