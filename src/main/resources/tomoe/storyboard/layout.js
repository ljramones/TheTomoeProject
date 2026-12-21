/* The player and the local exporter execute this same frame edit. */
(function(global) {
'use strict';
function assemble(e, draft = {}) {
  const fps = e.fps[0] / e.fps[1], clips = [], issues = [], seen = new Set();
  const scenes = [...new Set(e.blocks.map(b => b.scene))];
  const byScene = Object.fromEntries(scenes.map(s => [s, e.blocks.find(b => b.scene === s)]));
  const testimony = draft.testimony || 'original', fault = draft.fault || 'safe', holds = draft.holds || {};
  if (!['original', 'one', 'two', 'after-dawn'].includes(testimony) ||
      (fault !== 'safe' && !Object.hasOwn(e.diagnostics, fault)))
    throw Error('Unknown edit');
  if (draft.omitDusk !== undefined && typeof draft.omitDusk !== 'boolean') throw Error('Invalid setup edit');
  const order = scenes.filter(s => !(s === 'dusk' && draft.omitDusk));
  if (testimony === 'after-dawn') {
    order.splice(order.indexOf('account'), 1);
    order.push('account');
  }
  let frame = 0, br = 0;
  const flagged = (at, reason, fix) => issues.push({frame: at, reason, fix});
  for (const [k, v] of Object.entries(holds))
    if (!e.panels.some(p => p.id === k) || !Number.isInteger(v) || Math.abs(v) > Math.round(fps * 5))
      throw Error('Invalid panel duration');
  for (const scene of order) {
    const b = byScene[scene];
    const ep = scene === 'account' && testimony !== 'original' ? (testimony === 'one' ? 1 : 2) : b.ep;
    for (const dep of e.dependencies[scene] || [])
      if (!dep.any.some(beat => seen.has(beat)))
        flagged(frame, dep.reason, 'Restore the earlier supporting beat.');
    seen.add(b.beat);
    for (const panel of e.panels.filter(p => e.shots.find(s => s.id === p.shot).scene === scene)) {
      const lo = panel.frame, hi = panel.end;
      let last = hi;
      const extra = holds[panel.id] || 0;
      if (extra) {
        const still = ['say', 'ask', 'still', 'door', 'latch'].includes(panel.key);
        const inLine = e.captions.some(c => c.start < hi && c.end > hi + Math.min(0, extra));
        if (!still || hi + extra <= lo || inLine) {
          flagged(
              frame, 'This edit would cut locked action, a clue or a spoken line.',
              'Restore the panel duration or extend an approved resting pose.');
        } else if (extra < 0)
          last += extra;
      }
      clips.push({
        start: frame,
        end: frame + last - lo,
        src: lo,
        stop: last,
        hold: false,
        ep,
        panel: panel.id,
        scene
      });
      frame += last - lo;
      if (extra > 0 && ['say', 'ask', 'still', 'door', 'latch'].includes(panel.key)) {
        clips.push({
          start: frame,
          end: frame + extra,
          src: hi - 1,
          stop: hi,
          hold: true,
          ep,
          panel: panel.id,
          scene
        });
        frame += extra;
      }
    }
    if (ep === 1) br = frame;
  }
  if (fault !== 'safe') {
    const d = e.diagnostics[fault], source = e.ranges.crossing + d.at,
          found = clips.find(c => !c.hold && c.src <= source && source < c.stop);
    flagged(found ? found.start + source - found.src : 0, d.reason, d.fix);
  }
  return {clips, issues, frames: frame, br, gap: e.ranges['1'].gap + e.ranges['1'].end - br};
}
function at(layout, f) {
  return layout.clips.find(c => c.start <= f && f < c.end) || layout.clips.at(-1);
}
function source(layout, f) {
  const c = at(layout, f);
  return c.hold ? c.src : c.src + f - c.start;
}
function locate(layout, f) {
  const c = layout.clips.find(c => !c.hold && c.src <= f && f < c.stop);
  return c ? c.start + f - c.src : null;
}
const api = {
  assemble,
  at,
  source,
  locate
};
if (typeof module === 'object')
  module.exports = api;
else
  global.EditClock = api;
})(globalThis);
