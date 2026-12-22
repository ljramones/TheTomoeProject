'use strict';
const $ = id => document.getElementById(id);
const node = (tag, text) => {
  const n = document.createElement(tag);
  n.textContent = text;
  return n
};
const option = (value, label) => new Option(label, value);
const button = (text, fn) => {
  const b = node('button', text);
  b.onclick = () => guard(fn);
  return b
};
let view, selected, queued, manual, dead = false;
function lock() {
  dead = true;
  view = queued = manual = null;
  document.body.replaceChildren(node('p', 'Profile unavailable. Reopen the authorized edition.'))
}
async function send(path, q) {
  const r = await fetch(
      path,
      q ? {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(q)} : {});
  if (!r.ok) throw Error('Review the selected edition, decision fields and revision.');
  return r.json()
}
async function guard(fn) {
  try {
    await fn()
  } catch (e) {
    try {
      await send('authority');
      $('status').textContent = e.message;
      $('status').scrollIntoView()
    } catch {
      lock()
    }
  }
}
function options(id, rows, prior, empty) {
  const s = $(id);
  s.replaceChildren();
  if (empty) s.add(option('', empty));
  for (const [k, v] of rows) s.add(option(k, v));
  if ([...s.options].some(o => o.value === prior)) s.value = prior
}
function selector() {
  const text = $('age').value.trim();
  if (text) {
    const m = text.match(/^(\d+)(?:\s*[-–]\s*(\d+))?$/);
    if (!m) throw Error('Enter an age or age range.');
    return {
      age: [+m[1], +(m[2] || m[1])]
    }
  }
  if ($('stage').value) return {stage: JSON.parse($('stage').value)};
  if ($('at').value.trim()) return {at: $('at').value.trim()};
  return $('moment').value ? {moment: $('moment').value} : {}
}
const context = () => ({
  person: $('person').value || undefined,
  selector: selector(),
  layer: $('layer').value,
  telling: +$('telling').value,
  variant: $('variant').value
});
function range(r) {
  return !r ? 'unresolved' : r[0] === r[1] ? String(r[0]) : r.join('–')
}
function art(elt, revision, label) {
  elt.replaceChildren();
  if (!revision || !revision.asset || revision.kind !== 'artwork')
    elt.append(node('strong', 'Portrait pending.'));
  else {
    const img = new Image();
    img.src = 'art/' + encodeURIComponent(revision.id);
    img.alt = label;
    elt.append(img)
  }
  elt.append(node('figcaption', label))
}
async function refresh() {
  try {
    view = await send('profile', {...context(), initial: !view})
  } catch (e) {
    if (!(await send('authority'))) lock();
    throw e
  }
  queued = null;
  $('apply').disabled = true;
  render()
}
function render() {
  const v = view, who = v.people[v.person];
  $('name').textContent = who.name;
  const people = Object.entries(v.people).map(([k, p]) => [k, p.name]),
        moments = Object.entries(v.moments).map(([k, m]) => [k, m.label]);
  $('age').value = Array.isArray(v.selector.age) ? v.selector.age.join('–') : (v.selector.age ?? '');
  $('at').value = v.selector.at || '';
  options('person', people, v.person);
  options('subject', people, v.person);
  options('moment', moments, v.selector.moment || '', 'Unplaced');
  options('other', moments, $('other').value, 'Select a moment');
  options(
      'stage', who.targets.map(t => [JSON.stringify(t), String(t)]),
      v.selector.stage === undefined ? '' : JSON.stringify(v.selector.stage), 'Select a stage');
  options('source', Object.keys(v.sources).map(s => [s, s]), $('source').value);
  $('time').textContent = 'Chronological age ' + range(v.point.chronological) + ' · Physical baseline ' +
      range(v.point.physical) + (v.point.target !== null ? ' · Study ' + v.point.target : '') + ' · ' +
      v.point.basis + (v.point.ruleSource ? ' · ' + v.point.ruleSource : '') +
      (v.point.casting ? ' · Casting: ' + v.point.casting : '') +
      (who.privateCause ? ' ' + who.privateCause : '') + (who.anchorNote ? ' ' + who.anchorNote : '');
  $('description').replaceChildren();
  for (const r of v.lead) {
    const b =
        button(r.text + (r.timing === 'uncertain' ? ' [timing open]' : ''), () => focusClaim(r.id));
    b.className = 'phrase';
    $('description').append(b, ' ')
  }
  if (!v.lead.length) $('description').textContent = 'No established description for this selection.';
  $('coverage').textContent = Object.values(v.sources).reduce((a, b) => a + b, 0) +
      ' paragraphs in scope · ' + v.rows.length + ' details · ' + v.independent +
      ' distinct source clauses · ' + v.new.length + ' new since review.';
  $('paragraphEdit').value = v.rows.map(r => r.text).join('\n');
  $('questions').replaceChildren(...v.questions.map(q => node('li', q)));
  art($('portrait'), v.art.find(a => a.id === v.portrait), 'Depiction for this period');
  $('family').replaceChildren();
  for (const f of v.family)
    $('family').append(node(
        'p',
        f.name + ' · chronological ' + range(f.point.chronological) + ' · physical ' +
            range(f.point.physical) + ' · ' + (f.portrait || 'Portrait pending.') + ' ' + f.anchorNote));
  $('claims').replaceChildren();
  for (const r of v.rows) {
    const d = document.createElement('details');
    d.id = 'c-' + r.id;
    d.append(node(
        'summary',
        r.text + ' · ' + r.timing + (v.new.includes(r.id) ? ' · new or changed' : '') +
            (r.detail.staleAssociation ? ' · attribution needs review' : '')));
    const c = r.detail;
    d.append(node('p', [
      c.category, c.layer, c.perspective, c.observer, c.context, c.method, c.review, c.persistence,
      c.moment || 'unplaced'
    ].join(' · ')));
    if (r.citation) {
      const x = r.citation;
      d.append(node(
          'p',
          x.source + ' · chapter ' + x.chapter + ' ¶' + x.paragraph + ' · ' + x.start + '–' + x.end));
      const q = document.createElement('blockquote');
      const chars = Array.from(x.paragraphText);
      q.append(chars.slice(0, x.start).join(''), node('mark', x.wording), chars.slice(x.end).join(''));
      d.append(q)
    }
    if (r.decisions.length)
      d.append(node('p', 'Decisions: ' + r.decisions.map(x => x.date + ' ' + x.reason).join(' · ')));
    if (r.effects.length) d.append(node('p', 'Affected portrait attempts: ' + r.effects.join(', ')));
    if (r.alternatives.length)
      d.append(node(
          'p',
          'Competing accounts: ' +
              r.alternatives.map(id => v.rows.find(x => x.id === id)?.text || 'outside this selection')
                  .join(' ')));
    d.append(button('Select detail', () => {
      selected = r.id;
      $('feature').value = c.feature;
      $('value').value = c.value;
      $('status').textContent = 'Detail selected.'
    }));
    $('claims').append(d)
  }
  $('notes').replaceChildren(...v.notes.map(n => node('p', n.kind + ' · ' + n.text)));
  $('brief').value = v.brief?.text || '';
  $('previewText').textContent =
      (v.preview.description || 'No released description.') + ' · Transmission blocked.';
  const arts = v.art.map(a => [a.id, a.id + ' · ' + a.variant + ' · ' + a.kind]);
  options('parent', arts, $('parent').value, 'No parent');
  options(
      'features',
      v.rows
          .filter(
              r => r.detail.subject === v.person && r.detail.review === 'accepted' &&
                  r.timing === 'common')
          .map(r => [r.id, r.text]),
      '');
  $('attempts')
      .replaceChildren(...v.art.map(
          a => node(
              'p',
              a.id + ' · ' + a.status + ' · ' + (a.current ? 'current' : 'needs review') + ' · ' +
                  (a.approved ? 'approved depiction' : 'unapproved') + ' · ' +
                  (a.parent || 'first attempt') + ' · ' + a.brief + ' ' + a.reviewNotes.join(' '))));
  $('selectors').replaceChildren();
  for (const [i, l] of ['Reference', 'Previous', 'Candidate'].entries()) {
    const s = document.createElement('select');
    s.id = 'art' + i;
    s.add(option('', 'Choose an attempt'));
    for (const [k, t] of arts) s.add(option(k, t));
    s.onchange = gallery;
    const label = node('label', l);
    label.append(s);
    $('selectors').append(label)
  }
  gallery();
  $('log').replaceChildren(...v.dates.slice().reverse().map(e => {
    const li = node('li', e.date + ' · ' + e.action + ' · ' + e.reason + ' ');
    if (e.version < v.sequence)
      li.append(button('Restore this edition', () => preview({action: 'restore', version: e.version})));
    return li
  }));
}
function focusClaim(id) {
  const d = $('c-' + id);
  if (d) {
    d.open = true;
    d.scrollIntoView();
    selected = id;
    const c = view.rows.find(r => r.id === id).detail;
    $('feature').value = c.feature;
    $('value').value = c.value
  }
}
function gallery() {
  $('gallery').className =
      'gallery ' + ({'Face detail': 'detail', 'Silhouette': 'silhouette'}[$('crop').value] || '');
  $('gallery').replaceChildren();
  for (let i = 0; i < 3; i++) {
    const a = view.art.find(a => a.id === $('art' + i)?.value);
    if (a) {
      const f = document.createElement('figure');
      if ($('crop').value === 'Silhouette' && a.asset && !a.provenance?.transparent)
        f.append(node('p', 'No isolated silhouette supplied.'));
      else
        art(f, a, a.id + ' · ' + a.kind);
      $('gallery').append(f)
    }
  }
}
async function preview(q) {
  const req =
      {...context(), sequence: view.sequence, reason: $('reason').value.trim() || 'Preview only', ...q};
  const impact = await send('preview', req);
  queued = req;
  $('request').value = JSON.stringify(req, null, 2);
  $('impact').textContent =
      'Affected profiles: ' + impact.people.map(id => view.people[id]?.name || id).join(', ') +
      '\nPassages or details: ' + impact.claims.join(', ') +
      '\nLife stages: ' + impact.stages.map(x => x.join(' / ')).join(', ') +
      '\nScene uses: ' + impact.events.map(x => x.join(' / ')).join(', ') +
      '\nPortraits: ' + impact.portraits.join(', ') + '\nBriefs: ' + impact.briefs.length +
      ' · Production placements: ' + impact.placements.join(', ');
  if (impact.profiles)
    $('impact').textContent += '\n' +
        Object.entries(impact.profiles)
            .map(([id, p]) => view.people[id].name + ' → ' + p.after.join(' '))
            .join('\n');
  if (impact.revision)
    $('impact').textContent += '\nRevised brief: ' + impact.revision.brief +
        '\nUnassigned: ' + impact.revision.direction.unassigned.join('; ') +
        '\nReview: ' + impact.revision.conflicts.join('; ');
  if (impact.proposedEdits)
    $('impact').textContent +=
        '\nProposed edits: ' + impact.proposedEdits.map(e => e.text || '(remove phrase)').join(' · ');
  $('apply').disabled = false;
  $('history').scrollIntoView()
}
function requestAction() {
  const a = $('intention').value, f = $('feature').value, v = $('value').value;
  const q = {
    action: a,
    id: selected,
    feature: f,
    value: v,
    persistence: $('persistence').value,
    moment: $('moment').value || null
  };
  if (a === 'correct') q.fields = {feature: f, value: v, moment: q.moment, persistence: q.persistence};
  if (a === 'reassign') q.person = $('subject').value;
  if (a === 'merge duplicate') q.other = v;
  if (a === 'aliases' || a === 'lock features')
    q.values = v.split(',').map(x => x.trim()).filter(Boolean);
  if (a === 'register') {
    q.person = f;
    q.name = v
  }
  if (a === 'birth anchor') q.birth = v;
  if (a === 'age anchor') q.age = v.split('-').map(Number);
  if (a === 'age anchor' && q.age.length === 1) q.age.push(q.age[0]);
  if (a === 'event') {
    q.event = f;
    q.label = v
  }
  if (a === 'link identity') q.identity = v;
  if (a === 'release terms') {
    q.terms = v.split(',').map(x => x.trim());
    q.telling = +$('telling').value
  }
  if (a === 'stage') q.stage = /^\d+$/.test(v) ? +v : v;
  if (['approve art', 'reject art', 'withdraw art', 'rehearse acceptance'].includes(a)) {
    q.revision = $('parent').value;
    q.use = 'depiction'
  }
  return q
}
for (const a
         of ['accept', 'reject', 'defer', 'dispute', 'correct', 'reassign', 'split', 'merge duplicate',
             'manuscript note', 'author fact', 'screen proposal', 'release terms', 'aliases',
             'lock features', 'casting', 'link identity', 'register', 'promote', 'stage', 'event',
             'age anchor', 'birth anchor', 'approve art', 'withdraw art', 'reject art',
             'rehearse acceptance', 'undo'])
  $('intention').add(option(a, a));
