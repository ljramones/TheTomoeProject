'use strict';
const el = id => document.getElementById(id);
const make = (tag, text) => {
  const node = document.createElement(tag);
  node.textContent = text;
  return node
};
const choices = {
  spacing: ['near', 'apart'],
  scale: ['low', 'high'],
  carry: ['left', 'right'],
  surface: ['dry', 'wet']
};
const questions = {
  spacing: ['How much space between them?', 'A smaller gap brings the hand toward the coat. A wider gap separates the silhouettes. Compare them at the same camera distance.'],
  scale: ['Where should the shoulder fall?', 'Compare both shoulder marks against the standing figure. Keep the camera fixed to see how the height changes the reach.'],
  carry: ['Which side carries the attachment?', 'Follow the fastening around the turnaround. Changing sides affects the equipment sheet and the opening.'],
  surface: ['How should the garment read on arrival?', 'Compare the dry and wet arrival studies. The neutral turnaround keeps the original surface.']
};
let book, preview, loaded, closed = false;
function unavailable() {
  closed = true;
  document.body.replaceChildren(
      make('p', 'Edition unavailable. Close this tab and reopen the authorized local book.'))
}
async function request(path, body) {
  const r = await fetch(
      path,
      body ?
          {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)} :
          {});
  if (!r.ok) throw Error('Request declined. Check the current edition, selection and decision note.');
  return r.json();
}
async function refresh() {
  try {
    book = await request('state');
    preview = {...book.options};
    render()
  } catch {
    unavailable()
  }
}
async function decision(action, extra = {}) {
  try {
    await request(
        'decision',
        {sequence: book.sequence, action, key: el('key').value, reason: el('note').value, ...extra});
    await refresh();
    if (!closed) el('feedback').textContent = 'Decision recorded.'
  } catch (e) {
    await refresh();
    if (!closed) el('feedback').textContent = e.message
  }
}
function select(items) {
  const s = document.createElement('select');
  for (const [v, label] of items) s.add(new Option(label, v));
  return s
}
function draw() {
  const k = el('key').value, look = el('look').value;
  const [question, consequence] = questions[k];
  el('question').textContent = question;
  el('consequence').textContent = consequence;
  el('pair').innerHTML = Studies.pair(preview, el('camera').value, look, el('pose').checked);
  el('comparison').hidden = !el('compare').checked;
  el('saved-pair').replaceChildren();
  if (el('compare').checked)
    el('saved-pair').innerHTML =
        Studies.pair(book.options, el('camera').value, look, el('pose').checked);
  el('affected').textContent = 'Affects ' + book.affected[k].join(', ') + '.';
  el('alternatives').replaceChildren();
  for (const v of choices[k]) {
    const b = make('button', v);
    b.setAttribute('aria-pressed', String(preview[k] === v));
    b.onclick = () => {
      preview = {...book.options, [k]: v};
      draw()
    };
    el('alternatives').append(b);
  }
  el('plates').replaceChildren();
  for (const s of book.subjects) {
    const f = document.createElement('figure'), drawing = document.createElement('div');
    const base = {...preview, surface: 'dry'};
    drawing.innerHTML =
        Studies.sheet(base, s.role, look, s.study) + (s.role === 'figure' ? Studies.detail(base) : '');
    f.append(
        make('h3', s.label), drawing,
        make(
            'figcaption',
            s.role === 'setting' ?
                'Proposed entrances, occlusion, route and light. Connections between landmarks are invented.' :
                'Provisional construction and material assumptions. Identity and ownership await evidence review.'));
    const link = make('a', 'Review candidate passages');
    link.href = '#evidence';
    link.onclick = () => {
      el('filter').value = s.id;
      matches()
    };
    f.append(link);
    el('plates').append(f);
  }
  if (preview.surface === 'wet') {
    const f = document.createElement('figure'), d = document.createElement('div');
    d.innerHTML = Studies.sheet(preview, 'figure', look);
    f.append(make('h3', 'Arrival only'), d);
    el('plates').append(f);
  }
}
function matches() {
  const container = el('matches'), selected = el('filter').value;
  container.replaceChildren();
  const rows = book.evidence.filter(r => !selected || r.subject === selected);
  if (!rows.length) container.append(make('p', 'No candidates indexed for this subject.'));
  for (const r of rows) {
    const box = document.createElement('details'), s = r.span;
    box.append(make('summary', `Ch. ${s.chapter} ¶${s.paragraph} · ${r.wording} · ${r.interpretation}`));
    box.ontoggle = () => {
      if (!box.open || box.childElementCount > 1) return;
      const p = document.createElement('p'), chars = Array.from(r.context);
      p.append(chars.slice(0, s.start).join(''), make('mark', r.wording), chars.slice(s.end).join(''));
      box.append(
          make('small', r.before), p, make('small', r.after),
          make('p', `Parts ${s.parts.join(', ')} · offsets [${s.start}, ${s.end})`));
      const subj = select([['unresolved', 'Unresolved'], ...book.subjects.map(s => [s.id, s.label])]);
      const kind = select([
        'unreviewed', 'direct description', 'testimony', 'inference', 'figurative', 'conflicting',
        'explicit negative', 'unknown'
      ].map(x => [x, x]));
      subj.value = r.association;
      kind.value = r.interpretation;
      const fields = {association: subj, interpretation: kind};
      for (const [k, name] of [
               ['association', 'Subject'], ['interpretation', 'Interpretation'],
               ['observer', 'Who saw or said it?'], ['feature', 'Feature'],
               ['applicability', 'Interval / viewpoint / condition'], ['basis', 'Design authority'],
               ['visibility', 'Placement visibility']]) {
        if (k === 'basis' || k === 'visibility') {
          const allowed = k === 'basis' ?
              ['unassigned', 'author fact', 'adaptation proposal', 'temporary assumption'] :
              ['author only', 'placement review required'];
          fields[k] = select(allowed.map(x => [x, x]));
          fields[k].value = r[k];
        }
        if (!fields[k]) {
          fields[k] = document.createElement('input');
          fields[k].value = r[k];
          fields[k].maxLength = 240
        }
        const l = make('label', name + ' ');
        l.append(fields[k]);
        box.append(l, ' ');
      }
      const b = make('button', 'Save attribution');
      b.onclick = () => decision(
          'review',
          {key: r.id, ...Object.fromEntries(Object.entries(fields).map(([k, v]) => [k, v.value]))});
      box.append(b);
      const link = make('a', 'Open associated sheet');
      link.href = '#sheets';
      link.onclick = () => {
        const subjects = book.subjects;
        const i = subjects.findIndex(
            s => s.id === (r.association === 'unresolved' ? r.subject : r.association));
        if (i >= 0) requestAnimationFrame(() => el('plates').children[i].scrollIntoView())
      };
      box.append(' ', link);
    };
    container.append(box);
  }
}
function render() {
  el('treatments').textContent = book.treatmentNotes.join(' ');
  el('title').textContent =
      book.subjects.filter(s => ['figure', 'animal'].includes(s.role)).map(s => s.label).join(' & ');
  const prev = el('filter').value;
  for (const id of ['subject', 'filter']) {
    const s = el(id);
    s.replaceChildren();
    if (id === 'filter') s.add(new Option('All candidates', ''));
    for (const r of book.subjects) s.add(new Option(r.label, r.id));
  }
  el('filter').value = prev;
  el('coverage')
      .replaceChildren(...book.coverage.map(
          c => make(
              'p',
              `Chapter ${c.chapter} · ${c.paragraphs} paragraphs · ${c.candidates} spans in ${
                  c.candidateParagraphs} paragraphs · ${c.reviewed} reviewed · ${
                  c.unresolved} unresolved. Uncovered: ${c.uncovered.join(', ') || 'none'}.`)));
  el('history').replaceChildren(...book.decisions.map(
      d => make(
          'li', [d.time, d.actor, d.action, d.key, d.value, d.reason].filter(Boolean).join(' · '))));
  el('designs').replaceChildren(...book.manifest.designs.map(
      d => make('p', `${d.role} · ${d.state} · ${d.approval}. Used by ${d.placements.join(', ')}.`)));
  el('release').hidden = book.mode !== 'invented';
  matches();
  draw();
}
for (const k of ['camera', 'look', 'pose', 'compare', 'key'])
  el(k).onchange = () => {
    if (k === 'key') preview = {...book.options};
    draw()
  };
