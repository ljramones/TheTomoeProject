const fs = require('node:fs');
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const {execFileSync} = require('node:child_process');
const {offlineBrowser} = require('./offline-browser.cjs');

(async () => {
  process.umask(0o077);
  const root = path.resolve(process.argv[2]), out = path.join(root, 'qualification');
  fs.mkdirSync(out, {recursive: true, mode: 0o700});
  const browser = await offlineBrowser(), {call, evalJs, load, size, scan} = browser;
  const delay = ms => new Promise(r => setTimeout(r, ms)), assert = (ok, m) => {
    if (!ok) throw Error(m)
  };
  const click = id => evalJs('document.getElementById(' + JSON.stringify(id) + ').click()');
  const info = () => evalJs('window.directionInspection()');
  async function seek(f) {
    await evalJs(`const slider=document.getElementById('scrub');slider.value=${
                     f};slider.dispatchEvent(new Event('input'))`
                     .replace('const slider', 'var slider'))
  }
  async function shot(name) {
    const {data} = await call('Page.captureScreenshot', {format: 'png'});
    fs.writeFileSync(path.join(out, name + '.png'), Buffer.from(data, 'base64'), {mode: 0o600})
  }
  const url = pathToFileURL(path.join(root, 'viewer/index.html')).href;
  async function ready() {
    for (let i = 0; i < 120; i++) {
      if (await evalJs('document.body.dataset.ready===\'true\'')) return;
      await delay(100)
    }
    throw Error('Viewer initialization failed')
  }
  try {
    await size(1400, 970);
    await load(url);
    await ready();
    await scan();
    let state = await info(), maxError = 0;
    const clue = state.clue;
    for (const f of [0, 120, clue, 480, 671]) {
      await seek(f);
      state = await info();
      for (let i = 0; i < state.projected.length; i++)
        for (let k = 0; k < 3; k++) {
          const e = Math.abs(state.projected[i][k] - state.expected[i][k]);
          maxError = Math.max(maxError, e);
        }
    }
    assert(maxError < 1e-8, 'Projection disagreement');
    await seek(clue);
    await shot('01-set-and-shot');
    const
        before = await info(),
        p = await evalJs(
            '(()=>{const r=document.getElementById(\'left\').getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})()');
    await call(
        'Input.dispatchMouseEvent', {type: 'mousePressed', x: p[0], y: p[1], button: 'left', clickCount: 1});
    await call('Input.dispatchMouseEvent', {type: 'mouseMoved', x: p[0] + 50, y: p[1] - 15, buttons: 1});
    await call(
        'Input.dispatchMouseEvent', {type: 'mouseReleased', x: p[0] + 50, y: p[1] - 15, button: 'left'});
    const after = await info();
    assert(
        JSON.stringify(before.orbit) !== JSON.stringify(after.orbit) &&
            JSON.stringify(before.camera) === JSON.stringify(after.camera),
        'Orbit edited the shot or did not move');
    await click('plan');
    await click('witness');
    assert((await info()).rasterFacePixels === 0, 'Witness view exposed the passenger at the clue');
    await shot('02-plan-and-witness');
    await click('camera');
    await click('orbit');
    await click('testMove');
    const failed = await info();
    const interval = failed.findings.find(f => f.mode === 'Far mark' && f.rule === 'Direct face');
    assert(failed.frame === interval.start, 'Finding did not seek to first affected frame');
    await evalJs('document.querySelector(\'#warnings .finding\').click()');
    for (const frame of [interval.start - 1, interval.start, interval.end - 1, interval.end]) {
      await seek(frame);
      const at = await info();
      assert(at.rasterFacePixels === at.modelFacePixels, 'Rendered face mask differs at ' + frame);
      assert(
          (at.rasterFacePixels > 0) === (frame >= interval.start && frame < interval.end),
          'Disclosure boundary differs at ' + frame);
    }
    await seek(Math.floor((interval.start + interval.end - 1) / 2));
    await shot('03-disclosure');
    await click('repair');
    assert((await info()).mode === 'Safe', 'Correction failed');
    await shot('04-correction');
    await click('clue');
    await click('compare');
    const pair = await info();
    assert(pair.compare && pair.locked && pair.frame === clue, 'Locked look comparison failed');
    assert(
        JSON.stringify(pair.leftProjection) === JSON.stringify(pair.projected),
        'Look comparison moved the camera');
    await shot('05-matched-looks');
    await evalJs(
        'document.getElementById(\'treatment\').value=\'Dark Seinen\';document.getElementById(\'apply\').click()');
    await click('save');
    const rev = (await info()).revision;
    await load(url);
    await ready();
    assert(
        (await info()).revision === rev && (await info()).treatment === 'Dark Seinen',
        'Saved revision did not reopen');
    await click('compare');
    await click('reset');
    await click('next');
    const keyStart = (await info()).frame;
    await call('Input.dispatchKeyEvent', {type: 'keyDown', key: 'ArrowRight', code: 'ArrowRight'});
    assert((await info()).frame === keyStart + 1, 'Keyboard stepping failed');
    await evalJs(
        'document.getElementById(\'cut\').value=\'B\';document.getElementById(\'cut\').dispatchEvent(new Event(\'change\'))');
    assert(await evalJs('Number(document.getElementById(\'scrub\').max)===767'), 'Cut B timing differs');
    await size(390, 844);
    await scan();
    await evalJs('document.querySelector(\'[data-tab=refs]\').click()');
    const count = await evalJs('document.getElementById(\'cards\').options.length');
    if (count === 33) {
      await evalJs(
          'document.getElementById(\'cards\').value=window.privateCatalogue.styles.find(s=>s.reference).id;document.getElementById(\'cards\').dispatchEvent(new Event(\'change\'))');
      for (let i = 0; i < 50 && !await evalJs('document.querySelector(\'#card img\')?.naturalWidth>0'); i++)
        await delay(50);
      await scan();
    }
    await load(pathToFileURL(path.join(root, 'restricted/index.html')).href);
    await scan();
    const sheet = path.join(out, 'contact-sheet.jpg');
    execFileSync('magick', [
      'montage',
      ...['01-set-and-shot', '02-plan-and-witness', '03-disclosure', '04-correction', '05-matched-looks'].map(
          n => path.join(out, n + '.png')),
      '-thumbnail', '660x460', '-geometry', '+6+6', '-tile', '2x3', '-background', '#152023', sheet
    ]);
    fs.writeFileSync(
        path.join(out, 'browser.json'),
        JSON.stringify(
            {
              maxProjectionError: maxError,
              points: 25,
              narrowWidth: 390,
              privateReferenceCards: count,
              firstAffected: interval.start,
              lastAffected: interval.end - 1,
              offline: true
            },
            null, 2));
    console.log(
        'Offline direction browser passed. Maximum projection error ' + maxError +
        '; private contact sheet saved.');
  } finally {
    browser.close()
  }
})().catch(e => {
  console.error(e.message);
  process.exitCode = 1
});
