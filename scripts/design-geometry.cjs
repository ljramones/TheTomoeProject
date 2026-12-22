'use strict';
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm'),
      assert = require('node:assert/strict');
const ctx = vm.createContext({});
const root = path.join(__dirname, '../src/main/resources/tomoe');
for (const file of ['direction/raster.js', 'design/studies.js'])
  vm.runInContext(fs.readFileSync(path.join(root, file), 'utf8'), ctx);
const marks = vm.runInContext('Studies.landmarks', ctx);
function check(p) {
  assert(Math.abs(p.paw[1] - p.foot[1]) < 1e-8, 'Ground plane');
  assert(p.figureEye[1] > p.crown[1] && p.figureEye[1] < p.animalEye[1], 'Eyeline');
  assert(p.shoulder[1] < p.paw[1] && p.muzzle[1] > p.shoulder[1], 'Shoulder landmark');
  const ratio = (p.paw[1] - p.shoulder[1]) / (p.foot[1] - p.crown[1]);
  assert(Math.abs(ratio - p.h / 1.68) < .012, 'Projection tolerance');
}
for (const scale of ['low', 'high']) {
  for (const camera of ['staging', 'shot']) {
    const p = marks({spacing: 'near', scale}, camera);
    check(p);
    assert.throws(() => check({...p, paw: [p.paw[0], p.paw[1] + 1]}));
    check(p);
    const apart = marks({spacing: 'apart', scale}, camera);
    assert.deepEqual(apart.figureEye, p.figureEye);
    assert(apart.muzzle[0] > p.muzzle[0]);
  }
  const extent = c => {
    const p = marks({spacing: 'near', scale}, c);
    return p.foot[1] - p.crown[1]
  };
  assert(extent('shot') < extent('staging'));
}
console.log('Ground, scale, eyeline, distance, broken ground and repair passed.');

const setting = vm.runInContext('Studies.settingProjection', ctx);
const side = view => setting(view)([1.2, 0, 0])[0] - setting(view)([-1.2, 0, 0])[0];
assert(side('approach') > 0 && side('reverse') < 0 && side('plan') > 0);
