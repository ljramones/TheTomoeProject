/* Exercise only the local production desk, with a fresh offline Chrome profile. */
const fs = require('node:fs'), path = require('node:path'), {pathToFileURL} = require('node:url');
const {offlineBrowser} = require('./offline-browser.cjs');
(async () => {
  const root = fs.realpathSync(process.argv[2]), dir = fs.mkdtempSync(path.join(root, 'qa '));
  const desk = path.join(root, 'desk'), url = pathToFileURL(path.join(desk, 'index.html')).href;
  const b = await offlineBrowser(), {call, evalJs: ev} = b;
  const assert = (v, message) => {
    if (!v) throw Error(message)
  };
  const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
  async function wait(predicate, message) {
    for (let i = 0; i < 75; i++) {
      if (await predicate()) return;
      await delay(80)
    }
    throw Error(message)
  }
  const press = selector => call('Runtime.evaluate', {
    expression: 'document.querySelector(' + JSON.stringify(selector) + ').click()',
    awaitPromise: true,
    userGesture: true
  });
  const change = (id, value, type = 'change') => ev(
      '(()=>{const x=document.getElementById(' + JSON.stringify(id) + ');x.value=' + JSON.stringify(value) +
      ';x.dispatchEvent(new Event(' + JSON.stringify(type) + '))})()');
  const state = () => ev('productionState()');
  try {
    await b.size(1400, 900);
    await b.load(url);
    await call('Page.bringToFront');
    await wait(
        () => ev('document.body.dataset.ready==="true" && left.readyState>=2 && right.readyState>=2'),
        'Board and take unavailable');
    await press('#clue');
    assert((await state()).frame === 72, 'Incorrect recognition anchor');
    await press('#play');
    await wait(
        async () => (await state()).frame > 75 && await ev('!left.paused && !right.paused'),
        'Playback failed');
    await call('Input.dispatchKeyEvent', {type: 'keyDown', key: ' ', code: 'Space'});
    assert(!(await state()).playing, 'Keyboard pause failed');
    const f = (await state()).frame;
    await call('Input.dispatchKeyEvent', {type: 'keyDown', key: 'ArrowRight', code: 'ArrowRight'});
    assert((await state()).frame === f + 1, 'Keyboard frame step failed');
    await press('#sound');
    assert(await ev('left.muted===false && right.muted'), 'Audio audition failed');
    for (const [take, frame] of [['exposure', 72], ['timing', 96]]) {
      await press('[data-take=' + take + ']');
      await press('#fault');
      assert((await state()).frame === frame, 'Wrong fault instant');
    }
    await press('#compareDeparture');
    await wait(async () => (await state()).frame > 1, 'Departure loop failed');
    await change('scrub', 119, 'input');
    assert(!(await state()).extra, 'Early comparison highlight');
    await change('scrub', 120, 'input');
    assert(
        (await state()).gap && (await state()).extra && ((await state()).limit === 168),
        'Missing last 48 frames');
    await change('mode', 'hold');
    await change('scrub', 120, 'input');
    assert(!(await state()).gap && !(await state()).extra, 'Incorrect hold');
    await change('mode', 'looks');
    assert((await state()).limit > 0, 'Look study missing');
    await change('mode', 'take');
    await change('cut', 'B-short');
    await press('[data-take=usable]');
    await press('[data-tab=package]');
    for (const [name, images] of [
             ['boundaries', 2], ['new-angle', 3], ['text', 0], ['mystery', 2], ['seinen', 2], ['kling', 2],
             ['manual', 2]]) {
      await change('route', name);
      assert(
          await ev('document.querySelectorAll("#thumbs img").length') === images,
          'Incorrect reference selection');
    }
    await press('[data-tab=screen]');
    await press('#save');
    await wait(() => ev('notice.textContent.includes("saved")'), 'Save failed');
    await b.load(url);
    await press('#reopen');
    assert(
        (await state()).pick.cut === 'B-short' && (await state()).pick.route === 'manual',
        'Reopen did not restore selection');
    await press('#undo');
    await wait(async () => (await state()).pick.cut === 'A', 'Undo did not restore A');
    await press('[data-tab=budget]');
    await change('billing', 'expired', 'input');
    assert(await ev('caseTable.textContent.includes("blocked")'), 'Unknown total lost');
    await change('billing', 'paid', 'input');
    await change('canvas', '1440', 'input');
    await change('tries', '4', 'input');
    assert(
        await ev('forecast.textContent.includes("1440") && placements.querySelectorAll("tr").length===46'),
        'Missing forecast or placements');
    await press('[data-tab=journal]');
    await call('Page.setDownloadBehavior', {behavior: 'allow', downloadPath: dir});
    await press('a[download][href="journal.csv"]');
    await wait(() => fs.existsSync(path.join(dir, 'journal.csv')), 'CSV download did not complete');
    assert(
        fs.readFileSync(path.join(desk, 'journal.csv'))
            .equals(fs.readFileSync(path.join(dir, 'journal.csv'))),
        'Changed CSV');
    await b.size(390, 844);
    for (const panel of ['journal', 'budget', 'art', 'package', 'screen']) {
      await press('[data-tab=' + panel + ']');
      await ev('Promise.all(Array.from(document.images,i=>i.decode())).then(()=>true)');
      await b.scan();
    }
    await b.size(1400, 900);
    await press('#clue');
    await wait(
        () => ev('left.readyState>=2 && right.readyState>=2 && !left.seeking && !right.seeking'),
        'Frames did not load');
    const screen = await call('Page.captureScreenshot', {format: 'png'});
    fs.writeFileSync(path.join(dir, 'screening.png'), Buffer.from(screen.data, 'base64'), {mode: 0o600});
    console.log(
        'Offline Chrome passed playback, keyboard, comparison frames, takes, look study, seven packages, save/reopen/undo, forecasts, CSV export and both viewport sizes.');
  } finally {
    b.close()
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1
});
