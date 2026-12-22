'use strict';
const D = window.production, $ = id => document.getElementById(id), left = $('left'), right = $('right');
const prefs = 'production-rehearsal-' + D.hero.revision,
      saved = () => JSON.parse(localStorage.getItem(prefs) || '[]');
let pick = {cut: 'A', take: 'usable', route: 'boundaries', ...D.decisions}, frame = 0, playing = false,
    epoch = 0, first = 0, animation = 0, limit = 0;
let segment = null, token = null;
const names = {
  usable: 'Usable proxy',
  exposure: 'Brief face exposure',
  timing: 'Timing fault'
};
const rate = D.hero.fps[0] / D.hero.fps[1], el = (tag, text) => {
  const n = document.createElement(tag);
  if (text !== undefined) n.textContent = text;
  return n;
};
function text(id, s) {
  $(id).textContent = s;
}
function opt(select, value, label = value) {
  select.add(new Option(label, value));
}
function button(label, fn) {
  const b = el('button', label);
  b.onclick = fn;
  return b;
}
function table(id, cols, rows) {
  const wrap = el('div'), t = el('table'), tr = el('tr');
  wrap.className = 'tableWrap';
  cols.forEach(c => tr.append(el('th', c)));
  t.append(tr);
  for (const row of rows) {
    const r = el('tr');
    row.forEach(x => r.append(el('td', x ?? 'Unknown')));
    t.append(r);
  }
  wrap.append(t);
  $(id).replaceChildren(wrap);
}
function tc(f) {
  return [
    Math.floor(f / (rate * 3600)), Math.floor(f / rate / 60) % 60, Math.floor(f / rate) % 60,
    Math.floor(f % rate)
  ].map(n => String(n).padStart(2, '0'))
      .join(':');
}
function mode() {
  return $('mode').value;
}
function pause() {
  playing = false;
  cancelAnimationFrame(animation);
  left.pause();
  right.pause();
  text('play', 'Play');
}
function compareSetup(at) {
  pause();
  segment = null;
  const m = mode(), cmp = D.comparison, departure = m === 'depart' || m === 'hold';
  let files, labels;
  if (departure) {
    files = ['departure-B', m === 'hold' ? 'departure-hold' : 'departure-B-short'];
    labels = ['Ending B · 7 s', m === 'hold' ? 'Still extension · local study' : 'B-short · 5 s'];
    limit = cmp.longEnd - cmp.commonStart;
  } else if (m === 'looks') {
    files = ['painted', 'dark'];
    labels = ['Painted Film · local render', 'Dark Seinen · same camera'];
    limit = D.checks.studyRange[1] - D.checks.studyRange[0];
  } else {
    files = ['board', pick.take];
    labels = [pick.cut + ' · directed board', names[pick.take] + ' · simulated'];
    limit = D.hero.requested;
  }
  const setMedia = (v, file) => {
    v.src = 'media/' + file + '.mp4';
    v.onloadedmetadata = () => draw(true);
  };
  setMedia(left, files[0]);
  setMedia(right, files[1]);
  text('leftName', labels[0]);
  text('rightName', labels[1]);
  text(
      'sceneName',
      departure         ? 'Departure at the break' :
          m === 'looks' ? 'Look comparison' :
                          'Recognition on the water');
  $('scrub').max = limit - 1;
  $('audition').hidden = !departure;
  frame = Math.min(
      limit - 1,
      Math.max(
          0,
          at ??
              (m === 'take'      ? D.hero.clueLocal :
                   m === 'looks' ? Math.floor(limit / 2) :
                                   0)));
  draw(true);
}
function sync(v, t, go, force) {
  if (v.readyState >= 1 && (force || Math.abs(v.currentTime - t) > (go ? .10 : .01)))
    v.currentTime = Math.max(0, t);
  if (go && v.paused) v.play().catch(() => {});
  if (!go && !v.paused) v.pause();
}
function draw(force) {
  const m = mode(), dep = m === 'depart' || m === 'hold',
        short = D.comparison.shortEnd - D.comparison.commonStart,
        abs = dep   ? D.comparison.commonStart + frame :
      m === 'looks' ? D.cuts.A.episode.crossing + D.checks.studyRange[0] + frame :
                      D.hero.retained[0] - D.hero.handles[0] + frame;
  const gap = m === 'depart' && frame >= short, extra = m === 'depart' && frame >= short;
  $('gap').hidden = !gap;
  $('leftTime').parentElement.parentElement.classList.toggle('extra', extra);
  $('rightTime').classList.toggle('extra', extra);
  left.muted = !$('sound').checked || (dep && $('audition').value === 'right');
  right.muted = !dep || !$('sound').checked || $('audition').value !== 'right' || gap;
  sync(left, frame / rate, playing, force);
  sync(right, (gap ? short - 1 : frame) / rate, playing && !gap, force);
  text('leftTime', tc(abs));
  text('rightTime', gap ? 'Break · comparison hold' : tc(abs));
  text('timecode', tc(frame));
  $('scrub').value = frame;
  text(
      'position',
      dep ?
          (extra ? 'B-only departure frames [' + D.comparison.shortEnd + ', ' + D.comparison.longEnd + ').' :
                   'Matched departure · original travel speed.') :
          'Edit ' + abs + '   /   crossing ' + (abs - D.cuts.A.episode.crossing) + '   /   shot-local ' +
              (abs - (D.hero.retained[0] - D.hero.handles[0])));
  const rec = D.receipts.find(r => r.modelEvidence.take === pick.take), pr = rec.modelEvidence.probes;
  text(
      'takeText',
      pick.take === 'usable' ? 'All ' + rec.modelEvidence.framesInspected +
              ' local fixture frames checked. Six seconds were retained under simulated review.' :
                               pr.length + ' failing frames, beginning at take frame ' + pr[0].frame + '. ' +
              (pick.take === 'timing' ? 'The action returns to the wrong pose twelve frames earlier.' :
                                        'The opening of the hood reveals the face.'));
  document.querySelectorAll('#takeButtons button')
      .forEach(b => b.setAttribute('aria-pressed', String(b.dataset.take === pick.take)));
}
function seek(f) {
  frame = Math.max(0, Math.min(limit - 1, Math.round(f)));
  first = frame;
  epoch = performance.now();
  draw(true);
}
function toggle() {
  if (playing) {
    pause();
    return;
  }
  playing = true;
  first = frame;
  epoch = performance.now();
  text('play', 'Pause');
  draw(true);
  function tick(now) {
    if (!playing) return;
    frame = first + Math.max(0, Math.floor((now - epoch) * rate / 1000));
    const lo = segment?.[0] ?? 0, hi = segment?.[1] ?? limit;
    if (frame >= hi) {
      frame = lo;
      first = lo;
      epoch = now;
      draw(true);
    } else
      draw(false);
    animation = requestAnimationFrame(tick);
  }
  animation = requestAnimationFrame(tick);
}
async function operation(obj) {
  if (location.protocol !== 'http:') return null;
  if (!token) token = (await (await fetch('/session')).json()).token;
  const r = await fetch('/operation', {
    method: 'POST',
    headers: {'Content-Type': 'application/json', 'X-Desk-Token': token},
    body: JSON.stringify(obj)
  });
  const data = await r.json();
  if (!r.ok || !data.ok) throw Error(data.message || 'Local operation refused');
  return data.result;
}
function tab(id) {
  pause();
  document.querySelectorAll('.tab').forEach(s => s.hidden = s.id !== id);
  document.querySelectorAll('[data-tab]')
      .forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === id)));
}
document.querySelectorAll('[data-tab]').forEach(b => b.onclick = () => tab(b.dataset.tab));
function setPick(field, value) {
  pick[field] = value;
  apply();
}
function apply() {
  $('cut').value = pick.cut;
  $('route').value = pick.route;
  compareSetup();
  showPackage();
}
for (const [id, n] of Object.entries(names)) {
  const b = button(n, () => {
    pick.take = id;
    $('mode').value = 'take';
    compareSetup();
  });
  b.dataset.take = id;
  $('takeButtons').append(b);
}
$('cut').onchange = () => setPick('cut', $('cut').value);
$('mode').onchange = () => compareSetup();
$('compareDeparture').onclick = () => {
  tab('screen');
  $('mode').value = 'depart';
  compareSetup(0);
  toggle();
};
$('play').onclick = toggle;
$('back').onclick = () => {
  pause();
  seek(frame - 1)
};
$('next').onclick = () => {
  pause();
  seek(frame + 1)
};
$('scrub').oninput = () => {
  pause();
  seek(Number($('scrub').value));
};
$('sound').onchange = $('audition').onchange = () => draw(true);
$('clue').onclick = () => {
  $('mode').value = 'take';
  compareSetup(D.hero.clueLocal);
};
$('fault').onclick = () => {
  const bad = D.receipts.find(r => r.modelEvidence.take === pick.take).modelEvidence.probes;
  if (bad.length) {
    $('mode').value = 'take';
    compareSetup(bad[0].frame);
  } else
    text('notice', 'The usable local fixture has no model finding.');
};
$('join').onclick = () => {
  $('mode').value = 'take';
  compareSetup(Math.max(0, D.hero.handles[0] - 6));
  segment = [Math.max(0, D.hero.handles[0] - 6), D.hero.handles[0] + D.hero.desired + 6];
  toggle();
};
$('save').onclick = async () => {
  try {
    const log = saved();
    const fields = Object.keys(pick).filter(k => ['cut', 'take', 'route'].includes(k));
    for (const field of fields) await operation({action: 'decision', field, choice: pick[field]});
    log.push({...pick});
    localStorage.setItem(prefs, JSON.stringify(log));
    text('notice', 'Editorial selection saved for this rehearsal.');
  } catch (e) {
    text('notice', e.message)
  }
};
$('reopen').onclick = () => {
  pick = {...pick, ...(saved().at(-1) || D.decisions)};
  apply();
  text('notice', 'Reopened the saved editorial selection.');
};
$('undo').onclick = async () => {
  try {
    const log = saved();
    if (log.length) log.pop();
    const previous = log.at(-1) || {cut: 'A', take: 'usable', route: 'boundaries'};
    for (const field of ['cut', 'take', 'route'])
      await operation({action: 'decision', field, choice: previous[field]});
    localStorage.setItem(prefs, JSON.stringify(log));
    pick = {...previous};
    apply();
    text('notice', 'Previous selection restored.');
  } catch (e) {
    text('notice', e.message)
  }
};
$('accept').onclick = async () => {
  try {
    if (!$('attested').checked || pick.take !== 'usable')
      throw Error('Review every frame and resolve known findings first.');
    const res = await operation({
      action: 'decision',
      field: 'review',
      choice: 'simulated acceptance',
      take: pick.take,
      attested: true
    });
    text(
        'notice',
        res ? 'Simulated acceptance appended to the journal.' :
              'Open the local server to journal the review.');
  } catch (e) {
    text('notice', e.message);
  }
};
const routeNames = {
  boundaries: 'Anime Studio · matched boundaries',
  'new-angle': 'Anime Studio · ordered references',
  text: 'Anime Studio · text only',
  mystery: 'Anime Studio · Mystery palette',
  seinen: 'Anime Studio · Seinen drawing',
  manual: 'Website · manual handoff',
  kling: 'CLI · Kling v3.0'
};
for (const [id, n] of Object.entries(routeNames)) opt($('route'), id, n);
function showPackage() {
  const p = D.plans[pick.route];
  if (!p) return;
  text(
      'release',
      p.eligible ? 'Simulated destination permissions checked · ' + p.outgoing.vendor + ' / ' +
              p.outgoing.route + ' / ' + p.outgoing.model :
                   'Blocked · review changed inputs');
  $('prompt').value = p.wording;
  const thumbs = $('thumbs');
  thumbs.replaceChildren();
  let i = 0;
  for (const name of p.outgoing.references) {
    const key = p.settings.strategy === 'references' ? p.settings.refs[i++].asset : name.replace('.png', '');
    const fig = el('figure'), im = el('img');
    im.alt = key + ' · rehearsal input';
    im.src = 'media/' + key + '.png';
    fig.append(im, el('figcaption', key));
    thumbs.append(fig);
  }
  const h = D.hero;
  text(
      'jobNumbers',
      'Desired ' + h.desired / rate + ' s · request ' + h.requested / rate +
          ' s · proxy delivered 8 s · retained 6 s. Handles ' + h.handles.join(' / ') +
          ' frames. Source revision ' + h.revision.slice(0, 12) + '.');
  table(
      'files', ['Filename', 'Role'],
      p.files.map(
          f =>
              [f,
               f.endsWith('png')     ? 'Cleared fixture image' :
                   f.endsWith('txt') ? 'Independently approved wording' :
                                       'Route controls']));
  text('payload', JSON.stringify({settings: p.outgoing, digests: p.hashes}, null, 2));
}
$('route').onchange = () => {
  pick.route = $('route').value;
  showPackage();
};
$('build').onclick = async () => {
  try {
    const result = await operation({
      action: 'package',
      template: pick.route,
      text: $('prompt').value,
      release: $('releaseWords').checked
    });
    text(
        'pkgNotice',
        result ? 'Private rehearsal package saved in ' + result :
                 'Use the local server or package command to save edited wording.');
  } catch (e) {
    text('pkgNotice', e.message);
  }
};
for (const k of ['cast', 'location', 'prop']) {
  const a = D.assets[k], c = el('article'), im = el('img');
  im.src = 'media/' + k + '.png';
  im.alt = a.subject;
  c.append(
      im, el('h3', a.subject), el('p', a.model + ' · ' + a.view),
      el('small', a.revision + ' · simulated permission'));
  $('designs').append(c);
}
function style() {
  const p = D.plans[$('styleStudy').value];
  text(
      'styleText',
      'Built-in ' + p.settings.style + ' · palette ' + (p.settings.palette ?? 'none') + ' · ' +
          p.settings.light + '. Same duration, boundary frames and camera. Provider result unassessed.');
}
$('styleStudy').onchange = style;
style();
text(
    'lookEvidence',
    '013 measured local cloth separation ' + D.checks.painted.separation.toFixed(3) + ' and ' +
        D.checks.dark.separation.toFixed(3) + ' at the same recognition pose.');