function bind(id, fn) {
  $(id).onclick = () => guard(fn)
}
for (const id of ['moment', 'age', 'stage', 'at'])
  $(id).oninput = () => {
    for (const other of ['moment', 'age', 'stage', 'at'])
      if (id !== other) $(other).value = ''
  };
$('person').onchange = () => guard(async () => {
  $('stage').value = '';
  selected = null;
  await refresh()
});
$('layer').onchange = () => guard(refresh);
bind('resolve', refresh);
bind('opening', () => preview({action: 'opening'}));
bind('propose', () => preview(requestAction()));
bind('seen', () => preview({action: 'mark reviewed'}));
bind('editText', () => preview({action: 'edit paragraph', text: $('paragraphEdit').value}));
bind('saveBrief', () => preview({action: 'brief', text: $('brief').value}));
bind('attempt', () => preview({
                  action: 'attempt',
                  parent: $('parent').value || null,
                  brief: $('brief').value,
                  feedback: $('feedback').value,
                  treatment: $('treatment').value,
                  features: [...$('features').selectedOptions].map(o => o.value),
                  framing: $('framing').value,
                  wardrobe: $('wardrobe').value,
                  exclusions: $('exclusions').value
                }));
bind('recheck', () => preview(JSON.parse($('request').value)));
$('request').oninput = () => {
  $('apply').disabled = true;
  queued = null
};
bind('apply', async () => {
  if (!queued || !$('reason').value.trim()) throw Error('Enter a reason before applying.');
  await send('apply', {...queued, reason: $('reason').value});
  await refresh();
  $('impact').textContent = '';
  $('status').textContent = 'Change recorded.'
});
bind('compare', async () => {
  const d = await send('compare', {...context(), other: {moment: $('other').value}});
  $('changes').textContent = 'Earlier physical baseline ' + range(d.first.physical) +
      ' · Compared baseline ' + range(d.second.physical) +
      ' · Added: ' + d.added.map(r => r.text + ' (' + r.detail.moment + ')').join(' ') +
      ' · Removed: ' + d.removed.map(r => r.text).join(' ') + ' · Common details ' + d.common.length +
      ' · Timing unresolved ' + d.uncertain.length
});
bind('read', async () => {
  manual = {source: $('source').value, chapter: +$('ch').value, paragraph: +$('para').value};
  $('passage').value = await send('paragraph', manual)
});
bind('highlight', () => {
  const t = $('passage');
  if (!manual || t.selectionStart === t.selectionEnd) throw Error('Select the exact wording.');
  return preview({
    ...requestAction(),
    action: 'highlight',
    ...manual,
    start: Array.from(t.value.slice(0, t.selectionStart)).length,
    end: Array.from(t.value.slice(0, t.selectionEnd)).length,
    wording: t.value.slice(t.selectionStart, t.selectionEnd)
  })
});
$('crop').onchange = gallery;
guard(refresh);
setInterval(async () => {
  if (!dead) try {
      await send('authority')
    } catch {
      lock()
    }
}, 30000);
window.addEventListener('pageshow', e => {
  if (e.persisted) location.reload()
});
