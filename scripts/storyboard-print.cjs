const fs = require('node:fs'), {pathToFileURL} = require('node:url');
const {offlineBrowser} = require('./offline-browser.cjs');
(async () => {
  const browser = await offlineBrowser();
  try {
    await browser.load(pathToFileURL(process.argv[2]).href);
    if (!await browser.evalJs('Promise.all([...document.images].map(i=>i.decode())).then(()=>true)'))
      throw Error('Print panel failed to load');
    await browser.scan();
    const result = await browser.call('Page.printToPDF', {printBackground: true, preferCSSPageSize: true});
    fs.writeFileSync(process.argv[3], Buffer.from(result.data, 'base64'), {mode: 0o600});
  } finally {
    browser.close();
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