text(
    'capabilities',
    'Cast, Locations and Props accept up to five role-bound references. 16:9 sheets default to 2K; 1K and 4K are alternatives. Video uses built-in styles and either ordered images or start/optional end. Anime Studio: 3–45 whole seconds · 480p draft or 1080p · 1–4 takes · 8/12/16/24 drawings per second. Fixed shot ranges require auto tempo. Finalization by draft ID requires an independent quote; local study only.');
const shares = {
  motion: 40,
  reuse: 20,
  hold: 10,
  titles: 5,
  local: 10,
  unplanned: 15
};
for (const [k, value] of Object.entries(shares)) {
  const lab = el('label', k + ' % '), n = el('input');
  n.type = 'number';
  n.min = 0;
  n.max = 100;
  n.value = value;
  n.oninput = () => {
    shares[k] = Number(n.value);
    budget();
  };
  lab.append(n);
  $('mix').append(lab);
}
const overrides = {};
for (const s of D.cuts.A.shots.filter(s => s.source !== null)) {
  const lab = el('label', s.id + ' · ' + s.title + ' '), n = el('input');
  n.type = 'number';
  n.min = 0;
  n.max = 4;
  n.value = s.key === 'cross-03' ? 3 : 0;
  n.oninput = () => {
    overrides[s.id] = Number(n.value);
    budget();
  };
  overrides[s.id] = Number(n.value);
  lab.append(n);
  $('assumptions').append(lab);
}
function budget() {
  const mode = $('billing').value, c = (D.historicalCases || D.cases)[mode],
        label = v => v == null ? 'Unpriced / blocked' : v + ' credits';
  table(
      'caseTable',
      ['Eight-second planning scenario', 'Designs', 'Local composite', 'Video', 'Conditional total'], [
        ['Existing cleared art', '0', '0', label(c.motion), label(c.existing)],
        ['Three new 2K sheets', label(c.newDesigns), '0', label(c.motion), label(c.commission)]
      ]);
  text(
      'rateNote',
      (D.hist ? 'Historical no-media plugin estimates. ' : 'Fictional planning rates. ') +
          'Exact media, sound, duration and extra takes require a new quote. A draft upgrade is separate.');
  table(
      'cutCosts',
      ['Cut', 'Programme', 'Departure', 'Prior simulated charges', 'Additional local use', 'Pending'],
      Object.entries(D.cuts)
          .map(
              ([k, e]) =>
                  [k, e.frames / rate + ' s', (e.departure[1] - e.departure[0]) / rate + ' s',
                   label(e.sharedCost), label(e.incremental), e.unpriced + ' provisional placements'])
          .concat([[
            'Union', D.union.placements + ' uses', D.planningSetups + ' setups',
            label(D.union.historicalCharge), '0 credits', 'Full production total unknown'
          ]]));
  text(
      'retries',
      'Three attempts with three new 2K sheets: ' + label(D.three[mode].commission) +
          '. The two local boundary composites add zero provider credits. Seedance Flash is a rapid motion study and Seedance 2.6 a detail study. Compatibility with the reference plan is unverified.');
  table(
      'placements', ['Cut / shot', 'Edit frames', 'Classification', 'Basis', 'Shared asset'],
      Object.entries(D.cuts).flatMap(
          ([cut, e]) => e.shots.map(
              s => [cut + ' / ' + s.id, s.start + '–' + s.end, s.classification, s.reason, s.asset])));
  const t = Number($('tries').value), reserve = Number($('reserve').value), total = Number($('canvas').value),
        available = Number($('available').value), free = Math.max(0, available - reserve),
        attempts = Math.floor(free / 20);
  if (!Number.isFinite(available) || available < 0 || !Number.isFinite(reserve) || reserve < 0 ||
      Object.values(shares).some(v => !Number.isFinite(v) || v < 0) ||
      Object.values(shares).reduce((a, b) => a + b, 0) !== 100) {
    text('forecast', 'Enter a nonnegative reserve and shares totalling 100%.');
    return;
  }
  const jobs = Math.ceil(total * shares.motion / 100 / 6);
  text(
      'forecast',
      'Fictional 20-credit attempts · ' + free + ' credits after reserve · ' + attempts + ' attempts fit · ' +
          Math.floor(attempts / t) + ' finished shots at ' + t + ' attempts each. ' + total +
          ' s plan: ' + jobs + ' new motion shots, maximum ' + jobs * t * 20 + ' credits; ' +
          Math.max(0, jobs - Math.floor(attempts / t)) + ' new shots uncovered. ' +
          (total * shares.unplanned / 100) + ' seconds remain unplanned.');
  text(
      'capacity',
      Math.floor(attempts / t) * 6 +
          ' usable seconds at six per accepted shot. One, two or four tries allow ' +
          [1, 2, 4].map(n => Math.floor(attempts / n)).join(' / ') +
          ' finished shots respectively. An eight-second quote supplies no five- or seven-second price.');
  let remain = free, cost = 0, miss = [];
  for (const [id, n] of Object.entries(overrides)) {
    if (!Number.isInteger(n) || n < 0 || n > 4) {
      text('shotRisk', 'Use zero to four attempts per shot.');
      return;
    }
    cost += n * 20;
    if (n * 20 > remain)
      miss.push(id);
    else
      remain -= n * 20;
  }
  text(
      'shotRisk',
      'Separate motion assumptions · ' + cost + ' credits maximum. ' +
          (miss.length ? 'Uncovered: ' + miss.join(', ') : 'All priced assumptions fit.') +
          ' Provisional designs still need decisions.');
}
for (const id of ['tries', 'reserve', 'available', 'billing', 'canvas']) $(id).oninput = budget;
if (D.hist) {
  const h = D.hist;
  const detail = $('history');
  detail.append(
      el('p',
         h.asOf + ' · historical observation: ' + h.observedBalance + ' balance; ' + h.reportedAllowance +
             ' plan allowance. The balance already includes posted charges. Live spend is zero.'),
      el('p',
         'Historical coverage until ' + h.unlimitedUntil +
             '. No direct Kling entry. Separate shared counters: ' +
             h.sharedCounters
                 .map(
                     c => c.group + ' × ' + c.uses +
                         (c.maxSeconds ? ' up to ' + c.maxSeconds + ' s' : ' at ' + c.resolution.join('/')))
                 .join(' · ') +
             '. Auto aliases Seedance 2.6.'));
  const box = el('div');
  box.id = 'rateRows';
  detail.append(box);
  table(
      'rateRows', ['Plugin model', 'Resolution', 'Seconds', 'Paid', 'Unlimited estimate'],
      h.rates.map(
          r =>
              [r.model, r.resolution, r.seconds ?? 'still', r.credits_exact,
               r.unlimited_exact ?? 'Unsupported / unavailable']));
} else
  text('history', 'No private historical snapshot attached. All visible rehearsal rates are fictional.');
