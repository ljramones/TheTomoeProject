'use strict';
const $ = id => document.getElementById(id), data = window.screening, clock = window.EditClock;
const movie = $('picture'), peer = $('peer'), media = f => 'media/' + f;
const trackNames = ['ambience', 'effects', 'dialogue'], stems = {}, tracks = {}, seen = {
  A: new Set(),
  B: new Set()
};
const key = 'tomoe-screening-' + (data.id || 'edition') + '-revision';
let base = 'A', draft = {}, ed, layout, frame = 0, playing = false, compare = false, breaking = false;
let assembly = false, af = 0, epoch = 0, first = 0, anim = 0, lastClip = null, activePanel = '',
    studyStart = 0;
function text(id, s) {
  $(id).textContent = s;
}
function btn(label, fn) {
  const b = document.createElement('button');
  b.textContent = label;
  b.onclick = fn;
  return b;
}
function option(select, value, label = value) {
  select.add(new Option(label, value));
}
function fps() {
  return ed.fps[0] / ed.fps[1];
}
function tc(f) {
  const r = Math.round(fps()), sec = Math.floor(f / r);
  return [Math.floor(sec / 3600), Math.floor(sec / 60) % 60, sec % 60, f % r]
      .map(x => String(x).padStart(2, '0'))
      .join(':');
}
function tryPlay(v) {
  v.play().catch(() => {});
}
function sync(v, pos, go, hard = false) {
  if (!Number.isFinite(pos)) return;
  if (hard || Math.abs(v.currentTime - pos) > (go ? .12 : .01)) {
    try {
      v.currentTime = pos;
    } catch {
    }
  }
  if (go && v.paused) tryPlay(v);
  if (!go && !v.paused) v.pause();
}
function pause() {
  playing = false;
  cancelAnimationFrame(anim);
  movie.pause();
  peer.pause();
  Object.values(stems).forEach(v => v.pause());
  text('toggle', 'Play');
}
function part() {
  return clock.at(layout, frame);
}
function sf() {
  return clock.source(layout, frame);
}
function corresponding(f, target) {
  const from = ed.shots.find(s => s.start <= f && f < s.end);
  const to = target.shots.find(s => s.key === from.key);
  return to && f - from.start < to.end - to.start ? to.start + f - from.start : null;
}
function enter(k, changes = {}, f = 0) {
  pause();
  assembly = false;
  breaking = false;
  base = k;
  ed = data.editions[k];
  draft = {...changes, base: k};
  layout = clock.assemble(ed, draft);
  movie.src = media(k + '.mp4');
  movie.poster = media(ed.panels[0].image);
  for (const name of trackNames) {
    stems[name].src = media(k + '-' + name + '.m4a');
  }
  $('seek').max = layout.frames - 1;
  $('source').max = ed.shots.filter(s => s.source !== null).at(-1).end - ed.ranges.crossing - 1;
  $('testimony').value = draft.testimony || 'original';
  $('omit').checked = !!draft.omitDusk;
  $('fault').value = draft.fault || 'safe';
  if ($('other').value === base) $('other').value = base === 'B' ? 'A' : 'B';
  peer.src = media($('other').value + '.mp4');
  activePanel = '';
  makeBoard();
  episodeView();
  findingList();
  seek(f);
  text('voice', ed.voice.join(' / ') + '. Timing remains an adaptation estimate.');
}
function seek(f, hard = true) {
  frame = Math.max(0, Math.min(layout.frames - 1, Math.round(f)));
  if (hard) {
    first = assembly ? af : frame;
    epoch = performance.now();
    lastClip = null;
  }
  draw(hard);
}
function draw(hard) {
  const clip = part(), f = sf(), sh = ed.shots.find(s => s.start <= f && f < s.end);
  const card = assembly ? assemblyRow() : null;
  const isCard = !!card && card.type !== 'scripted';
  $('card').hidden = !isCard;
  if (isCard) text('card', card.title + ' · ' + card.type);
  const jump =
      hard || (lastClip !== clip && (!lastClip || lastClip.stop !== clip.src || lastClip.hold || clip.hold));
  if (!isCard)
    sync(movie, f / fps(), playing && !clip.hold, jump);
  else
    movie.pause();
  const solo = trackNames.some(n => tracks[n].solo), split = solo || trackNames.some(n => tracks[n].mute);
  movie.muted = $('mute').checked || split || clip.hold || isCard;
  for (const n of trackNames) {
    const enabled =
        split && !$('mute').checked && !tracks[n].mute && (!solo || tracks[n].solo) && !clip.hold && !isCard;
    stems[n].muted = !enabled;
    if (enabled)
      sync(stems[n], f / fps(), playing, jump);
    else
      stems[n].pause();
  }
  $('peerBox').hidden = !compare;
  $('peerChoice').hidden = !compare;
  $('switch').hidden = !compare;
  if (compare) {
    const other = data.editions[$('other').value], match = corresponding(f, other);
    if (match === null || isCard) {
      peer.pause();
      peer.style.visibility = 'hidden';
      text('peerLabel', 'No equivalent performance');
    } else {
      peer.style.visibility = 'visible';
      sync(peer, match / fps(), playing && !clip.hold, jump);
      text(
          'peerLabel',
          other.label + ' · episode ' + other.shots.find(s => s.start <= match && match < s.end).ep);
    }
  }
  const cap = ed.captions.find(c => c.start <= f && f < c.end);
  $('caption').hidden = !cap || !$('cc').checked || isCard || clip.hold;
  if (cap) text('caption', cap.speaker + ' · ' + cap.text);
  const guide = ed.panels.find(p => p.id === clip.panel)?.guides;
  $('guide').toggleAttribute('hidden', !guide?.focus || !$('overlay').checked || playing || $('board').hidden);
  if (!$('guide').hasAttribute('hidden')) {
    const pt = guide.focus;
    $('focus').setAttribute('cx', pt[0]);
    $('focus').setAttribute('cy', pt[1]);
    $('eyeline').setAttribute('d', guide.eye ? 'M' + guide.eye.join(' ') + 'L' + pt.join(' ') : '');
    $('motion').setAttribute('d', guide.motion ? 'M' + pt.join(' ') + 'L' + guide.motion.join(' ') : '');
  }
  $('seek').value = frame;
  text('tc', tc(frame));
  text('total', tc(layout.frames));
  $('breakBox').hidden = !breaking;
  const source = sh.source === null ?
      '' :
      '  /  Crossing ' + tc(f - ed.ranges.crossing) + '  /  Shot +' + (f - sh.start);
  text(
      'now',
      base + '  /  Episode ' + clip.ep + '  /  ' + sh.title + '  /  Source episode ' +
          tc(sh.episodeFrame + f - sh.start) + source);
  if (activePanel !== clip.panel) {
    activePanel = clip.panel;
    const p = ed.panels.find(p => p.id === clip.panel), b = ed.blocks.find(b => b.id === p.block);
    document.querySelectorAll('#strip button')
        .forEach(el => el.classList.toggle('active', el.dataset.id === p.id));
    text(
        'notes',
        sh.id + '  ·  ' + p.pose + '  ·  ' + b.text + '  /  ' + sh.camera + '  /  ' + sh.sound + '  /  ' +
            sh.coverage);
    $('panelEdit').value = p.id;
  }
  if (assembly) {
    $('assemblySeek').value = af;
    text('clockNow', tc(af) + '  /  ' + (card?.title || ''));
  }
  text(
      'timing',
      base + '  ·  Episode one ' + tc(layout.br) + '  ·  Episode two ' + tc(layout.frames - layout.br) +
          '  ·  Full screening ' + tc(layout.frames) + '  ·  Episode one unallocated ' + tc(layout.gap));
  lastClip = clip;
}
function start() {
  breaking = false;
  if (playing) {
    pause();
    draw(true);
    return;
  }
  if (!assembly && frame >= layout.frames - 1) seek(0);
  playing = true;
  epoch = performance.now();
  first = assembly ? af : frame;
  text('toggle', 'Pause');
  draw(true);
  anim = requestAnimationFrame(tick);
}
function tick(now) {
  if (!playing) return;
  const want = first + Math.max(0, Math.floor((now - epoch) * fps() / 1000));
  if (assembly) {
    af = Math.min(want, ed.ranges['1'].target - 1);
    let row = assemblyRow();
    if (row?.type === 'gap' && $('skip').checked) {
      af = row.end;
      if (af >= ed.ranges['1'].target) {
        pause();
        return;
      }
      epoch = now;
      first = af;
      row = assemblyRow();
    }
    if (row?.type === 'scripted') frame = row.virtual + af - row.start;
    if (want >= ed.ranges['1'].target) {
      pause();
      draw(true);
      return;
    }
  } else {
    if (frame < layout.br && want >= layout.br && !$('seamless').checked) {
      pause();
      breaking = true;
      seek(layout.br - 1);
      return;
    }
    frame = Math.min(layout.frames - 1, want);
    if (frame === layout.frames - 1) {
      pause();
      draw(true);
      return;
    }
    if (seen[base] && frame < layout.br) {
      seen[base].add(Math.floor(frame / fps()));
      $('recommend').hidden =
          !(seen.A.size >= Math.floor(data.editions.A.ranges['1'].end / fps()) &&
            seen.B.size >= Math.floor(data.editions.B.ranges['1'].end / fps()));
    }
  }
  draw(false);
  anim = requestAnimationFrame(tick);
}
function makeBoard() {
  const strip = $('strip'), print = $('printBoard'), picker = $('panelEdit');
  strip.replaceChildren();
  print.replaceChildren();
  picker.replaceChildren();
  for (const c of layout.clips.filter(c => !c.hold)) {
    const p = ed.panels.find(p => p.id === c.panel), b = ed.blocks.find(b => b.id === p.block),
          sh = ed.shots.find(s => s.id === p.shot);
    const el = btn('', () => {
      assembly = false;
      pause();
      breaking = false;
      seek(c.start)
    });
    el.dataset.id = p.id;
    const img = document.createElement('img');
    img.src = media(p.image);
    img.loading = 'lazy';
    img.alt = sh.title + ' · ' + p.pose;
    el.append(img);
    const label = document.createElement('span');
    label.textContent = tc(c.start) + ' · ' + sh.title;
    el.append(label);
    strip.append(el);
    option(picker, p.id, p.shot + ' / ' + p.pose);
    const article = document.createElement('article'), txt = document.createElement('div');
    const image = img.cloneNode();
    image.loading = 'eager';
    txt.textContent = p.id + ' / ' + tc(c.start) + ' / ' + (c.end - c.start) + ' frames. ' + b.text + ' · ' +
        sh.camera + ' · ' + sh.sound;
    article.append(image, txt);
    print.append(article);
  }
}
function episodeRows() {
  const e = Number($('episode').value), src = ed.assembly.filter(r => r.ep === e);
  // Rebuild the scripted portion from the live edit. Titles, outlines and the gap keep their own identity.
  const rows = [], push = (r, n) => {
    const lo = rows.at(-1)?.end || 0;
    rows.push({...r, start: lo, end: lo + n});
  };
  for (const r of src.filter(
           r => r.type !== 'scripted' && r.type !== 'gap' && r.id !== 'credits' && r.ep === 1))
    push(r, r.end - r.start);
  for (const c of layout.clips.filter(c => c.ep === e))
    push(
        {
          id: c.panel,
          title: ed.shots.find(s => s.key === ed.panels.find(p => p.id === c.panel).key).title,
          type: 'scripted',
          screen: c.src,
          virtual: c.start
        },
        c.end - c.start);
  for (const r of src.filter(r => r.id === 'credits' || (r.ep === 2 && r.type === 'outlined')))
    push(r, r.end - r.start);
  const end = rows.at(-1)?.end || 0;
  if (end < ed.ranges['1'].target)
    push({id: 'gap', title: 'Unallocated', type: 'gap'}, ed.ranges['1'].target - end);
  return rows;
}
let rows = [];
function assemblyRow() {
  return rows.find(r => r.start <= af && af < r.end);
}
function episodeView() {
  rows = episodeRows();
  $('assemblySeek').max = ed.ranges['1'].target - 1;
  const grouped = [];
  for (const r of rows) {
    const prev = grouped.at(-1);
    if (prev && prev.title === r.title && prev.type === r.type)
      prev.end = r.end;
    else
      grouped.push({...r});
  }
  const ruler = $('ruler');
  ruler.replaceChildren();
  for (const r of grouped) {
    const b = btn(r.title, () => assemblyAt(r.start));
    b.style.flexGrow = r.end - r.start;
    b.className = r.type;
    ruler.append(b);
  }
  const gap = rows.find(r => r.type === 'gap');
  text(
      'assemblySummary',
      '24-minute planning canvas · ' + tc(gap?.start || Number($('assemblySeek').max) + 1) + ' allocated · ' +
          tc(gap ? gap.end - gap.start : 0) + ' open');
}
function assemblyAt(f) {
  pause();
  breaking = false;
  assembly = true;
  af = Math.max(0, Math.min(Number($('assemblySeek').max), f));
  const r = assemblyRow();
  if (r?.type === 'scripted') frame = r.virtual + af - r.start;
  draw(true);
}
function findingList() {
  const box = $('issues');
  box.replaceChildren();
  if (!layout.issues.length)
    text(
        'issues',
        'No declared edit finding. Hem state remains unknown. Rippled reflections, shadow recognition, performance and compressed readability need human review.');
  for (const i of layout.issues)
    box.append(btn(tc(i.frame) + ' · ' + i.reason + ' ' + i.fix, () => {
      pause();
      assembly = false;
      seek(i.frame);
      $('diagnostic').hidden = draft.fault !== 'Far mark';
    }));
  $('diagnostic').hidden = true;
  const q = data.checks;
  text(
      'control',
      'Source ' + ed.clue + ' · five cloth samples visible to each viewpoint. Original separation ' +
          q.painted.separation.toFixed(3) + ' / ' + q.dark.separation.toFixed(3) +
          '. Review below 0.105. Decoded Painted Film ' +
          data.verification[base].decodedClothSeparation.toFixed(3) + ' (separate measurement).');
}
function revise(values) {
  const prev = sf();
  const next = {...draft, ...values};
  enter(base, next);
  seek(clock.locate(layout, prev) ?? 0);
}
function saved() {
  const obj = {...draft, base, version: 1, edition: data.id};
  localStorage.setItem(key, JSON.stringify(obj));
  text('saved', 'Saved ' + base + ' locally.');
  return obj;
}
function study(kind) {
  const s = $('studies');
  s.hidden = false;
  $('studyLeft').src = media('painted.mp4');
  $('studyRight').src = media(kind + '.mp4');
  text('studyLabel', kind === 'witness' ? 'Nia’s eye · same frame' : 'Dark Seinen · same camera');
  const [lo, hi] = data.checks.studyRange;
  studyStart = lo;
  $('studySeek').max = hi - lo - 1;
  $('studySeek').value = ed.clue - lo;
  for (const v of [$('studyLeft'), $('studyRight')]) {
    v.onloadedmetadata = () => {
      v.currentTime = (ed.clue - lo) / fps();
    };
  }
  pause();
  assembly = false;
  seek(clock.locate(layout, ed.ranges.crossing + ed.clue) ?? 0);
}
let studyTimer = 0;
function stopStudies() {
  cancelAnimationFrame(studyTimer);
  $('studySound').pause();
  [$('studyLeft'), $('studyRight')].forEach(v => v.pause());
}
function studyFrame(i) {
  $('studySeek').value = i;
  for (const v of [$('studyLeft'), $('studyRight')]) v.currentTime = i / fps();
}
function compareOn(yes) {
  compare = yes;
  $('compare').setAttribute('aria-pressed', String(yes));
  draw(true);
}
for (const id of ['A', 'B'])
  $('play' + id).onclick = () => {
    enter(id);
    start();
  };
