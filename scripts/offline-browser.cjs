const {spawn} = require('node:child_process'), fs = require('node:fs'), path = require('node:path'),
      os = require('node:os');
async function offlineBrowser(localPort) {
  if (localPort!==undefined && (!Number.isInteger(localPort)||localPort<1||localPort>65535))
    throw Error('Invalid local port');
  const origin=localPort===undefined?null:'http://127.0.0.1:'+localPort;
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'tomoe-visual-chrome-'));
  const chrome = spawn(
      '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
      [
        '--headless', '--disable-gpu', '--disable-extensions', '--disable-background-networking',
        '--disable-component-update', '--no-first-run', '--disable-sync',
        origin ? '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1' : '--host-resolver-rules=MAP * ~NOTFOUND',
        '--user-data-dir=' + profile, '--remote-debugging-pipe',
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
      if (m.method === 'Network.requestWillBeSent' && /^https?:/.test(m.params.request.url) &&
          new URL(m.params.request.url).origin!==origin) external++;
      if (m.method === 'Fetch.requestPaused') {
        const ok=new URL(m.params.request.url).origin===origin;
        void rpc(ok?'Fetch.continueRequest':'Fetch.failRequest',
                 ok?{requestId:m.params.requestId}:{requestId:m.params.requestId,errorReason:'BlockedByClient'},sid);
      }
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
    await call(
        'Emulation.setDeviceMetricsOverride', {width: w, height: h, deviceScaleFactor: 1, mobile: false})
  }
  async function scan() {
    if (!await evalJs(
            'Array.from(document.images).every(i=>i.complete&&i.naturalWidth>0)&&document.documentElement.scrollWidth<=innerWidth'))
      throw Error('Image or horizontal overflow');
  }
  const watchdog = setTimeout(() => chrome.kill(), 60000);
  const t = await rpc('Target.createTarget', {url: 'about:blank'});
  sid = (await rpc('Target.attachToTarget', {targetId: t.targetId, flatten: true})).sessionId;
  await call('Page.enable');
  await call('Network.enable');
  if(origin) await call('Fetch.enable',{patterns:[{urlPattern:'*'}]});
  else await call(
      'Network.emulateNetworkConditions',
      {offline: true, latency: 0, downloadThroughput: 0, uploadThroughput: 0});
  return {
    call,
    evalJs,
    load,
    size,
    scan,
    close() {
      clearTimeout(watchdog);
      chrome.kill();
      if (external) throw Error('External page request');
    }
  };
}
module.exports = {offlineBrowser};
