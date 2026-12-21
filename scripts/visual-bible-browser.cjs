const {spawn} = require('node:child_process'), fs = require('node:fs'), path = require('node:path'),
      os = require('node:os'), {pathToFileURL} = require('node:url');
if (process.argv.length !== 3) throw Error('Usage: node scripts/visual-bible-browser.cjs DEMO');
const base = path.resolve(process.argv[2]),
      profile = fs.mkdtempSync(path.join(os.tmpdir(), 'tomoe-visual-chrome-'));
const chrome = spawn(
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    [
      '--headless', '--disable-gpu', '--disable-extensions', '--disable-background-networking',
      '--disable-component-update', '--no-first-run', '--disable-sync',
      '--host-resolver-rules=MAP * ~NOTFOUND', '--user-data-dir=' + profile, '--remote-debugging-pipe',
      'about:blank'
    ],
    {stdio: ['ignore', 'ignore', 'pipe', 'pipe', 'pipe']});
const pending = new Map();
let seq = 0, buf = '', sid, external = 0;
chrome.stdio[4].on('data', b => {
  buf += b.toString();
  let n;
  while ((n = buf.indexOf('\0')) >= 0) {
    const m = JSON.parse(buf.slice(0, n));
    buf = buf.slice(n + 1);
    if (m.id) {
      const cb = pending.get(m.id);
      if (cb) {
        pending.delete(m.id);
        m.error ? cb[1](Error(m.error.message)) : cb[0](m.result)
      }
    }
    if (m.method === 'Network.requestWillBeSent' && /^https?:/.test(m.params.request.url)) external++;
  }
});
chrome.on('exit', () => {
  fs.rmSync(profile, {recursive: true, force: true});
  for (const c of pending.values()) c[1](Error('Chrome exited'));
  pending.clear()
});
function rpc(method, params = {}, sessionId) {
  return new Promise((a, b) => {
    const id = ++seq;
    pending.set(id, [a, b]);
    chrome.stdio[3].write(JSON.stringify({id, method, params, sessionId}) + '\0')
  })
}
const call = (m, p) => rpc(m, p, sid);
const evalJs = async (expression) =>
    (await call('Runtime.evaluate', {expression, returnByValue: true, awaitPromise: true})).result.value;
async function load(url) {
  await call('Page.navigate', {url});
  for (let n = 0; n < 100; n++) {
    if (await evalJs('location.href===' + JSON.stringify(url) + ' && document.readyState==="complete"'))
      return;
    await new Promise(r => setTimeout(r, 30));
  }
  throw Error('Page timed out')
}
async function size(w, h) {
  await call('Emulation.setDeviceMetricsOverride', {width: w, height: h, deviceScaleFactor: 1, mobile: false})
}
async function scan() {
  if (!await evalJs(
          'Array.from(document.images).every(i=>i.complete&&i.naturalWidth>0)&&document.documentElement.scrollWidth<=innerWidth'))
    throw Error('Image or horizontal overflow');
}
const watchdog = setTimeout(() => chrome.kill(), 60000);
(async () => {
  const t = await rpc('Target.createTarget', {url: 'about:blank'});
  sid = (await rpc('Target.attachToTarget', {targetId: t.targetId, flatten: true})).sessionId;
  await call('Page.enable');
  await call('Network.enable');
  await call(
      'Network.emulateNetworkConditions',
      {offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0});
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
              !doc.includes('id=\'' + u.hash.slice(1) + '\'') && !doc.includes('id=' + u.hash.slice(1) + '>'))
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
  if (external) throw Error('External page request');
  console.log(
      'Laptop / narrow layouts, keyboard focus, images, local links and anchors, print PDFs passed; zero HTTP page requests.');
})()
    .catch(e => {
      console.error(e.message);
      process.exitCode = 1
    })
    .finally(() => {
      clearTimeout(watchdog);
      chrome.kill();
    });
