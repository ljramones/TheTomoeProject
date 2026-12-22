'use strict';
const D = window.motionCase, $ = id => document.getElementById(id), video = $('movie');
const at = n => D.model[n - D.lead], inside = n => n >= D.start && n < D.end;
const mapped = (kind, n) => D.replays[kind] && inside(n) ? D.replays[kind].indices[n - D.start] : n;
const img = (kind, n) => kind === 'board' ? 'board/' + n + '.png' :
    kind === 'candidate'                  ? D.candidate.directory + '/' + (n - D.start) + '.png' :
                                            'reference/' + mapped(kind, n) + '.png';
const title = {
  watch: 'First viewing',
  compare: 'Matched pictures',
  inspect: 'Frame inspection',
  findings: 'Evidence',
  decide: 'Review notes'
};
let tab = 'watch', frame = D.lead, playing = false, substitution = null, blink = false, point = null,
    editing = null;
let seekGeneration = 0, callback = 0, state = [];
const key = 'ferry-motion-review.v1', baseline = {
  response: null,
  marks: [],
  reviewed: []
};
function msg(s) {
  $('notice').textContent = s
}
function elem(tag, value) {
  const e = document.createElement(tag);
  if (value !== undefined) e.textContent = value;
  return e
}
function control(name, fn) {
  const b = elem('button', name);
  b.onclick = fn;
  return b
}
function current() {
  return state.at(-1) || baseline
}
function reopen() {
  try {
    const old = JSON.parse(localStorage.getItem(key + '.' + D.reviewKey) || 'null');
    if ((old && old.key !== D.reviewKey) ||
        (!old && localStorage.getItem(key) && localStorage.getItem(key) !== D.reviewKey)) {
      state = [];
      msg('Earlier review belongs to different media, edit, window or test revision.');
      return
    }
    state = old?.history || [];
    if (old) msg('Saved review reopened.');
  } catch {
    state = [];
    msg('Saved review could not be read.')
  }
}
function save(edit) {
  const next = structuredClone(current());
  edit(next);
  state.push(next);
  persist();
  notes()
}
function persist() {
  localStorage.setItem(key, D.reviewKey);
  localStorage.setItem(key + '.' + D.reviewKey, JSON.stringify({key: D.reviewKey, history: state}));
}
function tc(n) {
  return [0, Math.floor(n / 1440), Math.floor(n / 24) % 60, n % 24]
      .map(x => String(x).padStart(2, '0'))
      .join(':')
}
function sourceKind() {
  if (tab === 'inspect') return $('inspectSlot').value;
  if (tab === 'decide') return $('subject').value;
  return substitution && inside(frame) ? substitution : 'edit'
}
function sourceLabel(k) {
  return D.replays[k]?.label || {
    edit: 'Original Cut A · shore camera',
    board: '014 board · original staging',
    replay: 'Local reference replay · original edit pixels',
    candidate: 'Imported local candidate · pending review',
    empty: 'No provider take'
  }[k]
}
function pointArea(image) {
  const box = image.getBoundingClientRect(), ratio = image.naturalWidth / image.naturalHeight || 16 / 9;
  const width = Math.min(box.width, box.height * ratio), height = width / ratio;
  return {left: (box.width - width) / 2, top: (box.height - height) / 2, width, height, box};
}
function guides() {
  const box = $('guides');
  box.replaceChildren();
  box.hidden = true;
  const kind = sourceKind();
  if (tab !== 'inspect' || kind === 'candidate' || !$('exact').naturalWidth) return;
  const a = pointArea($('exact'));
  box.hidden = false;
  if ($('maskToggle').checked && frame === 768) {
    const m = elem('img');
    m.className = 'mask';
    m.src = 'cloth.png';
    m.alt = 'Original checkpoint cloth mask';
    Object.assign(
        m.style, {left: a.left + 'px', top: a.top + 'px', width: a.width + 'px', height: a.height + 'px'});
    box.append(m)
  }
  if ($('guideToggle').checked)
    for (const [name, [x, y, z]] of Object.entries(at(frame).points)) {
      if (z <= 0 || x < 0 || x >= 640 || y < 0 || y >= 360) continue;
      const mark = elem('span');
      mark.className = 'marker';
      mark.style.left = (a.left + x * a.width / 640) + 'px';
      mark.style.top = (a.top + y * a.height / 360) + 'px';
      mark.append(elem('b', name));
      box.append(mark);
    }
}
function changeImage(node, path) {
  if (node.getAttribute('src') !== path) node.src = path
}
function draw() {
  let kind = sourceKind();
  const joinReview = tab === 'decide' && kind === 'candidate' && D.candidate && [707, 780].includes(frame);
  if (joinReview) kind = 'edit';
  const unavailable = kind === 'candidate' && (!D.candidate || !inside(frame));
  const isWatch = tab === 'watch', alternate = $('slot').value;
  // A seeking audio clock must never show an out-of-window picture.
  if (blink && tab === 'compare' && alternate !== 'empty' && (alternate !== 'candidate' || inside(frame)))
    kind = alternate;
  $('exact').hidden = unavailable;
  video.style.opacity = '0';
  if (!unavailable) changeImage($('exact'), img(kind, frame));
  $('origin').textContent =
      unavailable ? (D.candidate ? 'Outside candidate interval' : 'No provider take') : sourceLabel(kind);
  $('clock').textContent = tc(frame);
  const split = tab === 'compare';
  $('monitors').classList.toggle('split', split);
  $('comparison').hidden = !split && !joinReview;
  $('third').hidden = !split;
  if (joinReview) {
    $('empty').hidden = true;
    $('boardFrame').hidden = false;
    changeImage($('boardFrame'), img('candidate', frame === 707 ? 708 : 779));
    $('compareOrigin').textContent = 'Imported endpoint · pending review';
    $('compareClock').textContent = tc(frame === 707 ? 708 : 779);
  }
  if (split) {
    const third = alternate === 'board' ? (D.candidate ? 'candidate' : 'empty') : 'board';
    const missing = third === 'empty' || (third === 'candidate' && !inside(frame));
    $('thirdEmpty').hidden = !missing;
    $('thirdImage').hidden = missing;
    $('thirdEmpty').textContent = third === 'candidate' ? 'Outside candidate interval' : 'No provider take';
    if (!missing) changeImage($('thirdImage'), img(third, frame));
    $('thirdLabel').textContent = sourceLabel(third);
  }
  if (split) {
    const missing = alternate === 'empty' || (alternate === 'candidate' && (!D.candidate || !inside(frame)));
    $('empty').hidden = !missing;
    $('empty').textContent =
        alternate === 'candidate' && D.candidate ? 'Outside candidate interval' : 'No provider take';
    $('boardFrame').hidden = missing;
    if (!missing) changeImage($('boardFrame'), img(alternate, frame));
    $('compareOrigin').textContent = sourceLabel(alternate);
    $('compareClock').textContent = tc(mapped(alternate, frame));
  }
  $('faultJump').hidden = !D.replays[alternate];
  $('coordinates').textContent = isWatch ? 'Original edit · Painted Film · stereo mix' :
                                           'Edit ' + frame + '  /  crossing ' + (frame - D.offset) +
          '  /  clip ' + (inside(frame) ? frame - D.start : 'handle') + '  /  ' +
          (playing ? 'presented video timestamps' : 'indexed decoded still');
  $('scrub').value = frame;
  $('markEnd').value = frame;
  $('previewStatus').textContent = substitution ?
      'Virtual substitution: ' + sourceLabel(substitution) +
          ' over [708, 780). Original audio and captions continue.' :
      'Original view. Select local replay or an imported return to preview the joins.';
  const cue = D.caption.find(c => c.start <= frame && frame < c.end);
  $('caption').hidden = !cue;
  $('caption').textContent = cue?.text || '';
  $('guideInfo').textContent = kind === 'candidate' ?
      'Candidate pixels require independent observations.' :
      '013 projections in the original camera. Offscreen landmarks are omitted. The cloth mask exists only at edit 768.';
  $('master').firstElementChild.classList.toggle(
      'native', tab === 'inspect' && $('native').checked && !playing);
  guides();
}
function stop() {
  playing = false;
  video.pause();
  seekGeneration++;
  if (callback && video.cancelVideoFrameCallback) video.cancelVideoFrameCallback(callback);
  callback = 0;
  $('play').textContent = 'Play';
}
function seek(n) {
  stop();
  frame = Math.max(D.lead, Math.min(D.stop - 1, Math.round(n)));
  point = null;
  video.currentTime = D.stamps[frame - D.lead];
  draw()
}
function segment() {
  return $('loop').value === 'clean' ? [D.start, D.end] : [D.lead, D.stop]
}
function presented(time) {
  // Use the media timestamp supplied for the actual displayed video frame.
  const local = Math.round((time - D.stamps[0]) * D.rate);
  if (local < 0 || local >= D.stamps.length || Math.abs(time - D.stamps[local]) > 0.00001) return null;
  return D.lead + local;
}
async function play() {
  if (playing) {
    stop();
    draw();
    return
  }
  if (!video.requestVideoFrameCallback) {
    msg('Exact playback needs video frame callbacks. Indexed stepping remains available.');
    return
  }
  const [lo, hi] = segment();
  if (frame < lo || frame >= hi - 1) frame = lo;
  if (video.readyState < 1) {
    msg('Opening the local edit.');
    return
  }
  video.currentTime = D.stamps[frame - D.lead];
  video.playbackRate = Number($('speed').value);
  video.muted = !$('sound').checked;
  playing = true;
  const token = ++seekGeneration;
  $('play').textContent = 'Pause';
  function tick(_, metadata) {
    if (!playing || token !== seekGeneration) return;
    if (metadata.mediaTime >= (hi / D.rate) - 0.00001) {
      video.currentTime = D.stamps[lo - D.lead];
      frame = lo;
    } else {
      const n = presented(metadata.mediaTime);
      if (n !== null && n >= lo && n < hi) frame = n;
    }
    draw();
    callback = video.requestVideoFrameCallback(tick);
  }
  callback = video.requestVideoFrameCallback(tick);
  try {
    await video.play()
  } catch {
    stop();
    draw();
    msg('Playback unavailable. Use the decoded frame controls.')
  }
}
function switchTab(id) {
  stop();
  blink = false;
  substitution = null;
  tab = id;
  point = null;
  editing = null;
  document.querySelectorAll('[data-panel]').forEach(p => p.hidden = p.dataset.panel !== id);
  document.querySelectorAll('[data-tab]')
      .forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === id)));
  $('screen').hidden = id === 'findings';
  $('screenTitle').textContent = title[id];
  $('unsafeView').hidden = true;
  $('unsafeView').parentElement.open = false;
  notes();
  draw();
}
function notes() {
  const s = current();
  $('response').value = s.response?.text || '';
  $('marks').replaceChildren();
  for (const m of s.marks) {
    const row = elem('div');
    row.className = 'note';
    row.append(control('Go to ' + m.first + '–' + m.last, () => {
                 $('subject').value = m.subject;
                 seek(m.first)
               }), elem('p', sourceLabel(m.subject) + ' · ' + m.feature + ' · ' + m.reason));
    row.append(control('Revise', () => {
      seek(m.first);
      editing = m.id;
      $('subject').value = m.subject;
      $('markEnd').value = m.last;
      $('reason').value = m.reason;
      $('feature').value = m.feature;
      $('confidence').value = m.confidence;
      point = m.point;
      msg('Editing saved mark.')
    }));
    $('marks').append(row);
  }
  $('coverage').textContent = D.candidate ?
      s.reviewed.filter(inside).length +
          ' of 72 candidate frames inspected. Incoming and outgoing neighbours: ' +
          [707, 780].map(n => s.reviewed.includes(n) ? 'reviewed' : 'pending').join(' / ') +
          '. Creative acceptance remains open.' :
      'No provider take. Candidate coverage and motion quality remain unknown.';
  const marks = s.marks.filter(
      m => m.subject === 'candidate' && m.point && Number(m.confidence) >= .8 && m.first === m.last &&
          at(m.first).points[m.feature]);
  const values = [];
  const speeds = [];
  for (const m of marks) {
    const p = at(m.first).points[m.feature];
    if (p[2] <= 0 || p[0] < 0 || p[0] >= 640 || p[1] < 0 || p[1] >= 360) continue;
    values.push(Math.hypot(p[0] - m.point[0], p[1] - m.point[1]));
    const prev = marks.find(x => x.first === m.first - 1 && x.feature === m.feature);
    if (prev) {
      const q = at(prev.first).points[m.feature];
      speeds.push(
          Math.hypot(m.point[0] - prev.point[0] - (p[0] - q[0]), m.point[1] - prev.point[1] - (p[1] - q[1])));
    }
  }
  $('residuals').textContent =
      'Candidate vs projected mark, normalized to 640 × 360. Largest position residual: ' +
      (values.length ? Math.max(...values).toFixed(2) + ' px' : 'unknown') +
      '. Largest adjacent velocity residual: ' +
      (speeds.length ? Math.max(...speeds).toFixed(2) + ' px/frame' : 'unknown') + '.';
}
video.src = 'edit.mp4';
video.onloadedmetadata = () => seek(D.lead);
$('play').onclick = play;
$('next').onclick = () => seek(frame + 1);
$('prev').onclick = () => seek(frame - 1);
$('scrub').oninput = () => seek(Number($('scrub').value));
$('speed').onchange = () => video.playbackRate = Number($('speed').value);
$('sound').onchange = () => video.muted = !$('sound').checked;
$('loop').onchange = () => seek(segment()[0]);
$('slot').onchange = () => {
  blink = false;
  substitution = null;
  draw()
};
$('blink').onclick = () => {
  stop();
  blink = !blink;
  draw()
};
$('joinPreview').onclick = () => {
  const k = $('slot').value;
  if (!['replay', 'candidate'].includes(k)) {
    msg('Select local reference replay or an imported candidate first.');
    return
  }
  blink = false;
  substitution = k;
  $('loop').value = 'handles';
  seek(704);
  play()
};
$('restore').onclick = () => {
  substitution = null;
  blink = false;
  seek(frame);
  msg('Original picture, mix and captions restored.')
};
for (const e of document.querySelectorAll('.jumps'))
  for (const [label, n] of [
           ['Incoming 707', 707], ['Opening 708', 708], ['Fold onset 719', 719], ['Checkpoint 768', 768],
           ['Last picture 779', 779], ['Outgoing 780', 780]])
    e.append(control(label, () => seek(n)));
