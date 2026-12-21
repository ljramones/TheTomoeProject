'use strict';
// CPU triangle rasterizer. The editor works directly from a file URL, including in offline Chrome.
const Raster = (() => {
  const add = (a, b) => a.map((x, i) => x + b[i]), sub = (a, b) => a.map((x, i) => x - b[i]),
        mul = (a, s) => a.map(x => x * s);
  const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  const unit = a => mul(a, 1 / (Math.hypot(...a) || 1)), mix = (a, b, t) => add(mul(a, 1 - t), mul(b, t));
  const vec = (m, v) => [0, 1, 2].map(i => m[3 + i] * v[0] + m[6 + i] * v[1] + m[9 + i] * v[2]);
  const point = (m, v) => add(m.slice(0, 3), vec(m, v));
  const child = (m, n) =>
      [...point(m, n.slice(0, 3)), ...vec(m, n.slice(3, 6)), ...vec(m, n.slice(6, 9)),
       ...vec(m, n.slice(9, 12))];
  function lens(cam) {
    const eye = cam.slice(0, 3), f = unit(sub(cam.slice(3, 6), eye)), r = unit(cross(f, [0, 1, 0])),
          u = cross(r, f);
    const scale = 1 / Math.tan(cam[6] * Math.PI / 360);
    const aspect = cam[7] || 16 / 9;
    return {
      eye,
      f,
      r,
      u,
      scale,
      aspect,
      project(p) {
        const d = sub(p, eye), z = dot(d, f);
        return [dot(d, r) * scale / (aspect * z), dot(d, u) * scale / z, z]
      }
    };
  }
  const pack = (r, g, b) => (255 << 24) | ((b & 255) << 16) | ((g & 255) << 8) | (r & 255);
  const light = unit([-.38, .82, .42]);
  function shade(base, sun, dark) {
    const l = dark ? .43 + Math.floor(sun * 3) * .12 : .68 + .32 * sun;
    return pack(
        Math.min(255, base[0] * l * (dark ? .85 : 1.08)), Math.min(255, base[1] * l),
        Math.min(255, base[2] * l * (dark ? 1.10 : 1.01)))
  }
  const palettes = new WeakMap(), backgrounds = new WeakMap();
  function palette(data) {
    if (!palettes.has(data)) {
      const p = {};
      for (const [k, s] of Object.entries(data.palette)) {
        const n = parseInt(s.slice(1), 16);
        p[k] = [n >> 16, (n >> 8) & 255, n & 255];
      }
      palettes.set(data, p)
    }
    return palettes.get(data)
  }
  function scenery(pixels, depth, w, h, view, dark) {
    // Directional sky and a level water plane, shaded in world coordinates. All treatments share the same
    // moon.
    const [ox, oy, oz] = view.eye, ia = view.aspect / view.scale, ib = 1 / view.scale;
    for (let x = 0; x < w; x++) {
      const nx = ((x + .5) * 2 / w - 1) * ia, ax = view.f[0] + view.r[0] * nx,
            ay = view.f[1] + view.r[1] * nx, az = view.f[2] + view.r[2] * nx;
      const bearing = Math.atan2(ax, -az);
      const ridge =
          .033 + .024 * Math.sin(bearing * 7) + .015 * Math.cos(bearing * 15) + .004 * Math.sin(bearing * 63);
      const far = .065 + .025 * Math.cos(bearing * 8) + .012 * Math.sin(bearing * 19);
      for (let y = 0; y < h; y++) {
        const ny = (1 - (y + .5) * 2 / h) * ib, dy = ay + view.u[1] * ny, dx = ax + view.u[0] * ny,
              dz = az + view.u[2] * ny;
        const grain = ((x * 13 + y * 7 + (x * y) % 17) % 13 - 6) * .23;
        let r, g, b;
        if (dy < -.012) {
          depth[y * w + x] = -oy / dy;
          const dist = -oy / dy, wx = ox + dx * dist, wz = oz + dz * dist;
          const wave = Math.sin(wz * 12 + Math.sin(wx * 1.3) * 1.6) + Math.sin(wz * 31 + wx * 2.4) * .36;
          const glint = wave > 1.00 ? 8 + 7 * Math.cos(wx * .5) : 0;
          r = 49 + wave * 2.7 + glint;
          g = 77 + wave * 3.9 + glint;
          b = 86 + wave * 3.7 + glint;
        } else if (dy < ridge) {
          r = 46;
          g = 66;
          b = 71
        } else if (dy < far) {
          r = 70;
          g = 89;
          b = 95
        } else {
          const height = Math.min(.9, Math.max(0, dy)), moon = Math.hypot(dx + .40, dz + .92, dy - .105);
          r = 111 - 76 * height;
          g = 137 - 81 * height;
          b = 146 - 75 * height;
          if (moon < .046) {
            r = 227;
            g = 222;
            b = 187
          } else if (height > .14 && ((x * 71 + y * 173) % 4177 === 3)) {
            r += 51;
            g += 47;
            b += 39
          }
        }
        if (dark) {
          r = r * .65;
          g = g * .73;
          b = b * .85
        }
        pixels[y * w + x] = pack(r + grain, g + grain, b + grain);
      }
    }
  }
  function draw(canvas, data, cut, frame, cam, options = {}) {
    const w = canvas.width, h = canvas.height, ctx = canvas.getContext('2d', {alpha: false}),
          im = ctx.createImageData(w, h), pix = new Uint32Array(im.data.buffer),
          depth = new Float64Array(w * h).fill(Infinity), ids = new Int16Array(w * h);
    const view = lens(cam), dark = options.style === 'Dark Seinen', pal = palette(data),
          mode = options.mode || 'Safe';
    let cached = backgrounds.get(canvas), key = JSON.stringify([cam, dark, w, h]);
    if (cached?.key === key) {
      pix.set(cached.pixels);
      depth.set(cached.depth);
    } else {
      scenery(pix, depth, w, h, view, dark);
      backgrounds.set(canvas, {key, pixels: pix.slice(), depth: depth.slice()})
    }
    const mats = {}, names = {}, world = {}, list = cut.nodes.slice(), anchors = frame.anchors;
    const variant = frame.variants?.[mode] || {};
    for (const id of Object.keys(variant))
      if (cut.variantNodes[id]) list.push(cut.variantNodes[id]);
    let mirrorMask = null, reflectedDepth = null;
    function tri(a, b, c, ink, id) {
      const ax = (a[0] + 1) * w / 2, ay = (1 - a[1]) * h / 2, bx = (b[0] + 1) * w / 2,
            by = (1 - b[1]) * h / 2, cx = (c[0] + 1) * w / 2, cy = (1 - c[1]) * h / 2;
      const det = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
      if (Math.abs(det) < .00001) return;
      const x0 = Math.max(0, Math.floor(Math.min(ax, bx, cx))),
            x1 = Math.min(w - 1, Math.ceil(Math.max(ax, bx, cx)));
      const y0 = Math.max(0, Math.floor(Math.min(ay, by, cy))),
            y1 = Math.min(h - 1, Math.ceil(Math.max(ay, by, cy)));
      for (let y = y0; y <= y1; y++)
        for (let x = x0; x <= x1; x++) {
          const u = ((by - cy) * (x + .5 - cx) + (cx - bx) * (y + .5 - cy)) / det,
                v = ((cy - ay) * (x + .5 - cx) + (ax - cx) * (y + .5 - cy)) / det, e = 1 - u - v;
          if (u < 0 || v < 0 || e < 0) continue;
          const i = y * w + x, z = 1 / (u / a[2] + v / b[2] + e / c[2]);
          if (mirrorMask) {
            if (mirrorMask[i] && z < reflectedDepth[i]) {
              pix[i] = ink;
              reflectedDepth[i] = z;
              ids[i] = id
            }
          } else if (z < depth[i]) {
            pix[i] = ink;
            depth[i] = z;
            ids[i] = id
          }
        }
    }
    const label = n => n.id === 'p.face' ? 'concealedFace' :
        n.id.startsWith('p.eye')         ? 'concealedEye' :
                                           n.material;
    for (const n of list) {
      let local = variant[n.id] || frame.moves[n.id] || n.pose;
      const p = n.parent ? child(world[n.parent], local) : local.slice();
      world[n.id] = p;
      if (!n.mesh) continue;
      const key = label(n), id = mats[key] ?? (mats[key] = Object.keys(mats).length + 1);
      names[id] = n.material;
      const mesh = data.meshes[n.mesh], verts = mesh.v.map(v => point(p, v)),
            projected = verts.map(v => view.project(v));
      for (const [ia, ib, ic] of mesh.t) {
        const a = projected[ia], b = projected[ib], c = projected[ic];
        if (Math.min(a[2], b[2], c[2]) < .065) continue;
        const normal = unit(cross(sub(verts[ib], verts[ia]), sub(verts[ic], verts[ia])));
        tri(a, b, c, shade(pal[n.material], Math.abs(dot(normal, light)), dark), id);
      }
    }
    if (mode === 'Planar mirror' && mats.mirror) {
      mirrorMask = ids.map(id => id === mats.mirror ? 1 : 0);
      reflectedDepth = new Float64Array(w * h).fill(Infinity);
      const plane = world['inspection.mirror'][2] + .0125;
      for (const n of list) {
        if (!n.mesh || n.material === 'mirror') continue;
        const mesh = data.meshes[n.mesh], verts = mesh.v.map(v => point(world[n.id], v));
        const projected = verts.map(v => view.project([v[0], v[1], 2 * plane - v[2]]));
        for (const [ia, ib, ic] of mesh.t) {
          const a = projected[ia], b = projected[ib], c = projected[ic];
          if (Math.min(a[2], b[2], c[2]) < .065) continue;
          const normal = unit(cross(sub(verts[ib], verts[ia]), sub(verts[ic], verts[ia])));
          tri(a, b, c, shade(pal[n.material], Math.abs(dot(normal, light)), dark), mats[label(n)]);
        }
      }
    }
    // Draw contours only at visible material boundaries. Hidden meshes contribute no ink.
    const stride = options.ink === 'bold' ? 2 : 1;
    for (let y = 1; y < h - 1; y++)
      for (let x = stride; x < w - stride; x++) {
        const i = y * w + x, id = ids[i];
        if (!id) continue;
        if ((ids[i - stride] !== id || ids[i - w] !== id) && (!dark || (x + y) % 7 > 1)) {
          const c = pix[i], k = dark ? .55 : .78;
          pix[i] = pack((c & 255) * k, ((c >> 8) & 255) * k, ((c >> 16) & 255) * k);
        }
      }
    ctx.putImageData(im, 0, 0);
    function screen(v) {
      const [x, y, z] = view.project(v);
      return [(x + 1) * w / 2, (1 - y) * h / 2, z]
    }
    function line(a, b, color, dash = []) {
      a = screen(a);
      b = screen(b);
      if (Math.min(a[2], b[2]) < .08) return;
      ctx.save();
      ctx.strokeStyle = color;
      ctx.lineWidth = 1.5;
      ctx.setLineDash(dash);
      ctx.beginPath();
      ctx.moveTo(...a.slice(0, 2));
      ctx.lineTo(...b.slice(0, 2));
      ctx.stroke();
      ctx.restore()
    }
    if (options.guides) {
      const shotCam = options.shotCam, eye = shotCam.slice(0, 3), aim = shotCam.slice(3, 6);
      line(anchors[1], anchors[2], '#f0c27e', [4, 4]);
      line(anchors[1], anchors[3], '#b38983', [2, 5]);
      line(add(frame.deck, [-2.5, .08, 0]), add(frame.deck, [2.5, .08, 0]), '#9cb6a8', [6, 4]);
      if (options.inspection) {
        const cv = lens(shotCam), dist = 1.4, sy = dist / cv.scale, sx = sy * cv.aspect;
        const corners = [[-1, -1], [1, -1], [1, 1], [-1, 1]].map(
            ([a, b]) => add(eye, add(mul(cv.f, dist), add(mul(cv.r, a * sx), mul(cv.u, b * sy)))));
        corners.forEach((p, i) => {
          line(eye, p, '#c7b080');
          line(p, corners[(i + 1) % 4], '#c7b080')
        });
        const path = options.path || [];
        for (let i = 1; i < path.length; i++) line(path[i - 1], path[i], '#d3b883', [3, 2]);
        const base = add(frame.deck, [2.2, .35, 0]), north = add(base, [0, 0, -.85]);
        line(base, north, '#d4dcca');
        const [x, y, z] = screen(north);
        if (z > .1) {
          ctx.fillStyle = '#edf1dd';
          ctx.font = 'bold 12px monospace';
          ctx.fillText('N ↑', x, y)
        }
      }
    }
    let facePixels = 0;
    for (const id of ids)
      if (id === mats.concealedFace || id === mats.concealedEye) facePixels++;
    return {project: v => view.project(v), screen, world, facePixels};
  }
  return {draw, lens, add, sub, mul, mix};
})();
