const fs = require('node:fs'), path = require('node:path'), {pathToFileURL} = require('node:url');
const {offlineBrowser} = require('./offline-browser.cjs');
if (process.argv.length !== 3) throw Error('Usage: node scripts/visual-bible-browser.cjs DEMO');
const base = path.resolve(process.argv[2]);
(async () => {
  const browser = await offlineBrowser();
  const {call, evalJs, load, size, scan} = browser;
  try {
    for (const folder of ['author', 'director', 'minimal'])
      for (const filename of fs.readdirSync(path.join(base, folder)).filter(p => p.endsWith('.html'))) {
        const url = pathToFileURL(path.join(base, folder, filename)).href;
        await size(1280, 900);
        await load(url);
        await scan();
        const links = await evalJs('Array.from(document.querySelectorAll("a[href]"),x=>x.href)');
        for (const href of links) {
          const u = new URL(href);
          if (u.protocol !== 'file:' || !fs.existsSync(require('node:url').fileURLToPath(u)))
            throw Error('Dead link');
          if (u.hash) {
            const doc = fs.readFileSync(require('node:url').fileURLToPath(u), 'utf8');
            if (!doc.includes('id="' + u.hash.slice(1) + '"') &&
                !doc.includes('id=\'' + u.hash.slice(1) + '\'') &&
                !doc.includes('id=' + u.hash.slice(1) + '>'))
              throw Error('Dead anchor ' + href);
          }
        }
        if (filename === 'index.html' && folder !== 'minimal') {
          const snap = await call('Page.captureScreenshot', {format: 'png'});
          fs.writeFileSync(
              path.join(base, folder + '-preview.png'), Buffer.from(snap.data, 'base64'), {flag: 'wx'});
          await call('Input.dispatchKeyEvent', {type: 'keyDown', key: 'Tab', windowsVirtualKeyCode: 9});
          await call('Input.dispatchKeyEvent', {type: 'keyUp', key: 'Tab', windowsVirtualKeyCode: 9});
          if (folder === 'author' && !await evalJs('document.activeElement.tagName==="A"'))
            throw Error('Tab focus');
        }
        await size(390, 844);
        await scan();
        if (filename === 'index.html') {
          await size(1024, 800);
          await call('Emulation.setEmulatedMedia', {media: 'print'});
          const pdf = await call('Page.printToPDF', {printBackground: true, preferCSSPageSize: true});
          fs.writeFileSync(
              path.join(base, folder + '-print.pdf'), Buffer.from(pdf.data, 'base64'), {flag: 'wx'});
          await call('Emulation.setEmulatedMedia', {media: 'screen'})
        }
      }
  } finally {
    browser.close()
  }
  console.log('Verified laptop, narrow and print layouts offline.');
})().catch(e => {
  console.error(e.message);
  process.exitCode = 1
});