for (const id of ['guideToggle', 'maskToggle', 'native', 'inspectSlot', 'subject'])
  $(id).onchange = () => {
    stop();
    point = null;
    draw()
  };
$('exact').onload = guides;
window.onresize = guides;
$('unsafe').disabled = !D.hasDiagnostic;
if (!D.hasDiagnostic)
  $('unsafeInfo').textContent = 'The original far-camera diagnostic image is unavailable.';
$('maskToggle').disabled = !D.hasMask;
$('unsafe').onclick = () => {
  $('far').src = 'diagnostic.png';
  $('unsafeView').hidden = false;
  $('unsafeInfo').textContent =
      'Native material count: two exposed pixels at edit 745, clip 37. The diagnostic is separate from the original edit.'
};
$('answer').onclick = () => {
  const text = $('response').value.trim();
  if (!text) {
    msg('Enter an observation or skip.');
    return
  }
  save(s => s.response = {text, frame, skipped: false});
  msg('First-view response saved.')
};
$('skip').onclick = () => {
  save(s => s.response = {text: '', frame, skipped: true});
  msg('First viewing skipped.')
};
$('exact').onclick = e => {
  if (tab !== 'decide' || (sourceKind() === 'candidate' && !inside(frame))) return;
  const a = pointArea(e.currentTarget), x = (e.clientX - a.box.left - a.left) / a.width,
        y = (e.clientY - a.box.top - a.top) / a.height;
  if (x < 0 || x > 1 || y < 0 || y > 1) return;
  point = [x * 640, y * 360];
  $('point').textContent =
      'Marked ' + point.map(v => v.toFixed(1)).join(', ') + ' in reference pixel coordinates.';
};
$('mark').onclick = () => {
  const reason = $('reason').value.trim(), last = Number($('markEnd').value), subject = $('subject').value;
  if (!reason || !Number.isInteger(last) || last < frame || last >= D.stop ||
      (subject === 'candidate' && (!D.candidate || !inside(frame) || !inside(last)))) {
    msg('Select a valid visible source, interval and reason.');
    return
  }
  const m = {
    id: editing || crypto.randomUUID(),
    first: frame,
    last,
    subject,
    reason,
    point,
    feature: $('feature').value,
    confidence: $('confidence').value
  };
  save(s => {
    const i = s.marks.findIndex(v => v.id === m.id);
    if (i >= 0)
      s.marks[i] = m;
    else
      s.marks.push(m)
  });
  editing = null;
  point = null;
  $('reason').value = '';
  msg('Mark saved to this review.')
};
$('reviewFrame').onclick = () => {
  if (!D.candidate || $('subject').value !== 'candidate' || playing ||
      (!inside(frame) && ![707, 780].includes(frame))) {
    msg('Inspect a pending candidate or join first.');
    return
  }
  const image = inside(frame) ? $('exact') : $('boardFrame');
  if (!image.complete || !image.naturalWidth || !$('exact').complete) {
    msg('Wait for the indexed pictures to load.');
    return
  }
  save(s => {
    if (!s.reviewed.includes(frame)) s.reviewed.push(frame)
  });
  msg('Frame inspection recorded.');
};
$('reopen').onclick = () => {
  reopen();
  notes();
  draw()
};
$('undo').onclick = () => {
  if (state.length) {
    state.pop();
    persist();
    notes();
    msg('Previous local review restored.')
  }
};
for (const [key, study] of Object.entries(D.replays)) $('slot').add(new Option(study.label, key));
$('faultJump').onclick = () => {
  const study = D.replays[$('slot').value];
  if (study) seek(D.start + study.first)
};
if (D.candidate) {
  $('slot').add(new Option('Imported candidate · pending', 'candidate'));
}
function track() {
  const name = $('trackFeature').value, table = $('trajectory');
  table.replaceChildren();
  const header = elem('tr');
  for (const t of ['Edit', 'Projected x / y (px)', 'Δ x / y (px/frame)', 'Deck east (m)', 'Camera east (m)'])
    header.append(elem('th', t));
  table.append(header);
  let visible = 0;
  for (let i = 0; i < D.model.length; i++) {
    const m = D.model[i], p = m.points[name],
          inView = p[2] > 0 && p[0] >= 0 && p[0] < 640 && p[1] >= 0 && p[1] < 360;
    if (inView) visible++;
    const prior = i && D.model[i - 1].points[name], row = elem('tr');
    const loc = p.slice(0, 2).map(x => x.toFixed(2)).join(' / ') + (inView ? '' : ' · offscreen');
    for (const value
             of [D.lead + i, loc,
                 prior ? [p[0] - prior[0], p[1] - prior[1]].map(x => x.toFixed(2)).join(' / ') : '—',
                 m.deckWorld[0].toFixed(4), m.camera[0].toFixed(4)])
      row.append(elem('td', value));
    table.append(row);
  }
  $('trackSummary').textContent = visible + ' of ' + D.model.length +
      ' model projections in frame. The fixed shore mooring separates camera and boat motion in world space. An offscreen point supplies no observed pixel track. Candidate residuals use independent marks in Review notes.';
}
$('trackFeature').onchange = track;
track();
for (const b of document.querySelectorAll('[data-tab]')) b.onclick = () => switchTab(b.dataset.tab);
for (const t of D.technical) {
  const div = elem('article');
  div.className = 'finding';
  const status = elem('span', t.actual.outcome);
  status.className = 'status';
  div.append(status, elem('b', t.name), elem('p', t.actual.reason));
  const detail = elem('details');
  detail.append(
      elem('summary', 'Method and measurement'), elem('p', t.method + ' · ' + t.tolerance),
      elem('p', JSON.stringify(t.actual.value)));
  div.append(detail);
  $('checks').append(div)
}
for (const c of D.faults)
  $('matrix').append(elem(
      'p',
      c.name + ' · expected ' + c.expected + ' · observed ' + c.actual.outcome +
          (Number.isInteger(c.actual.first) ? ' · local ' + c.actual.first : '')));