text(
    'ledgerSummary',
    'Gross ' + D.account.gross + ' · refunds ' + D.account.refunds + ' · available ' + D.account.available +
        ' simulated plan credits. Hands-on ' + D.operatorMinutes + ' min; provider wait ' + D.waitMinutes +
        ' min. Cash: ' + JSON.stringify(D.cash.cash) + '.');
text(
    'valuation',
    'Subscription cash ' + JSON.stringify(D.cash.subscription) + ' · Optional fee allocation ' +
        (D.cash.allocatedOnly ? JSON.stringify(D.cash.allocatedOnly) : 'unset') + ' · CAD equivalent ' +
        (D.cash.convertedCAD ?? 'unconverted') + '. Simulated commitments ' +
        Object.keys(D.pending.held).length + ' · unresolved ' + Object.keys(D.pending.unresolved).length +
        '.');
text(
    'jobMetrics',
    D.metrics.jobs + ' attempts · ' + D.metrics.submittedSeconds + ' seconds submitted · ' +
        D.metrics.deliveredSeconds + ' delivered · ' + D.metrics.discardedSeconds +
        ' discarded · first pass ' + D.metrics.firstPass + '. Across three edits ' + D.metrics.timelineUses +
        ' timeline seconds use ' + D.metrics.uniqueSeconds +
        ' distinct seconds. If only four survive anywhere, the original 60-credit rehearsal costs 15 per second.');
