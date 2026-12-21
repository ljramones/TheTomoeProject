/* Exercise the actual offline file player, keyboard, edit operations and printable page. */
const fs = require('node:fs'), path = require('node:path'), {pathToFileURL} = require('node:url');
const {offlineBrowser} = require('./offline-browser.cjs');
(async () => {
  const root = path.resolve(process.argv[2]), browser = await offlineBrowser(), {call, evalJs: ev} = browser;
  const assert = (v, m) => {
    if (!v) throw Error(m);
  }, delay = ms => new Promise(r => setTimeout(r, ms));
  const click = id => call('Runtime.evaluate', {
    expression: 'document.getElementById(' + JSON.stringify(id) + ').click()',
    userGesture: true,
    awaitPromise: true
  });
  const tab = id => ev('document.querySelector("[data-tab=' + id + ']").click()');
  const state = () => ev('screeningState()');
  const set = (id, v, event = 'change') =>
      ev('(()=>{const e=document.getElementById(' + JSON.stringify(id) + ');e.value=' + JSON.stringify(v) +
         ';e.dispatchEvent(new Event(' + JSON.stringify(event) + '));})()');
  async function wait(fn, msg) {
    for (let i = 0; i < 80; i++) {
      if (await fn()) return;
      await delay(70);
    }
    throw Error(
        msg + ' ' +
        JSON.stringify(await ev(
            '({state:screeningState(),visibility:document.visibilityState,errors:window.screenErrors})')));
  }
  try {
    const url = pathToFileURL(path.join(root, 'player/index.html')).href;
    await browser.size(1400, 960);
    await browser.load(url);
    await call('Page.bringToFront');
    await ev('window.screenErrors=[];window.onerror=m=>window.screenErrors.push(m)');
    await wait(
        () => ev(
            'document.body.dataset.ready===\'true\' && document.getElementById(\'picture\').readyState>=2'),
        'Movie failed to open');
    assert(await ev('document.getElementById(\'recommend\').hidden'), 'Early recommendation');
    await click('playA');
    await wait(
        async () => (await state()).frame > 4 && await ev('!document.getElementById(\'picture\').paused'),
        'Playback did not progress');
    await call('Input.dispatchKeyEvent', {type: 'keyDown', key: ' ', code: 'Space'});
    assert(!(await state()).playing, 'Keyboard pause failed');
    await click('mute');
    await tab('review');
    await click('jump');
    assert(
        (await state()).frame === 768 && await ev('document.getElementById(\'picture\').muted'),
        'Source-frame mapping or mute failed');
    assert(await ev('document.getElementById(\'caption\').hidden'), 'Caption obscures the fold');
    await click('next');
    assert((await state()).frame === 769, 'Frame stepping failed');
    await click('eyes');
    await wait(() => ev('document.getElementById(\'studyRight\').readyState>=2'), 'Witness media missing');
    await set('studySeek', 12, 'input');
    assert(
        await ev(
            'Math.abs(document.getElementById(\'studyLeft\').currentTime-document.getElementById(\'studyRight\').currentTime)<.002'),
        'Study drift');
    await click('looks');
    await click('compare');
    assert((await state()).compare, 'Comparison unavailable');
    await tab('board');
    await set('seek', 1557, 'input');
    await click('toggle');
    await wait(() => ev('!document.getElementById(\'breakBox\').hidden'), 'Episode did not stop at break');
    assert((await state()).frame === 1559, 'Last episode-one frame changed');
    await click('continue');
    await wait(async () => (await state()).episode === 2, 'Continue did not reach episode two');
    await click('toggle');
    await tab('edit');
    await click('silence');
    assert((await state()).frame === 1080, 'Oar silence mapping failed');
    await click('trim');
    await click('saveShort');
    assert((await state()).frames === 2016 && (await state()).gap === 13560, 'B-short timing wrong');
    await browser.load(url);
    await click('reopen');
    assert((await state()).base === 'B-short', 'Saved edit not restored');
    await tab('edit');
    await click('restore');
    assert((await state()).frames === 2064, 'Restoring B failed');
    await set('testimony', 'after-dawn');
    await click('apply');
    assert((await state()).issues.some(i => i.reason.includes('report')), 'Missing testimony dependency');
    await click('restore');
    await click('omit');
    await click('apply');
    assert((await state()).issues.some(i => i.reason.includes('setup')), 'Dusk removal missed');
    await click('restore');
    await set('panelEdit', 'cross-03-1');
    await set('extra', -5);
    await click('apply');
    assert((await state()).issues.length > 0, 'Locked motion trim accepted');
    await click('restore');
    await tab('review');
    await set('fault', 'Far mark');
    await ev('document.querySelector(\'#issues button\').click()');
    assert((await state()).frame === 745, 'Disclosure marker offset');
    await set('fault', 'safe');
    await tab('clock');
    await click('assemblyPlay');
    await wait(async () => (await state()).af > 0, 'Episode assembly did not play');
    await click('toggle');
    await set('assemblySeek', 33000, 'input');
    assert(
        await ev('document.getElementById(\'card\').textContent.includes(\'Unallocated\')'),
        'Missing gap card');
    await tab('board');
    await ev('document.querySelector(\'#strip button:nth-child(3)\').click()');
    const selected = await state();
    assert(!!selected.activePanel, 'Storyboard seek failed');
    await browser.size(390, 844);
    await ev(
        'Promise.all([...document.images].map(i=>{i.loading="eager";return i.decode()})).then(()=>true)');
    await browser.scan();
    const pdf = await call('Page.printToPDF', {preferCSSPageSize: true, printBackground: true});
    assert(Buffer.from(pdf.data, 'base64').subarray(0, 4).toString() === '%PDF', 'Printing failed');
    await browser.size(1400, 960);
    await ev(
        'document.getElementById(\'compare\').getAttribute(\'aria-pressed\')===\'true\'&&document.getElementById(\'compare\').click()');
    await click('playA');
    await delay(170);
    await click('toggle');
    await set('seek', 768, 'input');
    await delay(150);
    const screen = await call('Page.captureScreenshot', {format: 'png'});
    fs.writeFileSync(
        path.join(root, 'private/screening-room.png'), Buffer.from(screen.data, 'base64'), {mode: 0o600});
    await ev(
        'Promise.all([...document.images].map(i=>{i.loading="eager";return i.decode()})).then(()=>true)');
    await browser.scan();
    console.log(
        'Offline movie playback, source mapping, break, edit/reopen, dependency markers, comparison, 390px layout and print passed.');
  } finally {
    browser.close();
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