$('toggle').onclick = start;
$('seek').oninput = () => {
  assembly = false;
  pause();
  breaking = false;
  seek(Number($('seek').value));
};
$('next').onclick = () => {
  assembly = false;
  pause();
  seek(frame + 1);
};
$('prev').onclick = () => {
  assembly = false;
  pause();
  seek(frame - 1);
};
$('continue').onclick = () => {
  breaking = false;
  seek(layout.br);
  start();
};
$('compare').onclick = () => compareOn(!compare);
$('other').onchange = () => {
  peer.src = media($('other').value + '.mp4');
  draw(true);
};
$('switch').onclick = () => {
  const dest = $('other').value, f = corresponding(sf(), data.editions[dest]);
  if (f !== null) enter(dest, {}, f);
};
for (const id of ['cc', 'mute', 'overlay']) $(id).onchange = () => draw(true);
$('zoom').oninput = () => document.documentElement.style.setProperty('--thumb', $('zoom').value + 'px');
$('print').onclick = () => window.print();
document.querySelectorAll('[data-tab]').forEach(b => b.onclick = () => {
  for (const el of document.querySelectorAll('.tab')) el.hidden = el.id !== b.dataset.tab;
  for (const el of document.querySelectorAll('[data-tab]'))
    el.setAttribute('aria-selected', String(el === b));
  assembly = false;
  pause();
  stopStudies();
  draw(true);
});
$('episode').onchange = () => {
  episodeView();
  assemblyAt(0);
};
$('assemblySeek').oninput = () => assemblyAt(Number($('assemblySeek').value));
$('assemblyPlay').onclick = () => {
  if (!assembly) assemblyAt(0);
  start();
};
function depart(k) {
  const e = data.editions[k];
  enter(k, {}, e.shots.find(s => s.key === 'cross-05').start);
}
$('silence').onclick = () => depart('B');
$('trim').onclick = () => depart('B-short');
$('saveShort').onclick = () => {
  depart('B-short');
  saved();
};
$('restore').onclick = () => depart('B');
$('save').onclick = saved;
$('reopen').onclick = () => {
  const s = JSON.parse(localStorage.getItem(key) || 'null');
  if (s && s.edition === data.id) {
    enter(s.base, s);
    text('saved', 'Reopened ' + s.base + '.');
  } else
    text('saved', 'No saved revision for this edition.');
};
$('download').onclick = () => {
  const a = document.createElement('a'),
        url = URL.createObjectURL(new Blob([JSON.stringify(saved())], {type: 'application/json'}));
  a.href = url;
  a.download = 'ferry-edit.json';
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 500);
};
$('apply').onclick = () => {
  try {
    const extra = Number($('extra').value);
    revise({
      testimony: $('testimony').value,
      omitDusk: $('omit').checked,
      holds: {...draft.holds, [$('panelEdit').value]: extra}
    });
    text('saved', layout.issues.map(i => i.reason).join(' ') || 'Edit preview updated.');
  } catch (e) {
    text('saved', e.message);
  }
};
$('jump').onclick = () => {
  const n = Number($('source').value), at = clock.locate(layout, ed.ranges.crossing + n);
  if (Number.isInteger(n) && n >= 0 && n <= Number($('source').max) && at !== null) {
    pause();
    assembly = false;
    seek(at);
  }
};
$('looks').onclick = () => study('dark');
$('eyes').onclick = () => study('witness');
$('studySeek').oninput = () => {
  stopStudies();
  studyFrame(Number($('studySeek').value));
};
$('studyPlay').onclick = () => {
  stopStudies();
  $('studySound').currentTime = 0;
  $('studySound').muted = $('mute').checked;
  tryPlay($('studySound'));
  const t = performance.now();
  function go(now) {
    const f = Math.floor((now - t) * fps() / 1000);
    if (f > Number($('studySeek').max)) return;
    studyFrame(f);
    studyTimer = requestAnimationFrame(go);
  }
  go(t);
};
option($('fault'), 'safe', 'Shore-side camera');
for (const id of Object.keys(data.editions.A.diagnostics)) option($('fault'), id);
$('fault').onchange = () => revise({fault: $('fault').value});
for (const name of trackNames) {
  stems[name] = new Audio();
  tracks[name] = {mute: false, solo: false};
  const group = document.createElement('label');
  group.append(name);
  for (const key of ['mute', 'solo']) {
    const b = btn(key, () => {
      tracks[name][key] = !tracks[name][key];
      b.setAttribute('aria-pressed', String(tracks[name][key]));
      draw(true);
    });
    group.append(b);
  }
  $('tracks').append(group);
}
window.addEventListener('keydown', e => {
  if (/INPUT|SELECT|TEXTAREA/.test(e.target.tagName)) return;
  if (e.code === 'Space') {
    e.preventDefault();
    start();
  }
  if (e.key === 'ArrowRight') $('next').click();
  if (e.key === 'ArrowLeft') $('prev').click();
});
$('diagnostic').src = media('diagnostic.png');
enter('A');
document.body.dataset.ready = 'true';
window.screeningState = () => ({
  base,
  frame,
  source: sf(),
  playing,
  break: layout.br,
  frames: layout.frames,
  gap: layout.gap,
  compare,
  issues: layout.issues,
  assembly,
  af,
  activePanel,
  episode: part().ep,
  peerGap: peer.style.visibility === 'hidden',
  draft
});
