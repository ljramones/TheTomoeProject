const fs = require('node:fs'), path = require('node:path');
const {fileURLToPath, pathToFileURL} = require('node:url');
const {execFileSync} = require('node:child_process');
const {offlineBrowser} = require('./offline-browser.cjs');
const base = path.resolve(process.argv[2]), out = path.join(base, 'previews');
fs.mkdirSync(out, {recursive: true});

(async () => {
  const browser = await offlineBrowser();
  const {call, evalJs, load, size, scan} = browser;
  try {
    for (const folder of ['author', 'handoff']) {
      for (const name of fs.readdirSync(path.join(base, folder)).filter(n => n.endsWith('.html'))) {
        const file = path.join(base, folder, name);
        await size(1360, 1000);
        await load(pathToFileURL(file).href);
        await scan();
        for (const link of await evalJs('Array.from(document.links, a => a.href)')) {
          const url = new URL(link);
          if (url.protocol !== 'file:' || !fs.existsSync(fileURLToPath(url)))
            throw Error('Broken local link');
          if (url.hash &&
              !fs.readFileSync(fileURLToPath(url), 'utf8').includes('id="' + url.hash.slice(1) + '"'))
            throw Error('Broken scene anchor');
        }
        if (folder === 'author' && ['index.html', 'compare.html'].includes(name)) {
          const image = await call('Page.captureScreenshot', {format: 'png'});
          fs.writeFileSync(
              path.join(out, name === 'index.html' ? 'screenplay.png' : 'comparison.png'),
              Buffer.from(image.data, 'base64'));
        }
        await size(390, 844);
        await scan();
        if (folder === 'author' && name === 'index.html') {
          const widths = await evalJs(`(() => {const d=document.querySelector('.speech p');if(!d)return true;
            const old=d.textContent;d.textContent=('Êtes-vous là? '+old+' ').repeat(30);
            const fits=document.documentElement.scrollWidth<=innerWidth;d.textContent=old;return fits})()`);
          if (!widths) throw Error('Dialogue overflow');
        }
        if (name === 'index.html') {
          await call('Emulation.setEmulatedMedia', {media: 'print'});
          const pdf = await call(
              'Page.printToPDF',
              {preferCSSPageSize: true, printBackground: true, displayHeaderFooter: false});
          const dest = path.join(out, folder === 'author' ? 'screenplay.pdf' : 'handoff.pdf');
          fs.writeFileSync(dest, Buffer.from(pdf.data, 'base64'));
          const pages = execFileSync('pdftotext', ['-layout', dest, '-'], {encoding: 'utf8'}).split('\f');
          const cues = await evalJs(
              'Array.from(document.querySelectorAll(\'.speech\'),s=>[s.querySelector(\'b\').textContent,s.querySelector(\'p\').textContent])');
          const normalized = pages.map(p => p.replace(/\s+/g, ' '));
          for (const [speaker, dialogue] of cues) {
            const opening = dialogue.trim().split(/\s+/).slice(0, 5).join(' ');
            if (!normalized.some(p => p.includes(speaker + ' ' + opening)))
              throw Error('Cue separated from dialogue');
          }
          if (folder === 'handoff' && /Vale|cobalt-sparrow|private-face|pS6/.test(pages.join('')))
            throw Error('Private content in restricted print');
          await call('Emulation.setEmulatedMedia', {media: 'screen'});
        }
      }
    }
  } finally {
    browser.close()
  }
  console.log(
      'Verified local links, images, laptop and narrow pages, long dialogue and print. Saved previews and PDFs.');
})().catch(e => {
  console.error(e.message);
  process.exitCode = 1
});
