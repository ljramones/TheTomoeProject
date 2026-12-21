'use strict';
(async function() {
  const $ = id => document.getElementById(id), txt = (id, s) => $(id).textContent = s;
  function make(tag, text, parent) {
    const node = document.createElement(tag);
    node.textContent = text;
    if (parent) parent.append(node);
    return node
  }
  const bytes = Uint8Array.from(atob(window.frameArchive), c => c.charCodeAt(0));
  const data =
      await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).json();
  window.frameArchive = null;
  const store = 'tomoe.direction.v1.' + location.pathname + data.edition, cuts = data.cuts,
        fps = data.frameRate[0] / data.frameRate[1], aspect = data.frameAspect[0] / data.frameAspect[1];
  for (const id of ['left', 'right']) {
    const canvas = $(id);
    canvas.height = Math.round(canvas.width / aspect);
    canvas.style.aspectRatio = String(aspect)
  }
  const profiles = {
    'Painted Film':
        ['Warm broken-brown contour, gouache distance', 'Moonlit red separates from the river', 'fine'],
    'Dark Seinen':
        ['Restrained broken ink, cooler values', 'Shadow groups can absorb the red fold', 'broken'],
    'Midnight Sakuga': ['Brief motion accent', 'Requires a bounded accent and recovery', 'fine'],
    'Wet Ink': ['Localised ink diffusion', 'Only a permitted shape may dissolve', 'fine'],
    'Ember Spirit': ['Limited spectral treatment', 'Requires a permitted supernatural reveal', 'fine'],
    'Salt Woodcut': ['Graphic insert with a clear return', 'May interrupt continuous geography', 'bold']
  };
  const initial = {
    cut: 'A',
    frame: cuts.A.clue,
    mode: 'Safe',
    locked: false,
    cardFields: {},
    left: 'orbit',
    right: 'camera',
    compare: false,
    guides: true,
    orbit: [.66, .47, 7.2],
    looks: {},
    aim: 'clue',
    notes: {},
    card: null,
    overrides: {},
    season: {verticalFov: 43},
    revision: 0
  };
  let revisions = [];
  try {
    const saved = JSON.parse(localStorage.getItem(store) || '[]');
    if (Array.isArray(saved)) revisions = saved;
  } catch { /* The offline room still opens if browser storage is unavailable. */
  }
  let s = structuredClone(revisions.at(-1)?.state || initial), undo = [], timer = 0;
  let tab = 'continuity', lastViews, drag = null;
  const cut = () => cuts[s.cut], shot = () => cut().shots.find(q => q.start <= s.frame && s.frame < q.end),
        fr = () => cut().frames[s.frame];
  const time = f => [Math.floor(f / fps / 60), Math.floor(f / fps) % 60,
                     Math.floor(f - Math.ceil(Math.floor(f / fps) * fps))]
                        .map(x => String(x).padStart(2, '0'))
                        .join(':');
  function snapshot() {
    undo.push(structuredClone(s));
    if (undo.length > 50) undo.shift()
  }
  function change(fn) {
    snapshot();
    fn();
    draw()
  }
  function orbitCam() {
    const [angle, pitch, dist] = s.orbit, aim = [fr().deck[0] * .4, 1.05, 1.4];
    return [
      ...Raster.add(
          aim,
          [
            Math.sin(angle) * Math.cos(pitch) * dist, Math.sin(pitch) * dist,
            Math.cos(angle) * Math.cos(pitch) * dist
          ]),
      ...aim, s.season.verticalFov, aspect
    ]
  }
  const camera = (frame = fr()) => frame.cameras[s.mode] || frame.cameras.Safe;
  function layer(level) {
    return level === 'series' ? 'series' :
        level === 'sequence'  ? 'sequence:' + s.cut :
        level === 'scene'     ? 'scene:' + s.cut + ':crossing' :
                                'shot:' + s.cut + '-' + shot().id
  }
  function look() {
    const result = {treatment: 'Painted Film', ink: 'fine'}, chain = ['series', 'sequence', 'scene', 'shot'];
    for (const l of chain) {
      const v = s.looks[layer(l)];
      if (v && s.frame >= v.start && s.frame < v.end) Object.assign(result, v.changes)
    }
    return result
  }
  function actualLook() {
    const name = look().treatment;
    return name === 'Dark Seinen' ? name : 'Painted Film'
  }
  function selectTab(id) {
    tab = id;
    document.querySelectorAll('.tab').forEach(el => el.hidden = el.id !== tab);
    document.querySelectorAll('[data-tab]').forEach(b => b.classList.toggle('active', b.dataset.tab === id));
    panels()
  }
  function fact(list, key, value) {
    make('dt', key, list);
    make('dd', value, list)
  }
  const coords = v => v.map(n => n.toFixed(2)).join(', ');
  function recommend(c, q) {
    const current = look().treatment;
    const conflict = c.designs.some(d => d.appearance === 'Madder red wool') &&
        c.designs.some(d => d.appearance === 'Hooded silhouette');
    if (s.aim === 'unknown' || !c.period || !q.viewpoint || !conflict) return [];
    const prior = c.shots[Math.max(0, c.shots.indexOf(q) - 1)];
    const priorLook = s.looks['shot:' + s.cut + '-' + prior.id]?.changes.treatment ||
        s.looks.series?.changes.treatment || 'Painted Film';
    const options = [], add = (choice, reason) => options.push({choice, reason});
    if (s.aim === 'quiet' && current === priorLook)
      add('Retain current look', 'maintains the preceding shot’s values');
    if (s.aim === 'clue' && q.attention.includes('Cloth') && !c.styleMetrics['Painted Film'].review)
      add('Painted Film', 'best measured separation at the moving clue');
    else
      add('Painted Film', 'moonlit period palette suits the restrained performance');
    if (s.aim === 'clue')
      add('Dark Seinen',
          c.styleMetrics['Dark Seinen'].review ? 'cooler grouping; clue requires review' :
                                                 'cool shadows retain measured separation');
    if (!options.some(x => x.choice === 'Retain current look'))
      add('Retain current look', 'keeps the current staging and design locks');
    return options.slice(0, 3);
  }
  function panels() {
    const c = cut(), q = shot(), f = fr(), obs = f.observations[s.mode] || f.observations.Safe;
    $('mark').value = ['Side mark', 'Far mark'].includes(s.mode) ? s.mode : 'Safe';
    $('mark').disabled = s.locked;
    $('mode').disabled = s.locked;
    $('testMove').disabled = s.locked;
    $('lock').checked = s.locked;
    $('mode').value = s.mode;
    $('aim').value = s.aim;
    const findings = c.findings.filter(v => v.mode === s.mode), box = $('warnings');
    box.replaceChildren();
    if (!findings.length)
      make(
          'p',
          s.mode === 'Neutral reset' ? 'Neutral reset · travel is on-axis before the next cut.' :
                                       'No sampled violations in this setup.',
          box)
          .className = 'pass';
    for (const finding of findings) {
      const b = make(
          'button', finding.category + ' · ' + finding.rule + '   ' + finding.start + '–' + (finding.end - 1),
          box);
      b.className = 'finding';
      b.title = finding.evidence + ' ' + finding.correction;
      b.onclick = () => {
        s.frame = finding.start;
        draw()
      };
      if (finding.start <= s.frame && s.frame < finding.end)
        make('p', finding.evidence + ' ' + finding.correction, box);
    }
    txt('coverage',
        c.coverage.frames + ' frames, ' + c.coverage.cutBoundaries +
            ' cut boundaries, 5 target samples. Ray endpoints use a 0.002 segment tolerance; contact tolerance 0.025 m. Unassessed: ' +
            c.coverage.unassessed.join(', ') + '. Visibility establishes possibility only.');
    $('overrideBox').hidden = !findings.some(v => v.category === 'Editorial');
    const facts = $('facts');
    facts.replaceChildren();
    txt('shotTitle', q.title);
    fact(facts, 'Purpose', q.objective);
    fact(facts, 'Interval', q.start + ' ≤ frame < ' + q.end);
    fact(facts, 'Viewpoint', q.viewpoint);
    fact(facts, 'Audience', 'Fold ' + obs[0] + '/5 · face ' + obs[1] + '/5 · ' + obs[4] + ' face pixels');
    fact(facts, 'Nia', 'Fold ' + obs[2] + '/5 · face ' + obs[3] + '/5');
    fact(facts, 'Deck foot · local', coords(s.mode === 'Foot slide' ? f.lockedLocal : f.localFoot) + ' m');
    fact(facts, 'Deck foot · world', coords(s.mode === 'Foot slide' ? f.lockedWorld : f.anchors[0]) + ' m');
    const lens = Raster.lens(camera()), origin = camera().slice(3, 6), p = lens.project(origin),
          east = lens.project(Raster.add(origin, [.2, 0, 0]));
    fact(
        facts, 'Projected travel',
        Math.abs(east[0] - p[0]) < .001 ? 'Neutral' :
            east[0] > p[0]              ? 'Screen right →' :
                                          '← Screen left');
    fact(
        facts, 'Hem',
        s.mode === 'Dry boarding' ? 'Staged dry' :
            s.mode === 'Unsupported dry cut' && s.frame >= c.shots[3].start ?
                                    'Marked dry · expected ' + f.hem :
            s.mode === 'Water contact' || s.mode === 'Unsupported dry cut' ? f.hem :
                                                                             'Unknown');
    const motion = f.motion?.[s.mode] || f.motion?.Safe;
    fact(
        facts, 'Mark travel',
        motion ? motion[0].toFixed(2) + ' px fixed camera / ' + motion[1].toFixed(2) + ' px with move' :
                 'Cut boundary');
    fact(facts, 'Sound', q.sound);
    if (s.overrides[s.mode]) fact(facts, 'Editorial decision', s.overrides[s.mode]);
    const rec = $('recommend');
    rec.replaceChildren();
    const m = c.styleMetrics['Dark Seinen'], current = look().treatment;
    // A continuous period night scene with a permitted red clue and fixed costume rules.
    const options = recommend(c, q);
    if (!options.length)
      make('p', 'Abstain · choose a dramatic aim and verify the period, viewpoint and design releases.', rec);
    else {
      for (const {choice, reason} of options) {
        const val = choice.startsWith('Retain') ? current : choice,
              b = make('button', choice + ' · ' + reason, rec);
        b.onclick = () => {
          $('treatment').value = val;
          $('ink').value = profiles[val][2]
        };
      }
      make(
          'p',
          s.aim === 'quiet' ?
              'A quiet performance on the same moonlit landing favours the current treatment.' :
              'Witness viewpoint, moving deck and a small red fold favour Painted Film. Dark Seinen needs a contrast review. Added rain, changed wardrobe and identity accents are blocked.',
          rec);
    }
    const chain = ['series', 'sequence', 'scene', 'shot'].map(l => {
      const v = s.looks[layer(l)];
      return l + ' · ' +
          (v ? JSON.stringify(v.changes) + ' [' + v.start + ', ' + v.end + ') ' + v.reason : 'inherited')
    });
    txt('inherit',
        chain.join('  →  ') + '. Current ' + look().treatment +
            '. Local selections return to the inherited values at the interval end.');
    if (!['Painted Film', 'Dark Seinen'].includes(look().treatment)) {
      $('inherit').append(' Planning study only. The displayed base remains Painted Film.');
    }
    const metric = name => {
      const v = c.styleMetrics[name];
      return name + ' L ' + v.luminance.toFixed(3) + ' / background ' + v.background.toFixed(3) +
          ' · RGB separation ' + v.separation.toFixed(3) + (v.review ? ' · review' : '')
    };
    txt('metrics',
        'Locked clue frame ' + c.clue + ' · linear sRGB, visible wool and its adjacent pixels. ' +
            metric('Painted Film') + '; ' + metric('Dark Seinen') + '.');
    txt('versionState',
        'Local direction revision ' + s.revision +
            '. Selection is separate from approved synthetic shot A-03 and its restricted release.');
    txt('rate', data.frameRate.join('/') + ' fps · ' + data.frameAspect.join(':'));
  }
  function draw() {
    const c = cut(), q = shot(), f = fr(), cam = camera(),
          leftCam = s.compare ? cam :
        s.left === 'plan'     ? data.plan :
                                orbitCam(),
          rightCam = s.compare ? cam :
        s.right === 'witness'  ? f.witness :
                                 cam;
    const opts =
        {mode: s.mode, style: actualLook(), ink: look().ink, shotCam: cam, guides: s.guides && !s.compare};
    const path = [];
    for (let i = q.start; i < q.end; i += 8) path.push(camera(c.frames[i]).slice(0, 3));
    lastViews = [
      Raster.draw(
          $('left'), data, c, f, leftCam,
          {...opts, path, inspection: !s.compare, style: s.compare ? 'Painted Film' : opts.style}),
      Raster.draw(
          $('right'), data, c, f, rightCam,
          {...opts, guides: false, style: s.compare ? 'Dark Seinen' : opts.style})
    ];
    txt('leftTitle', s.compare ? 'Painted Film' : s.left === 'plan' ? 'Overhead plan' : 'Set inspection');
    txt('rightTitle', s.compare ? 'Dark Seinen' : s.right === 'witness' ? 'Nia’s eye' : 'Shot viewfinder');
    txt('leftHud',
        s.compare             ? 'LOCKED CAMERA · PAINTED FILM' :
            s.left === 'plan' ? 'PLAN · NORTH −Z' :
                                'DRAG TO ORBIT · SCROLL TO DOLLY');
    txt('rightHud',
        s.compare                 ? 'LOCKED CAMERA · DARK SEINEN' :
            s.right === 'witness' ? 'WITNESS EYE' :
                                    'CAM ' + s.cut + '-' + q.id + ' · ' + cam[6] + '° VFOV');
    $('cut').value = s.cut;
    $('overlay').checked = s.guides;
    $('scrub').max = c.frames.length - 1;
    $('scrub').value = s.frame;
    txt('time', time(s.frame));
    txt('beat', q.title);
    txt('compare', s.compare ? 'Leave comparison' : 'Compare looks');
    for (const id of ['orbit', 'plan', 'camera', 'witness'])
      $(id).classList.toggle('on', !s.compare && (id === s.left || id === s.right));
    txt('status',
        'Cut ' + s.cut + '  /  frame ' + s.frame + ' of ' + (c.frames.length - 1) + '  /  ' +
            (s.revision ? 'revision ' + s.revision : 'proposed direction'));
    const strip = $('shots');
    strip.replaceChildren();
    for (const a of c.shots) {
      const b = make('button', a.id + ' · ' + a.title, strip);
      b.style.flex = String(a.end - a.start) + ' 1 0';
      b.classList.toggle('current', q.id === a.id);
      b.onclick = () => {
        s.frame = a.start;
        draw()
      };
      b.title = a.title + ' · ' + a.start + '–' + (a.end - 1);
    }
    panels();
  }
  function step(n) {
    s.frame = Math.max(0, Math.min(cut().frames.length - 1, s.frame + n));
    draw()
  }
  function play() {
    if (timer) {
      clearInterval(timer);
      timer = 0;
      txt('play', '▶');
      return
    }
    const t = performance.now(), start = s.frame;
    txt('play', 'Ⅱ');
    timer = setInterval(() => {
      s.frame = (start + Math.floor((performance.now() - t) * fps / 1000)) % cut().frames.length;
      draw()
    }, 60)
  }
  function ensureCards() {
    const rows = window.privateCatalogue?.styles || [], sel = $('cards');
    sel.replaceChildren();
    if (!rows.length) {
      make('option', 'Invented local treatment', sel);
      txt('card', 'Import the optional private catalogue for reference cards.');
      return
    }
    for (const row of rows) {
      const opt = make('option', row.id + ' · ' + row.name, sel);
      opt.value = row.id
    }
    sel.value = s.card || rows[0].id;
    function display() {
      const r = rows.find(x => x.id === sel.value), el = $('card');
      el.replaceChildren();
      make('h3', r.name, el);
      make('p', 'Private reference only · ' + r.proposedRole, el);
      make('p', 'Suggested tags · ' + r.suggestedTags.join(', '), el);
      const details = make('details', '', el);
      make('summary', 'Supplied language and provenance', details);
      make('p', window.privateCatalogue.provenance, details);
      make('pre', r.sourcePrompt + '\n' + r.sourceGuidance, details);
      if (r.reference) {
        const img = make('img', '', el);
        img.src = '../private-catalogue/' + r.reference;
        img.alt = 'Private inspiration reference with different staging and clothing'
      }
      make(
          'p',
          'Local prompt preview · Keep the approved composition, costume and moon direction. Review the proposed treatment on the same frame.',
          el);
      $('annotation').value = s.notes[r.id] ?? r.directionNote;
      $('cardField').value = s.cardFields?.[r.id] || 'Soft contours';
      const preview = () => txt(
          'cardPrompt',
          'Local study only · ' + $('cardField').value +
              '. Follow the fold from its established mark. Keep the costume, lighting direction and silhouette fixed.');
      $('cardField').onchange = preview;
      preview();
      txt('cardStatus',
          s.card ? 'Selected private reference ' + s.card : 'Proposed reference · provider use disabled');
    }
    sel.onchange = display;
    display();
    $('keepCard').onclick = () => change(() => {
      s.card = sel.value;
      s.notes[s.card] = $('annotation').value;
      s.cardFields[s.card] = $('cardField').value;
      display()
    });
  }
  for (const mode of data.modes) {
    const o = make('option', mode, $('mode'));
    o.value = mode
  }
  for (const p of Object.keys(profiles)) {
    const o = make('option', p, $('treatment'));
    o.value = p
  }
  const action = (id, fn) => $(id).onclick = fn;
  for (const id of ['orbit', 'plan', 'camera', 'witness'])
    action(id, () => change(() => {
                 s.compare = false;
                 if (['orbit', 'plan'].includes(id))
                   s.left = id;
                 else
                   s.right = id
               }));
  $('cut').onchange = () => change(() => {
    s.cut = $('cut').value;
    s.frame = Math.min(s.frame, cut().frames.length - 1)
  });
  $('mode').onchange = () => change(() => {
    s.mode = $('mode').value;
    const find = cut().findings.find(x => x.mode === s.mode);
    if (find) s.frame = find.start
  });
  $('scrub').oninput = () => {
    s.frame = Number($('scrub').value);
    draw()
  };
  $('overlay').onchange = () => {
    s.guides = $('overlay').checked;
    draw()
  };
  action('clue', () => change(() => {s.frame = cut().clue}));
  action('compare', () => change(() => {
                      s.compare = !s.compare;
                      if (s.compare) {
                        s.locked = true;
                        selectTab('look')
                      } else {
                        s.locked = false
                      }
                    }));
  $('mark').onchange = () => change(() => {
    s.mode = $('mark').value;
    if (shot().id !== '03') s.frame = cut().clue
  });
  $('lock').onchange = () => change(() => {s.locked = $('lock').checked});
  action('testMove', () => change(() => {
                       s.mode = 'Far mark';
                       s.frame =
                           cut().findings.find(f => f.mode === s.mode && f.rule === 'Direct face').start;
                       s.compare = false
                     }));
  action('repair', () => change(() => {
                     s.mode = 'Safe';
                     s.locked = false
                   }));
  action('reset', () => change(() => {
                    s.orbit = initial.orbit.slice();
                    s.left = 'orbit';
                    s.right = 'camera';
                    s.compare = false
                  }));
  action('previous', () => step(-1));
  action('next', () => step(1));
  action('play', play);
  action('undo', () => {
    if (undo.length) {
      s = undo.pop();
      ensureCards();
      draw()
    }
  });
  $('aim').onchange = () => change(() => {s.aim = $('aim').value});
  action(
      'apply',
      () => change(() => {
        const why = $('reason').value.trim();
        if (!why) return;
        const level = $('level').value, q = shot(), current = look(),
              values = {treatment: $('treatment').value, ink: $('ink').value};
        const changes = Object.fromEntries(Object.entries(values).filter(([k, v]) => v !== current[k]));
        s.looks[layer(level)] = {
          changes: {...s.looks[layer(level)]?.changes, ...changes},
          reason: why,
          start: level === 'shot' ? q.start : 0,
          end: level === 'shot'  ? q.end :
              level === 'series' ? Math.max(...Object.values(cuts).map(c => c.frames.length)) :
                                   cut().frames.length,
          effect: ['Wet Ink', 'Ember Spirit', 'Midnight Sakuga', 'Salt Woodcut'].includes(values.treatment) ?
              {
                element: 'approved cloth panel only',
                entry: q.start,
                peak: q.start + Math.min(6, q.end - q.start - 1),
                exit: Math.min(q.end, q.start + 12),
                return: 'base at exit',
                status: 'planning study'
              } :
              null,
          transition: 'cut',
          return: 'inherit',
          status: 'selected',
          version: s.revision + 1
        };
      }));
  action('revert', () => change(() => {delete s.looks[layer($('level').value)]}));
  action('override', () => change(() => {
                       if ($('overrideReason').value.trim() &&
                           cut().findings.some(f => f.mode === s.mode && f.category === 'Editorial'))
                         s.overrides[s.mode] = $('overrideReason').value.trim()
                     }));
  function history() {
    const el = $('history');
    el.replaceChildren();
    for (const r of revisions) {
      let o = make('option', 'Revision ' + r.id + ' · cut ' + r.state.cut, el);
      o.value = r.id
    }
    if (revisions.length) el.value = revisions.at(-1).id
  }
  action('save', () => {
    s.revision = (revisions.at(-1)?.id || 0) + 1;
    revisions.push({id: s.revision, state: structuredClone(s)});
    try {
      localStorage.setItem(store, JSON.stringify(revisions));
    } catch {
      revisions.pop();
      s.revision = revisions.at(-1)?.id || 0;
      txt('status', 'Browser storage unavailable · save a shot choice from Handoff.');
      return;
    }
    history();
    draw()
  });
  action('exportChoice', () => {
    const q = shot();
    if (!['Safe', 'Side mark', 'Far mark'].includes(s.mode) || (s.mode !== 'Safe' && q.id !== '03')) {
      txt('versionState',
          'This diagnostic setup is private. Choose the recognition shot and a camera mark for the 014 handoff.');
      return;
    }
    const choice = {
      edition: data.edition,
      cut: s.cut,
      shot: q.id,
      mark: s.mode,
      treatment: look().treatment,
      reason: $('reason').value.trim()
    };
    if (!choice.reason) return;
    const url = URL.createObjectURL(new Blob([JSON.stringify(choice, null, 2)], {type: 'application/json'}));
    const a = document.createElement('a');
    a.href = url;
    a.download = 'direction-choice.json';
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  });
  action('reopen', () => {
    const rev = revisions.find(x => x.id === +$('history').value);
    if (rev)
      change(() => {
        s = structuredClone(rev.state);
        ensureCards()
      })
  });
  for (const b of document.querySelectorAll('[data-tab]')) b.onclick = () => selectTab(b.dataset.tab);
  const canvas = $('left');
  canvas.onpointerdown = e => {
    if (!s.compare && s.left === 'orbit') {
      snapshot();
      drag = [e.clientX, e.clientY];
      canvas.setPointerCapture(e.pointerId)
    }
  };
  canvas.onpointermove = e => {
    if (!drag) return;
    s.orbit[0] += (drag[0] - e.clientX) * .009;
    s.orbit[1] = Math.max(.09, Math.min(1.47, s.orbit[1] + (e.clientY - drag[1]) * .008));
    drag = [e.clientX, e.clientY];
    draw()
  };
  canvas.onpointerup = canvas.onpointercancel = () => drag = null;
  canvas.addEventListener('wheel', e => {
    e.preventDefault();
    s.orbit[2] = Math.max(3.6, Math.min(18, s.orbit[2] + e.deltaY * .012));
    draw()
  }, {passive: false});
  document.addEventListener('keydown', e => {
    if (/INPUT|SELECT|TEXTAREA/.test(e.target.tagName)) return;
    if (['ArrowLeft', 'ArrowRight', ' '].includes(e.key)) {
      e.preventDefault();
      e.key === ' ' ? play() : step(e.key === 'ArrowLeft' ? -1 : 1)
    }
    if (e.key === 'Home') {
      s.frame = 0;
      draw()
    }
    if (e.key === 'z' && (e.ctrlKey || e.metaKey)) {
      e.preventDefault();
      $('undo').click()
    }
  });
  // Browser qualification reads exactly the same projection object used by the rasterizer.
  window.directionInspection = () => ({
    frame: s.frame,
    mode: s.mode,
    cut: s.cut,
    compare: s.compare,
    locked: s.locked,
    treatment: look().treatment,
    leftProjection: fr().anchors.map(p => lastViews[0].project(p)),
    revision: s.revision,
    camera: camera(),
    orbit: s.orbit.slice(),
    projected: fr().anchors.map(p => lastViews[1].project(p)),
    expected: fr().projection,
    rasterFacePixels: lastViews[1].facePixels,
    modelFacePixels: (fr().observations[s.mode] || fr().observations.Safe)[4],
    shot: shot().id,
    findings: cut().findings,
    clue: cut().clue
  });
  const query = new URLSearchParams(location.search);
  if (['A', 'B'].includes(query.get('cut'))) s.cut = query.get('cut');
  if (query.get('setup') === 'safe') {
    s.mode = 'Safe';
    s.frame = cut().clue;
    s.locked = false;
    s.compare = false
  }
  if (data.modes.includes(query.get('mark'))) {
    s.mode = query.get('mark');
    const finding = cut().findings.find(x => x.mode === s.mode);
    s.frame = query.has('finding') && finding ? finding.start : cut().clue;
  }
  if (query.has('compare')) {
    s.compare = true;
    s.locked = true;
    s.frame = cut().clue;
    selectTab('look')
  }
  ensureCards();
  history();
  draw();
  document.body.dataset.ready = 'true';
})().catch(e => {
  document.getElementById('status').textContent =
      'Interactive view unavailable. Open the static frame or plan.';
  console.error(e)
});
