'use strict';
// Measured construction figures in a local coordinate system. Paths share one ground origin.
const Studies = (() => {
  const path = (d, fill, extra = '') => `<path d="${d}" fill="${fill}" ${extra}/>`;
  const line = d => path(d, 'none');
  const ellipse = (cx, cy, rx, ry, color) =>
      `<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="${color}"/>`;
  function person(view, carry, wet, reach, dark, support = false) {
    const profile = view === 'profile', rear = view === 'rear', turn = view === 'three-quarter';
    const face = dark ? '#c5ad91' : '#cba185', outer = support ? '#977950' : wet ? '#344d54' : '#526b72';
    const mid = profile ? 4 : turn ? 2 : 0, side = carry === 'left' ? 1 : -1;
    const hood =
        path('M-10 -145 Q-13 -157 -7 -164 Q3 -171 11 -161 L12 -149 L9 -140 L-1 -142Z', '#302e30');
    const head = path(
        profile ? 'M-6 -157 Q2 -165 8 -159 L10 -154 L14 -150 L10 -149 L9 -144 L4 -142 L-2 -145Z' :
                  'M-9 -157 Q-1 -166 9 -159 L10 -151 Q9 -143 3 -140 Q-5 -140 -9 -150Z',
        face);
    const eyes = rear ?
        '' :
        line(
            profile ? 'M6 -154l4 -1 M7 -147l3 -1' :
                      `M${mid - 7} -154l4 -1 M${mid + 1} -155l4 1 M${mid} -153l1 4 M-1 -145q3 1 5 -1`);
    const boots = path(
        'M-14 -41 L-4 -40 L-7 -6 L-6 -3 L-9 0 L-24 0 L-24 -3 L-16 -7Z M3 -41 L13 -41 L15 -7 L23 -3 L23 0 L7 0 L6 -7Z',
        '#3e3835');
    const skirt = path(
        'M-13 -96 Q-18 -80 -22 -48 L-16 -33 L-5 -32 L0 -72 L3 -35 L14 -34 L19 -48 L13 -94Z', '#464652');
    const coat = path(
        'M-5 -140 L-18 -135 L-22 -125 L-14 -101 L-21 -63 Q-8 -58 2 -62 L17 -60 L12 -100 L19 -126 L12 -135 L5 -140Z',
        outer);
    const collar = rear ?
        line('M-14 -133 Q0 -121 14 -133') :
        path('M-8 -140 L0 -132 L8 -140 L10 -135 L-7 -114 L-10 -118 L1 -132Z', '#c5c5a7');
    const sleeve = reach ?
        path('M13 -133 Q20 -133 22 -122 L32 -107 L46 -97 L42 -90 L24 -100 L11 -117Z', outer) :
        path('M13 -134 Q22 -132 22 -117 L20 -94 L13 -88 L9 -91 L12 -110 L7 -121Z', outer);
    const hand = reach ? path('M42 -95l7 2 5 5 -2 2 -5 -3 -4 1 -4 -3Z', face) :
                         path('M14 -93l5 1 -1 8 -4 4 -3 -3Z', face);
    const width = profile ? .69 : turn ? .85 : 1;
    return `<g transform="scale(${width} 1)" stroke="#363c3c" stroke-linejoin="round" stroke-width="${
               dark ? 1.85 : 1.05}">` +
        boots + skirt + coat + collar +
        path('M-17 -132 Q-26 -129 -26 -116 L-21 -95 L-15 -86 L-10 -93 L-16 -111 L-9 -125Z', outer) +
        path('M-19 -91l6 -3 5 6 -1 6 -5 2Z', face) + sleeve + hand +
        path('M-14 -104 Q0 -99 15 -104 L15 -98 Q0 -93 -15 -98Z', '#9c6a46') +
        `<g transform="translate(${side * (rear ? -14 : 14)} -98)">` + line('M0 0v8') +
        ellipse(0, 13, 4.5, 6, '#b7935e') + ellipse(0, 13, 2, 3, outer) + '</g>' +
        path('M-4 -146 L5 -146 L7 -138 L1 -133 L-6 -138Z', face) + hood + (rear ? '' : head + eyes) +
        (rear ? path('M-9 -156 Q-12 -145 -5 -132 L-2 -125 L2 -131 L5 -149Z', '#393433') :
                line('M-10 -151l6 7 M-14 -73l5 -21 M5 -68l4 -26')) +
        (dark ? line('M-18 -128l6 7m-8 -4l7 8m-6 35l7 -6m-8 10l8 -7m8 -2l6 -3m-20 40l5 -4') : '') +
        '</g>';
  }
  function animal(front, moving, dark) {
    const coat = dark ? '#6d6a66' : '#8e8b80', shadow = '#656763', bib = '#c8c3af', ink = '#3b4140';
    if (front)
      return `<g stroke="${ink}" stroke-width="1.2">` +
          path('M-14 -62 Q-24 -52 -17 -32 L-14 -3 L-18 -1 L-18 0 L-9 0 L-7 -31 L0 -40 L6 -30 L8 0 L18 0 L17 -3 L14 -5 L16 -32 Q24 -53 14 -63Z',
               coat) +
          path('M-18 -65 L-19 -88 L-7 -77 L0 -79 L9 -77 L19 -89 L17 -65 L20 -58 L7 -45 L0 -39 L-8 -47 L-19 -57Z',
               coat) +
          path('M-11 -62 L-3 -57 L0 -54 L5 -58 L12 -63 L8 -53 L0 -47 L-8 -53Z', bib) +
          ellipse(0, -54, 3, 2, ink) + line('M-13 -67l7 3 M6 -64l7 -4 M-6 -38l-3 20 M6 -38l4 20') +
          '</g>';
    const stride = moving ? 9 : 0;
    const hind = (x, c) =>
        path(`M${x} -55 q8 3 9 14 l-8 14 7 13 -4 12 -1 2 h-12 q-1 -3 5 -5 l3 -9 -13 -12 8 -18Z`, c);
    const fore = (x, c) => path(`M${x} -58 l10 3 -4 29 -2 18 -2 6 -10 2 -1 -3 6 -4 1 -23Z`, c);
    return `<g stroke="${ink}" stroke-width="${dark ? 1.6 : 1}" stroke-linejoin="round">` +
        hind(28 - stride, shadow) + fore(-20 + stride, shadow) +
        path('M24 -59 Q39 -65 49 -52 Q61 -36 77 -37 Q71 -25 56 -28 Q43 -33 36 -42Z', coat) +
        path('M-33 -67 Q-20 -73 -4 -64 Q10 -60 26 -61 Q40 -61 42 -47 Q42 -34 30 -33 L15 -39 Q4 -33 -8 -35 Q-27 -35 -35 -50 L-41 -55Z',
             coat) +
        hind(30 + stride, coat) + fore(-27 - stride, coat) +
        path('M-20 -58 L-28 -72 L-33 -84 L-36 -76 L-42 -82 L-47 -72 L-55 -69 L-58 -64 L-67 -60 L-66 -56 L-54 -55 L-47 -54 L-43 -47 L-41 -52 L-34 -43 L-34 -49 L-26 -47Z',
             coat) +
        path('M-64 -58 L-53 -61 L-44 -60 L-43 -55 L-38 -49 L-47 -54 L-55 -55Z', bib) +
        path('M-67 -60l5 0 -1 4 -4 -1Z', ink) +
        line('M-52 -69l7 1 M-51 -66l3 -1 M-36 -79l2 6 M-64 -56l12 -1 M-23 -63q13 6 25 4') +
        (dark ? line('M-31 -63l6 9m-9 -6l7 10m11 -13l7 4m4 -3l7 3m20 8l6 -4m-7 7l8 -5') : '') + '</g>';
  }
  function svg(body, w = 680, h = 365) {
    return `<svg xmlns="http://www.w3.org/2000/svg" role="img" aria-label="Provisional construction drawing" viewBox="0 0 ${
        w} ${h}">${body}</svg>`;
  }
  const label = (x, y, text) =>
      `<text x="${x}" y="${y}" fill="#504d45" font-size="12" font-family="system-ui">${text}</text>`;
  function landmarks(o, camera) {
    const wide = camera === 'shot',
          lens = Raster.lens([0, 1.05, wide ? 6.9 : 4.6, 0, .78, 0, 28, 680 / 365]);
    const project = (x, y, z = 0) => {
      const [u, v] = lens.project([x, y, z]);
      return [(u + 1) * 340, (1 - v) * 182.5];
    };
    const x = o.spacing === 'apart' ? 1.05 : .50, h = o.scale === 'high' ? .87 : .63;
    const animalPoint = (u, v) => project(x + u * h / 68, v * h / 68);
    const figurePoint = (u, v) => project(-.57 + u * .0085, v * .01);
    return {
      wide,
      project,
      x,
      h,
      foot: project(-.57, 0),
      paw: project(x, 0),
      shoulder: animalPoint(-18, 68),
      crown: figurePoint(0, 168),
      figureEye: figurePoint(2, 154),
      animalEye: animalPoint(-49, 67),
      reach: figurePoint(52, 90),
      muzzle: animalPoint(-65, 58)
    };
  }
  function pair(o, camera = 'staging', look = 'film', pose = false) {
    const {wide, project, x, h, shoulder, figureEye, animalEye, reach, muzzle} = landmarks(o, camera);
    function draw(x, z, height, body, units) {
      const [px, py] = project(x, 0, z), top = project(x, height, z);
      return `<g transform="translate(${px} ${py}) scale(${(py - top[1]) / units})">${body}</g>`;
    }
    const dark = look === 'ink', evening = look === 'evening';
    let bg =
        path(
            'M0 0H680V365H0Z',
            dark        ? '#d5d0c3' :
                evening ? '#ead0aa' :
                          '#d9e3df') +
        path(
            'M0 174L67 151L99 158L176 123L223 147L289 116L354 161L422 135L468 167L545 147L606 159L680 125V240H0Z',
            evening ? '#ad9984' : '#a1b4ae') +
        path('M0 210Q151 184 306 203T680 194V365H0Z', evening ? '#c3ad8f' : '#c9c8b5');
    for (let z = -4; z <= 1; z++) {
      const [x, y] = project(0, 0, z);
      bg += `<path d="M0 ${y}H680" stroke="#858778" opacity=".32"/>`;
    }

    return svg(
        bg +
        draw(-.57, 0, 1.68, person('three-quarter', o.carry, o.surface === 'wet', pose, dark), 168) +
        draw(x, 0, h, animal(false, pose, dark), 68) +
        `<path d="M${shoulder[0] + 20} ${shoulder[1]}h71" stroke="#6a5843" stroke-dasharray="3 3"/>` +
        label(shoulder[0] + 22, shoulder[1] - 5, o.scale === 'high' ? '0.52 H' : '0.38 H') +
        label(16, 340, 'H = standing figure • construction ratio') +
        (pose ? `<g stroke="#694b42" fill="none" opacity=".7" stroke-dasharray="3 4"><path d="M${
                    figureEye}L${animalEye} M${reach}L${muzzle}"/></g>` :
                '') +
        label(16, 24, wide ? 'SHOT DISTANCE' : 'STAGING DISTANCE'));
  }
  // The approach, reverse and survey plan share coordinates. Y is up, north is -Z.
  const settingPoints = {left: [-1.2, 0, 0], right: [1.2, 0, 0], post: [-1.8, 0, 2.0]};
  function settingProjection(view) {
    const plan = view === 'plan';
    const eye = view === 'reverse' ? [-.8, 2.2, -6] : [1, 2.2, 6];
    const camera = Raster.lens([...eye, 0, .9, 0, 43, 1.27]);
    return ([x, y, z]) => {
      if (plan) return [104 + x * 27, 88 + z * 19];
      const [u, v] = camera.project([x, y, z]);
      return [(1 + u) * 105, (1 - v) * 82];
    };
  }
  function settingView(view) {
    const point = settingProjection(view);
    const poly = (points, color) =>
        path('M' + points.map(p => point(p).join(' ')).join('L') + 'Z', color);
    let body = path('M0 0H210V164H0Z', view === 'plan' ? '#dfd7c0' : '#cbdad6');
    body += poly([[-3, 0, 3], [3, 0, 3], [3, 0, -3], [-3, 0, -3]], '#b3b49d');
    body += poly([[-.2, .01, 3], [.45, .01, 3], [.85, .01, -2], [.35, .01, -2]], '#e0cda8');
    for (const [key, [x, , z]] of Object.entries(settingPoints)) {
      const h = key === 'post' ? 1.15 : 1.75, w = .09;
      body += poly([[x - w, 0, z], [x + w, 0, z], [x + w, h, z], [x - w, h, z]], '#665c48');
      body += poly([[x - w, h, z], [x + w, h, z], [x + w, h, z + .18], [x - w, h, z + .18]], '#856b45');
    }
    if (view === 'plan') {
      body += path('M32 35l34 20m-8 -14l8 14 -16 -1', 'none', 'stroke="#925a38" stroke-width="2"') +
          label(14, 22, 'light') +
          path('M45 145L108 87L169 50', 'none', 'stroke="#526963" stroke-dasharray="4 3"');
    }
    return '<svg width="210" height="164" viewBox="0 0 210 164" overflow="hidden">' + body + '</svg>';
  }
  function sheet(o, role, look, study = 'attachment') {
    const dark = look === 'ink';
    let body = path('M0 0H680V280H0Z', '#e9e4d6');
    if (role === 'figure' || role === 'support') {
      ['front', 'three-quarter', 'profile', 'rear'].forEach((v, i) => {
        body += `<g transform="translate(${80 + 150 * i} 214) scale(1.05)">${
                    person(v, o.carry, o.surface === 'wet', i === 1, dark, role === 'support')}</g>` +
            label(40 + 150 * i, 246, v);
      });
    } else if (role === 'animal') {
      [[165, 1.55, false, false], [360, 1.55, true, false], [525, 1.45, false, true]].forEach(
          ([x, k, front, move]) => {
            body += `<g transform="translate(${x} 210) scale(${k})">${animal(front, move, dark)}</g>`;
          });
      body += label(90, 240, 'standing / side') + label(327, 240, 'front') + label(489, 240, 'travel');
    } else if (role === 'setting') {
      ['approach', 'reverse', 'plan'].forEach((v, i) => {
        body += `<g transform="translate(${10 + 225 * i} 52)">${settingView(v)}</g>` +
            label(15 + 225 * i, 244,
                  ['entrance • foreground post', 'reverse • same entrance', 'plan • proposed route'][i]);
      });
    } else if (study === 'instrument') {
      body +=
          `<g transform="translate(95 215)">${person('three-quarter', o.carry, false, true, dark)}</g>` +
          path('M138 124l47 -8 1 4 -47 8Z', '#7e684c') +
          path('M247 137l184 -29 3 9 -183 31Z', '#a58d67') +
          [276, 297, 318, 340, 362, 384]
              .map((x, i) => ellipse(x, 135 - i * 3.5, 3, 2, '#453e37'))
              .join('') +
          path('M488 107q14 -10 24 2l8 69q-17 14 -29 0Z', '#8b7054') +
          label(33, 244, 'reach / hand scale') + label(251, 244, 'provisional bore and reach') +
          label(471, 244, 'storage case');
    } else if (study === 'fold') {
      body += `<g transform="translate(110 215)">${person('front', o.carry, false, true, dark)}</g>` +
          path('M156 122l23 -12 25 13 -26 17Z', '#c2b398') +
          path('M254 151l65 -83 91 40 -60 86Z', '#d4c4a3') + line('M276 147l56 -68 M303 158l55 -70') +
          path('M472 153l41 -44 38 11 -39 51Z', '#ac987d') + label(37, 244, 'handover • proposed grip') +
          label(263, 244, 'opened • seam and fold') + label(470, 244, 'folded state');
    } else {
      body += `<g transform="translate(136 209) scale(1.05)">${
                  person('profile', o.carry, false, true, dark)}</g>` +
          path('M292 73q16 -18 34 0l-5 77q-10 16 -22 0Z', '#856044') +
          ellipse(308, 155, 23, 26, '#ae8d51') + ellipse(308, 155, 15, 18, '#e9e4d6') +
          path('M445 159l56 -79 81 31 -55 79Z', '#9d8271') + line('M466 147l52 -56 M480 159l53 -62') +
          label(65, 244, 'reach / hand scale') + label(251, 244, 'fastening • attachment') +
          label(444, 244, 'fold • surface study');
    }
    return svg(body, 680, 270);
  }
  function detail(o) {
    return svg(
        '<defs><filter id="black"><feFlood flood-color="#292d2b"/><feComposite in2="SourceGraphic" operator="in"/></filter></defs>' +
            '<g transform="translate(75 128) scale(.62)" filter="url(#black)">' +
            person('profile', o.carry, false, true, false) + '</g>' +
            '<svg x="170" y="0" width="250" height="134" viewBox="170 0 250 134" overflow="hidden"><g transform="translate(265 706) scale(4.2)">' +
            person('three-quarter', o.carry, false, false, false) + '</g></svg>' +
            label(32, 153, 'wide silhouette') + label(214, 153, 'dialogue crop'),
        420, 165);
  }
  return {pair, sheet, detail, landmarks, settingProjection};
})();