text(
    'comparisonResult',
    'For the equivalent fictional settings-only comparison, the lowest recorded channel was ' +
        D.comparators.comparison.least.join(', ') + ' at ' + D.comparators.comparison.price +
        ' plan credits. All three observations are historical; reference-bearing prices are unknown.');
table(
    'journalRows', ['Event', 'Kind', 'Unit', 'Amount', 'Job'],
    D.journal.map(e => [e.id, e.kind, e.unit, e.amount ?? e.price ?? '—', e.job ?? '—']));
table(
    'vendorCosts', ['Channel', 'Equivalent simulated quote'],
    D.comparators.rows.map(q => [q.route, q.price + ' plan credits'])
        .concat(D.comparators.alternates.map(x => [x, 'Unknown'])));
table(
    'importedComparisons', ['Imported request', 'Model', 'Current settings-only assessment'],
    D.importedComparisons.map(
        q => [q.label, q.model, q.least ? q.least.join(', ') + ' · ' + q.price + ' credits' : q.reason]));
$('importQuote').onclick = async () => {
  try {
    const q = JSON.parse($('quoteJSON').value);
    const r = await operation({action: 'quote', ...q});
    text(
        'exchangeMessage',
        r ? 'Quote evidence imported. Reload this page to refresh the journal.' :
            'Use the local server or import-quote command.');
  } catch (e) {
    text('exchangeMessage', 'Invalid or unmatched simulation exchange.');
  }
};
text(
    'openingBudget',
    D.metrics.net + ' simulated credits · ' + D.metrics.uniqueSeconds + ' unique seconds retained');
