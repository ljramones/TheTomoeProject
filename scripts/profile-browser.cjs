// Verify only a fresh invented profile server. No private session is accepted.
'use strict';
const {offlineBrowser} = require('./offline-browser.cjs'), assert = require('node:assert/strict');
(async () => {
  const url = new URL(process.argv[2]);
  assert(url.protocol === 'http:' && url.hostname === '127.0.0.1' && url.port);
  assert.equal(await (await fetch(new URL('mode', url), {redirect: 'error'})).json(), 'invented');
  const b = await offlineBrowser(+url.port), js = b.evalJs;
  const wait = async expr => {
    for (let i = 0; i < 100; i++) {
      if (await js(expr)) return;
      await new Promise(r => setTimeout(r, 50))
    }
    throw Error('Profile transition unavailable')
  };
  try {
    await b.size(1440, 900);
    await b.load(url.href);
    await wait('document.getElementById(\'name\').textContent===\'Mira Vale\'');
    assert(await js(
        'document.querySelector(\'#portrait strong\').textContent===\'Portrait pending.\' && document.images.length===0'));
    await js(
        'document.getElementById(\'moment\').value=\'lamp\';document.getElementById(\'resolve\').click()');
    await wait('document.getElementById(\'time\').textContent.includes(\'age 12\')');
    await js('document.querySelector(\'#description button\').click()');
    assert(await js('document.querySelector(\'#claims details[open]\')!==null'));
    await js(
        'document.getElementById(\'other\').value=\'market\';document.getElementById(\'compare\').click()');
    await wait('document.getElementById(\'changes\').textContent.includes(\'Compared baseline 20\')');
    await js(
        'document.getElementById(\'brief\').value=\'Keep the local study at eye level.\';document.getElementById(\'saveBrief\').click()');
    await wait('!document.getElementById(\'apply\').disabled');
    await js(
        'document.getElementById(\'reason\').value=\'Invented browser verification\';document.getElementById(\'apply\').click()');
    await wait('document.getElementById(\'status\').textContent===\'Change recorded.\'');
    await b.load(url.href);
    await wait('document.querySelector(\'#description button\')!==null');
    await js(
        'document.getElementById(\'moment\').value=\'lamp\';document.getElementById(\'resolve\').click()');
    await wait('document.getElementById(\'brief\').value===\'Keep the local study at eye level.\'');
    await js('document.getElementById(\'person\').focus()');
    await b.call('Input.dispatchKeyEvent', {type: 'keyDown', key: 'Tab', windowsVirtualKeyCode: 9});
    await b.call('Input.dispatchKeyEvent', {type: 'keyUp', key: 'Tab', windowsVirtualKeyCode: 9});
    assert(await js('document.activeElement.id===\'moment\''));
    await b.size(360, 780);
    await b.scan();
    await b.call('Emulation.setPageScaleFactor', {pageScaleFactor: 1.5});
    await b.scan();
    console.log(
        'Invented profile, pending portrait, exact evidence, moment comparison, preview, save/reopen, keyboard and narrow layout passed.');
  } finally {
    b.close()
  }
})().catch(e => {
  console.error(e.message);
  process.exitCode = 1
});