for (const t of D.history)
  $('history').append(elem(
      'p',
      t.take + ' · ' + t.frames + ' frames · ' + t.decision + ' · ' + t.priorCharge +
          ' historical simulated credits · edit ' + JSON.stringify(t.editRanges)));
$('qualification').textContent = 'Local reference measurements cover 72 frames. ' +
    (D.candidate ? 'Imported return passed technical intake. Repeated decoded pictures: ' +
             JSON.stringify(D.candidate.repeatPictures) + '. Judge each hold separately. ' :
                   'No provider take. ') +
    'Visual and audience recognition decisions remain open.';
window.addEventListener('keydown', e => {
  if (/INPUT|SELECT|TEXTAREA|BUTTON/.test(e.target.tagName)) return;
  if (e.code === 'Space') {
    e.preventDefault();
    play()
  }
  if (e.key === 'ArrowRight') {
    e.preventDefault();
    seek(frame + 1)
  }
  if (e.key === 'ArrowLeft') {
    e.preventDefault();
    seek(frame - 1)
  }
});
reopen();
switchTab('watch');
document.body.dataset.ready = 'true';
window.reviewState = () => ({
  tab,
  frame,
  playing,
  substitution,
  blink,
  response: current().response,
  marks: current().marks.length,
  case: D.reviewKey
});