text('gross', D.metrics.net);
text('retained', D.metrics.uniqueSeconds + ' s');
text('unitCost', D.metrics.perUniqueSecond);
text(
    'reviewState',
    'Two rejected attempts and one usable take. Reusing those six seconds in three cuts adds no charge.');
if (D.reviewsNeeded.length)
  text(
      'reviewState',
      'Design revision changed. Review dependent keyframes and existing takes. Posted costs are retained.');
text(
    'ground',
    'Returned media was independently decoded. Synthetic mask and motion checks apply only to these known local renders. Inspect every sensitive frame, the adjacent joins, reflection, colour, sound and final pose before accepting any future generated film.');
window.addEventListener('keydown', e => {
  if (/INPUT|SELECT|TEXTAREA|BUTTON/.test(e.target.tagName)) return;
  if (e.code === 'Space') {
    e.preventDefault();
    toggle()
  }
  if (e.key === 'ArrowRight') $('next').click();
  if (e.key === 'ArrowLeft') $('back').click();
});
budget();
apply();
document.body.dataset.ready = 'true';
window.productionState = () => ({
  pick,
  frame,
  playing,
  limit,
  mode: mode(),
  gap: !$('gap').hidden,
  extra: $('leftTime').parentElement.parentElement.classList.contains('extra'),
  left: left.currentTime,
  right: right.currentTime
});