el('filter').onchange = matches;
for (const k of ['undo', 'restore', 'withdraw', 'approve', 'release', 'defer'])
  el(k).onclick = () => decision(k);
el('save').onclick = () => decision('revise', {value: preview[el('key').value]});
el('print').onclick = async () => {
  try {
    await request('authority');
    document.body.classList.add('printing');
    window.print()
  } catch {
    unavailable()
  }
};
el('read').onclick = async () => {
  try {
    let c = Number(el('ch').value), p = Number(el('par').value);
    el('source').value = await request('paragraph?c=' + c + '&p=' + p);
    loaded = [c, p]
  } catch {
    loaded = null;
    el('source').value = '';
    el('feedback').textContent = 'Unknown paragraph.'
  }
};
el('add').onclick = () => {
  const t = el('source');
  if (!loaded) return;
  decision('add', {
    chapter: loaded[0],
    paragraph: loaded[1],
    start: Array.from(t.value.slice(0, t.selectionStart)).length,
    end: Array.from(t.value.slice(0, t.selectionEnd)).length,
    subject: el('subject').value,
    wording: t.value.slice(t.selectionStart, t.selectionEnd)
  })
};
el('ch').oninput = el('par').oninput = () => {
  loaded = null;
  el('source').value = ''
};
refresh();
setInterval(async () => {
  if (!closed) try {
      await request('authority')
    } catch {
      unavailable()
    }
}, 30000);
window.addEventListener('pageshow', e => {
  if (e.persisted) location.reload()
});

window.addEventListener('afterprint', () => document.body.classList.remove('printing'));
