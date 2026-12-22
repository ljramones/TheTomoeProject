/* The offline helper runs a disposable Chrome profile over a debugging pipe, with networking disabled. */
const fs = require('node:fs'), path = require('node:path'), {pathToFileURL} = require('node:url');
const {offlineBrowser} = require('./offline-browser.cjs');
(async () => {
  const root = fs.realpathSync(process.argv[2]), url = pathToFileURL(path.join(root, 'desk/index.html')).href;
  const browser = await offlineBrowser(), {call, evalJs: ev} = browser;
  const requireValue = (ok, message) => {
    if (!ok) throw Error(message)
  };
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  async function wait(test, label) {
    for (let n = 0; n < 120; n++) {
      if (await test()) return;
      await sleep(55)
    }
    throw Error(label)
  }
  const state = () => ev('reviewState()');
  const press = selector => call('Runtime.evaluate', {
    expression: 'document.querySelector(' + JSON.stringify(selector) + ').click()',
    awaitPromise: true,
    userGesture: true
  });
  const change = (id, value, event = 'change') => ev(
      '(()=>{const e=document.getElementById(' + JSON.stringify(id) + ');e.value=' + JSON.stringify(value) +
      ';e.dispatchEvent(new Event(' + JSON.stringify(event) + '))})()');
  const key = (key, code) => call('Input.dispatchKeyEvent', {type: 'keyDown', key, code});
  try {
    await browser.size(1400, 900);
    await browser.load(url);
    await call('Page.bringToFront');
    await wait(
        () => ev('document.body.dataset.ready==="true" && movie.readyState>=2 && exact.naturalWidth===640'),
        'Reference or native frame view failed to open');
    requireValue(
        (await state()).frame === 696 && (await state()).response === null, 'First viewing not neutral');
    await press('#play');
    await wait(async () => (await state()).frame >= 700, 'PTS playback did not advance');
    await key(' ', 'Space');
    requireValue(!(await state()).playing, 'Keyboard pause failed');
    let f = (await state()).frame;
    await key('ArrowRight', 'ArrowRight');
    requireValue((await state()).frame === f + 1, 'Frame step failed');
    await change('loop', 'clean');
    await change('speed', '.25');
    await press('#play');
    await wait(async () => (await state()).frame > 708, 'Quarter-speed loop failed');
    await press('#play');
    await change('scrub', 778, 'input');
    await press('#play');
    await wait(async () => (await state()).frame < 716, 'Clean loop escaped window');
    await press('#play');
    await press('[data-tab=compare]');
    await change('slot', 'empty');
    requireValue(
        await ev('!empty.hidden && empty.textContent==="No provider take"'), 'Missing candidate claimed');
    await change('slot', 'reverse');
    await press('#faultJump');
    requireValue(
        (await state()).frame === 732 &&
            await ev('document.getElementById("boardFrame").getAttribute("src")==="reference/743.png"'),
        'Virtual reversal did not use the mapped original picture');
    await change('slot', 'replay');
    await press('#blink');
    requireValue((await state()).blink, 'Blink unavailable');
    await change('speed', '1');
    await press('#joinPreview');
    await wait(async () => {
      const s = await state();
      return s.frame >= 710 && s.substitution === 'replay'
    }, 'Virtual substitution failed');
    requireValue(
        await ev(
            'document.getElementById(\'origin\').textContent.includes("Local reference replay") && !movie.muted'),
        'Replay provenance or original sound lost');
    await press('#restore');
    requireValue((await state()).substitution === null, 'Restore failed');
    await press('[data-tab=inspect]');
    await change('scrub', 768, 'input');
    await press('#guideToggle');
    await press('#maskToggle');
    await press('#native');
    await wait(
        () => ev(
            'document.getElementById("guides").querySelectorAll(".marker").length>0 && document.getElementById("guides").querySelector("img")?.naturalWidth===640'),
        'Checkpoint guides unavailable');
    await ev('document.querySelector("#unsafe").parentElement.open=true');
    await press('#unsafe');
    await wait(() => ev('far.naturalWidth===640'), 'Native unsafe diagnostic unavailable');
    await press('[data-tab=decide]');
    await change('markEnd', 770);
    await change('reason', 'Synthetic QA observation');
    await press('#mark');
    requireValue((await state()).marks === 1, 'Mark not saved');
    await press('#marks .note button:last-child');
    await change('reason', 'Synthetic revision');
    await press('#mark');
    requireValue(await ev('marks.textContent.includes("Synthetic revision")'), 'Revise failed');
    await browser.load(url);
    await press('[data-tab=decide]');
    await press('#reopen');
    requireValue((await state()).marks === 1, 'Reopen failed');
    await press('#marks .note button');
    requireValue((await state()).frame === 768, 'Saved locator shifted');
    await press('#undo');
    requireValue(await ev('marks.textContent.includes("Synthetic QA observation")'), 'Undo revision failed');
    await press('#undo');
    requireValue((await state()).marks === 0, 'Undo mark failed');
    await browser.size(390, 844);
    for (const panel of ['watch', 'compare', 'inspect', 'findings', 'decide']) {
      await press('[data-tab=' + panel + ']');
      requireValue(
          await ev('document.documentElement.scrollWidth<=innerWidth'), 'Horizontal overflow on ' + panel);
    }
    await press('[data-tab=watch]');
    await press('#skip');
    requireValue((await state()).response.skipped, 'Skip failed');
    await press('[data-tab=decide]');
    await press('#undo');
    await press('[data-tab=watch]');
    requireValue((await state()).response === null, 'Response remained after undo');
    await ev(
        'localStorage.removeItem(\'ferry-motion-review.v1.\'+window.motionCase.reviewKey);localStorage.setItem(\'ferry-motion-review.v1\',\'different-edition\')');
    await browser.load(url);
    requireValue(
        (await state()).marks === 0 && (await state()).response === null &&
            await ev('notice.textContent.includes("different media")'),
        'Stale decisions carried over');
    console.log(
        'Offline Chrome passed at 1400px and 390px: unmarked viewing, timestamp playback, ¼ speed, clean loop, keys, split/blink, both joins, native guides, explicit diagnostic, local save/revise/reopen/undo. Test observations stayed in the disposable profile.');
  } finally {
    browser.close()
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1
});
