// Exercise an invented, disposable author edition served on loopback.
'use strict';
const {offlineBrowser} = require('./offline-browser.cjs'), assert = require('node:assert/strict');
(async () => {
  const url = new URL(process.argv[2]);
  assert(url.protocol === 'http:' && url.hostname === '127.0.0.1' && url.port);
  const browser = await offlineBrowser(Number(url.port)), js = browser.evalJs;
  async function wait(expr) {
    for (let n = 0; n < 150; n++) {
      if (await js(expr)) return;
      await new Promise(resolve => setTimeout(resolve, 50));
    }
    throw Error('Expected author-book transition did not occur');
  }
  try {
    // Check mode using the local endpoint before opening a browser on any material.
    const state = await (await fetch(new URL('mode', url), {redirect: 'error'})).json();
    assert.equal(state, 'invented');
    await browser.size(1440, 900);
    await browser.load(url.href);
    await wait('document.querySelector(\'#pair svg\')');
    await browser.scan();
    const topics = {scale: 'shoulder', carry: 'attachment', surface: 'arrival', spacing: 'space'};
    for (const [key, heading] of Object.entries(topics)) {
      await js(`document.getElementById('key').value = ${JSON.stringify(key)};
                document.getElementById('key').dispatchEvent(new Event('change'))`);
      assert((await js("document.getElementById('question').textContent")).includes(heading));
    }
    assert(await js(`(() => {
      const detail = document.querySelector('#plates figure div > svg:nth-child(2)');
      const crop = detail.querySelector('svg');
      const box = crop.viewBox.baseVal;
      const bottom = new DOMPoint(box.x, box.y + box.height).matrixTransform(crop.getScreenCTM()).y;
      const caption = detail.querySelector('text:last-child').getBoundingClientRect();
      return box.height > 0 && getComputedStyle(crop).overflow === 'hidden' && bottom <= caption.top;
    })()`));
    assert(await js('document.querySelectorAll(\'#plates figure\').length>=6'));
    await js(
        'document.getElementById(\'compare\').click();document.querySelector(\'#alternatives button:last-child\').click()');
    assert(await js(
        'document.querySelector(\'#saved-pair svg\').innerHTML!==document.querySelector(\'#pair svg\').innerHTML'));
    await js('document.getElementById(\'save\').click()');
    await wait('document.getElementById(\'feedback\').textContent.includes(\'recorded\')');
    await browser.load(url.href);
    await wait(
        'document.querySelector(\'#alternatives button:last-child\')?.getAttribute(\'aria-pressed\')===\'true\'');
    await js('document.getElementById(\'restore\').click()');
    await wait(
        'document.querySelector(\'#alternatives button:first-child\')?.getAttribute(\'aria-pressed\')===\'true\'');
    await js('document.getElementById(\'camera\').focus()');
    await browser.call(
        'Input.dispatchKeyEvent', {type: 'keyDown', key: 'Tab', windowsVirtualKeyCode: 9});
    await browser.call('Input.dispatchKeyEvent', {type: 'keyUp', key: 'Tab', windowsVirtualKeyCode: 9});
    assert(await js('document.activeElement.id===\'look\''));
    await browser.size(360, 760);
    await browser.scan();
    await browser.call('Emulation.setPageScaleFactor', {pageScaleFactor: 1.5});
    await browser.scan();
    await browser.call('Emulation.setEmulatedMedia', {media: 'print'});
    assert(await js('getComputedStyle(document.querySelector(\'main\')).display===\'none\''));
    await js('window.print=()=>{};document.getElementById(\'print\').click()');
    await wait('document.body.classList.contains(\'printing\')');
    assert(await js(
        'getComputedStyle(document.querySelector(\'#decisions\')).breakBefore===\'page\' && getComputedStyle(document.querySelector(\'#evidence\')).display===\'none\''));
    console.log(
        'Invented author-book layout, comparison, restore, keyboard, zoom and print gates passed.');
  } finally {
    browser.close()
  }
})().catch(() => {
  console.error('Invented author-book browser verification failed.');
  process.exitCode = 1
});
