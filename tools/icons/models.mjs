// The people: a large friendly head with eyes and a smile over the shoulders. h is measured from the middle of the head.
const PERSON = [-0.14, 0.04, 1.14];
const SHORT_HAIR = `
    float line = mix(-0.12, 0.235 + 0.05 * h.x, smoothstep(0.02, 0.20, h.z));
    float hair = max(ell(h - vec3(0, 0.035, -0.02), HEAD + 0.05), line - h.y);
    hair = smin(hair, ell(h - vec3(-0.06, 0.42, 0.12), vec3(0.36, 0.15, 0.30)), 0.08);
    r = U(r, vec2(hair * 0.85, INK));`;
// Under a cap: only what shows below it.
const CAPPED_HAIR = `
    float line = mix(-0.12, 0.30, smoothstep(0.0, 0.16, h.z));
    r = U(r, vec2(max(max(ell(h - vec3(0, 0.0, -0.02), HEAD + 0.045), line - h.y), h.y - 0.34) * 0.85, INK));`;
const LONG_HAIR = `
    float line = mix(-1.2, 0.27 - 0.75 * pow(abs(h.x + 0.05), 1.7), smoothstep(-0.02, 0.12, h.z));
    float hair = max(ell(h - vec3(0, 0.04, -0.03), HEAD + 0.065), line - h.y);
    hair = smin(hair, ell(h - vec3(0, -0.30, -0.20), vec3(0.54, 0.62, 0.26)), 0.10);
    vec3 lock = vec3(abs(h.x) - 0.47, h.y + 0.30, h.z - 0.02);
    hair = smin(hair, ell(lock, vec3(0.10, 0.42, 0.15)), 0.10);
    r = U(r, vec2(hair * 0.85, HAIR));`;
const TOPI = `
    vec3 c = h - vec3(0, 0.36, -0.03); c.yz = rot(-0.10) * c.yz;
    float side = length(c.xz / vec2(1.0, 0.96)) - 0.425 + 0.10 * max(c.y, 0.0);
    r = U(r, vec2(ext(side, c.y - 0.055, 0.155, 0.07) * 0.8, PEARL));
    r = U(r, vec2(ext(side - 0.008, c.y + 0.065, 0.022, 0.01) * 0.8, GOLD));`;
const SPORTS_CAP = `
    vec3 c = h - vec3(0, 0.25, -0.02);
    float dome = max(ell(c, vec3(0.50, 0.41, 0.49)), -c.y);
    r = U(r, vec2(dome * 0.85 - 0.008, EMERALD));
    vec3 v = c - vec3(0, 0.015, 0.42); v.yz = rot(0.14) * v.yz;
    float brim = length(v.xz / vec2(1.0, 0.98)) - 0.40;
    r = U(r, vec2(ext(brim, v.y + 0.30 * v.x * v.x, 0.024, 0.018) * 0.7, GOLD));
    r = U(r, vec2(sph(c - vec3(0, 0.41, 0), 0.045), GOLD));`;
// Tied up, with a bun above the back of the head.
const TIED_HAIR = `
    float line = mix(-0.20, 0.27 - 0.60 * pow(abs(h.x + 0.05), 1.7), smoothstep(-0.02, 0.14, h.z));
    float hair = max(ell(h - vec3(0, 0.04, -0.03), HEAD + 0.06), line - h.y);
    hair = smin(hair, sph(h - vec3(0.02, 0.60, -0.10), 0.19), 0.05);
    vec3 lock = vec3(abs(h.x) - 0.455, h.y + 0.10, h.z - 0.10);
    hair = smin(hair, ell(lock, vec3(0.045, 0.24, 0.07)), 0.06);
    r = U(r, vec2(hair * 0.85, HAIR));`;

function person({ shirt, hair, lashes = false, extra = '' }) {
  return `
    const vec3 HEAD = vec3(0.45, 0.49, 0.43);
    float b = max(ell(p - vec3(0, -0.98, 0), vec3(0.76, 0.56, 0.44)), -p.y - 0.92);
    vec2 r = vec2(b, ${shirt});
    r = U(r, vec2(cyl(p - vec3(0, -0.42, 0), 0.14, 0.15, 0.03), FACE));
    r = U(r, vec2(tor(p - vec3(0, -0.465, 0.02), 0.19, 0.045), ${shirt === 'PEARL' ? 'GOLD' : 'PEARL'}));
    vec3 h = p - vec3(0, 0.16, 0);
    float skull = ell(h, HEAD);
    vec2 cheek = vec2(abs(h.x) - 0.245, (h.y + 0.135) * 1.25);
    r = U(r, vec2(skull, h.z > 0.0 && length(cheek) < 0.072 ? SKIN : FACE));
    r = U(r, vec2(ell(vec3(abs(h.x) - 0.45, h.y + 0.03, h.z), vec3(0.055, 0.09, 0.06)), FACE));
    r = U(r, vec2(ell(h - vec3(0, -0.07, 0.43), vec3(0.035, 0.035, 0.04)), FACE));
    vec3 e = vec3(abs(h.x) - 0.155, h.y - 0.02, h.z - 0.395);
    r = U(r, vec2(ell(e, vec3(0.052, 0.074, 0.04)), INK));
    r = U(r, vec2(sph(vec3(abs(h.x + 0.014) - 0.155, h.y - 0.048, h.z - 0.432), 0.017), GLOW));
    // Brows, lashes and the smile lie on the skin.
    vec2 w = vec2(abs(h.x), h.y);
    float brow = seg2(w, vec2(0.10, 0.158), vec2(0.215, 0.150), 0.0);
    ${lashes ? 'brow = min(brow, seg2(w, vec2(0.195, 0.062), vec2(0.232, 0.092), 0.0));' : ''}
    r = U(r, vec2(h.z > 0.0 ? length(vec2(skull, brow)) - 0.014 : 1.0, INK));
    vec2 m = h.xy - vec2(0, -0.115);
    float an = clamp(atan(abs(m.x), -m.y), 0.0, 1.02);
    float smile = length(vec2(abs(m.x), m.y) - 0.155 * vec2(sin(an), -cos(an)));
    r = U(r, vec2(h.z > 0.0 ? length(vec2(skull, smile)) - 0.018 : 1.0, ${lashes ? 'ROSE' : 'INK'}));
    ${hair}${extra}
    return r;`;
}

/** The same person, smaller, behind an open book. */
function reader(figure) {
  return figure.replace('float b = max(', 'vec3 k = p; p = (p - vec3(0, 0.27, -0.10)) / 0.80;\n    float b = max(').replace(/return r;$/, `
    r.x *= 0.80;
    vec3 o = vec3(abs(k.x), k.y + 0.68, k.z - 0.52); o.yz = rot(-0.55) * o.yz;
    o.z += 0.10 * sin(min(o.x / 0.62, 1.0) * 3.14159) - 0.05;
    r = U(r, vec2(box(o - vec3(0.35, 0, 0), vec3(0.37, 0.29, 0.045), 0.02) * 0.75, GOLD));
    float text = abs(o.x - 0.35) < 0.24 && abs(mod(o.y + 0.045, 0.09) - 0.045) < 0.014 && abs(o.y) < 0.20 ? INK : PEARL;
    r = U(r, vec2(box(o - vec3(0.345, 0, 0.05), vec3(0.33, 0.255, 0.03), 0.02) * 0.75, text));
    return r;`);
}

// Every 3D icon of the app as a signed distance function. view: yaw, pitch (radians), zoom.
export const models = {
  logo: { view: [-0.16, 0.10, 0.92], glsl: `
    // H and N share their middle stem and stand inside a mihrab.
    vec2 q = p.xy - vec2(0.0, 0.10);
    float outer = arch2(q, 0.80, 0.62, 0.95);
    float ring = max(outer, -arch2(q, 0.66, 0.62, 1.2));
    vec2 r = vec2(ext(ring, p.z, 0.16, 0.05), GOLD);
    r = U(r, vec2(box(p - vec3(0.0, -0.88, 0.0), vec3(0.92, 0.075, 0.2), 0.05), GOLD));
    r = U(r, vec2(ext(outer + 0.07, p.z + 0.10, 0.05, 0.02), EMERALD));
    vec2 g = p.xy - vec2(0.0, -0.22);
    float hn = min(seg2(g, vec2(-0.42, -0.36), vec2(-0.42, 0.36), 0.075), seg2(g, vec2(0.0, -0.36), vec2(0.0, 0.36), 0.075));
    hn = min(hn, seg2(g, vec2(0.42, -0.36), vec2(0.42, 0.36), 0.075));
    hn = min(hn, seg2(g, vec2(-0.42, 0.0), vec2(0.0, 0.0), 0.065));
    hn = min(hn, seg2(g, vec2(0.0, 0.36), vec2(0.42, -0.36), 0.07));
    r = U(r, vec2(ext(hn, p.z - 0.06, 0.10, 0.045), PEARL));
    vec2 c = p.xy - vec2(0.0, 0.55); c = rot(-0.7) * c;
    r = U(r, vec2(ext(moon2(c, 0.075, 0.17, 0.145), p.z - 0.06, 0.07, 0.02), GOLD));
    return r;` },
  mosque: { view: [-0.42, 0.22, 0.88], glsl: `
    // A wide prayer hall with a gate, three white domes and four tall minarets.
    vec2 r = vec2(box(p - vec3(0, -0.84, 0), vec3(1.04, 0.07, 0.66), 0.03), GOLD);
    vec3 q = p; q.x = abs(q.x);
    float hall = box(p - vec3(0, -0.48, -0.04), vec3(0.78, 0.30, 0.42), 0.02);
    float gate = box(p - vec3(0, -0.36, 0.36), vec3(0.27, 0.42, 0.10), 0.02);
    float body = min(hall, gate);
    vec2 g = p.xy - vec2(0, -0.40);
    vec2 s = vec2(abs(q.x - 0.53) - 0.125, p.y + 0.52);
    float door = ext(arch2(g, 0.16, 0.10, 0.6), p.z - 0.48, 0.10, 0.005);
    float side = ext(arch2(s, 0.085, 0.06, 0.4), p.z - 0.40, 0.10, 0.005);
    body = max(body, -min(door, side));
    r = U(r, vec2(body, PEARL));
    r = U(r, vec2(min(box(vec3(g, p.z - 0.37), vec3(0.17, 0.40, 0.015), 0.0), box(vec3(s, p.z - 0.30), vec3(0.10, 0.28, 0.015), 0.0)), GLOW));
    float trim = min(box(p - vec3(0, -0.18, -0.04), vec3(0.80, 0.022, 0.44), 0.01), box(p - vec3(0, 0.06, 0.36), vec3(0.29, 0.022, 0.12), 0.01));
    r = U(r, vec2(trim, GOLD));
    vec3 o = p - vec3(0, 0.13, -0.10);
    float big = max(smin(ell(o, vec3(0.31, 0.29, 0.31)), cone(o - vec3(0, 0.28, 0), 0.10, 0.10, 0.008), 0.18), -(p.y + 0.02));
    big = min(big, cyl(p - vec3(0, -0.06, -0.10), 0.11, 0.27, 0.01));
    vec3 u = q - vec3(0.52, -0.02, -0.10);
    float small = max(smin(ell(u, vec3(0.20, 0.19, 0.20)), cone(u - vec3(0, 0.18, 0), 0.07, 0.065, 0.006), 0.12), -(p.y + 0.12));
    r = U(r, vec2(min(big, min(small, cyl(q - vec3(0.52, -0.13, -0.10), 0.05, 0.175, 0.01))) * 0.9, PEARL));
    r = U(r, vec2(min(cyl(p - vec3(0, 0.05, -0.10), 0.018, 0.29, 0.008), cyl(q - vec3(0.52, -0.08, -0.10), 0.015, 0.19, 0.006)), EMERALD));
    r = U(r, vec2(min(cap(p, vec3(0, 0.46, -0.10), vec3(0, 0.66, -0.10), 0.013), min(sph(p - vec3(0, 0.545, -0.10), 0.040), sph(p - vec3(0, 0.615, -0.10), 0.026))), GOLD));
    r = U(r, vec2(min(cap(q, vec3(0.52, 0.18, -0.10), vec3(0.52, 0.29, -0.10), 0.012), sph(q - vec3(0.52, 0.27, -0.10), 0.026)), GOLD));
    vec3 k = vec3(q.x - 0.90, p.y, abs(p.z) - 0.46);
    r = U(r, vec2(min(cone(k - vec3(0, -0.08, 0), 0.72, 0.075, 0.052), cone(k - vec3(0, 0.80, 0), 0.10, 0.062, 0.006)), PEARL));
    r = U(r, vec2(min(cyl(k - vec3(0, 0.22, 0), 0.022, 0.095, 0.008), min(cyl(k - vec3(0, 0.62, 0), 0.022, 0.088, 0.008), sph(k - vec3(0, 0.92, 0), 0.026))), GOLD));
    return r;` },
  rug: { view: [-0.45, 0.85, 0.92], glsl: `
    // A prayer mat with its mihrab, one corner turned up.
    vec3 q = p; q.xz = rot(0.18) * q.xz;
    q.y -= 0.30 * smoothstep(0.1, 1.3, q.x + q.z * 0.55) - 0.05 + 0.02 * sin(q.z * 5.0);
    float mat = box(q, vec3(0.62, 0.035, 0.95), 0.02);
    vec2 u = vec2(q.x, -q.z);
    float edge = max(abs(q.x) - 0.52, abs(q.z) - 0.84);
    float arch = arch2(u - vec2(0, 0.18), 0.30, 0.26, 0.86);
    float m = EMERALD;
    if (q.y > 0.0) {
      if (edge > -0.035 && edge < 0.0) m = GOLD;
      else if (abs(arch) < 0.026) m = GOLD;
      else if (arch < 0.0) m = PEARL;
      if (star2(u - vec2(0, 0.02), 0.12, 8.0, 3.0) < 0.0) m = EMERALD;
    }
    vec2 r = vec2(mat * 0.7, m);
    vec3 f = q; f.z = abs(f.z) - 1.0; f.x = mod(f.x + 0.05, 0.10) - 0.05;
    r = U(r, vec2(max(cap(f, vec3(0, 0, -0.06), vec3(0, -0.005, 0.05), 0.016), abs(q.x) - 0.60) * 0.7, GOLD));
    return r;` },
  coins: { view: [-0.4, 0.45, 0.95], glsl: `
    vec2 r = vec2(1e5, 0.0);
    for (int i = 0; i < 5; i++) {
      float f = float(i);
      vec3 q = p - vec3(-0.34 + 0.03 * sin(f * 2.3), -0.72 + f * 0.17, 0.0 + 0.03 * cos(f * 1.7));
      r = U(r, vec2(min(cyl(q, 0.072, 0.40, 0.03), tor(q - vec3(0, 0.06, 0), 0.33, 0.022)), GOLD));
    }
    for (int i = 0; i < 3; i++) {
      float f = float(i);
      vec3 q = p - vec3(0.46 + 0.03 * cos(f * 2.0), -0.72 + f * 0.17, 0.22);
      r = U(r, vec2(min(cyl(q, 0.072, 0.36, 0.03), tor(q - vec3(0, 0.06, 0), 0.29, 0.022)), f == 1.0 ? PEARL : GOLD));
    }
    vec3 c = p - vec3(0.30, 0.36, 0.10); c.xz = rot(0.35) * c.xz; c.xy = rot(-0.15) * c.xy;
    r = U(r, vec2(min(ext(length(c.xy) - 0.42, c.z, 0.06, 0.03), torz(c - vec3(0, 0, 0.05), 0.35, 0.022)), GOLD));
    r = U(r, vec2(ext(moon2(rot(-0.6) * (c.xy + vec2(0.03, 0.0)), 0.09, 0.21, 0.175), c.z - 0.065, 0.03, 0.012), EMERALD));
    return r;` },
  rings: { view: [-0.35, 0.35, 0.98], glsl: `
    vec3 a = p - vec3(-0.26, -0.18, 0.0); a.xz = rot(0.35) * a.xz;
    vec3 b = p - vec3(0.30, -0.10, 0.05); b.xz = rot(-0.75) * b.xz; b.xy = rot(-0.3) * b.xy;
    float ra = length(vec2(length(a.xy) - 0.50, a.z * 0.55)) - 0.062;
    float rb = length(vec2(length(b.xy) - 0.44, b.z * 0.60)) - 0.050;
    vec2 r = vec2(ra * 0.7, GOLD);
    r = U(r, vec2(rb * 0.7, PEARL));
    vec3 s = b - vec3(0, 0.60, 0);
    float gem = max(ell(s, vec3(0.17, 0.14, 0.17)), dot(abs(s), normalize(vec3(1.0, 1.0, 1.0))) - 0.13);
    r = U(r, vec2(gem * 0.7, EMERALD));
    r = U(r, vec2(cone(b - vec3(0, 0.49, 0), 0.045, 0.05, 0.12), GOLD));
    return r;` },
  hourglass: { view: [-0.4, 0.22, 0.95], glsl: `
    vec3 q = p; q.xy = rot(0.10) * q.xy; vec3 s = q; s.y = abs(s.y);
    vec2 r = vec2(min(cyl(s - vec3(0, 0.80, 0), 0.07, 0.56, 0.03), cyl(s - vec3(0, 0.69, 0), 0.035, 0.46, 0.02)), GOLD);
    float a = atan(q.z, q.x); float n = 6.2832 / 3.0; a = mod(a + 0.5, n) - n * 0.5;
    vec3 k = vec3(length(q.xz) * cos(a) - 0.46, q.y, length(q.xz) * sin(a));
    r = U(r, vec2(min(cyl(k, 0.72, 0.038, 0.01), sph(k, 0.065)), GOLD));
    float w = 0.05 + 0.34 * sqrt(clamp(s.y / 0.42, 0.0, 1.0)) ;
    float glass = max(length(q.xz) - w, s.y - 0.66) * 0.6;
    bool sand = (q.y < 0.0 && q.y < -0.30 - length(q.xz) * 0.45) || (q.y > 0.0 && q.y < 0.36);
    r = U(r, vec2(glass, sand ? FLAME : EMERALD));
    return r;` },
  pillars: { view: [-0.38, 0.20, 0.98], glsl: `
    p.y -= 0.10;
    // Five pillars under one roof.
    vec2 r = vec2(min(box(p - vec3(0, -0.84, 0), vec3(1.02, 0.07, 0.42), 0.02), box(p - vec3(0, -0.71, 0), vec3(0.94, 0.06, 0.34), 0.02)), PEARL);
    vec3 q = p; float id = clamp(floor(q.x / 0.38 + 0.5), -2.0, 2.0); q.x -= id * 0.38;
    float ang = atan(q.z, q.x);
    r = U(r, vec2((cone(q - vec3(0, -0.16, 0), 0.46, 0.115, 0.095) + 0.006 * cos(ang * 12.0)) * 0.8, PEARL));
    r = U(r, vec2(min(cyl(q - vec3(0, -0.60, 0), 0.045, 0.145, 0.02), cyl(q - vec3(0, 0.29, 0), 0.045, 0.14, 0.02)), GOLD));
    r = U(r, vec2(box(p - vec3(0, 0.40, 0), vec3(0.96, 0.07, 0.30), 0.02), EMERALD));
    r = U(r, vec2(box(p - vec3(0, 0.49, 0), vec3(1.02, 0.03, 0.36), 0.015), GOLD));
    // A plain stepped roof; the owner did not want a star on it.
    r = U(r, vec2(box(p - vec3(0, 0.575, 0), vec3(0.80, 0.055, 0.28), 0.02), PEARL));
    r = U(r, vec2(box(p - vec3(0, 0.665, 0), vec3(0.56, 0.04, 0.22), 0.015), EMERALD));
    return r;` },
  medal: { view: [-0.25, 0.12, 0.98], glsl: `
    // A round medal on a ribbon.
    vec3 q = p; q.x = abs(q.x);
    vec2 t = rot(0.42) * (q.xy - vec2(0.24, 0.62));
    vec2 r = vec2(box(vec3(t, p.z + 0.06), vec3(0.13, 0.36, 0.03), 0.015), EMERALD);
    vec3 c = p - vec3(0, -0.20, 0);
    r = U(r, vec2(ext(length(c.xy) - 0.64, c.z, 0.12, 0.05), GOLD));
    r = U(r, vec2(ext(length(c.xy) - 0.50, c.z - 0.07, 0.075, 0.02), PEARL));
    r = U(r, vec2(ext(star2(c.xy, 0.34, 5.0, 2.9), c.z - 0.14, 0.06, 0.02), GOLD));
    return r;` },
  // The name itself, taken from the Quran font of the app.
  allah: { view: [-0.22, 0.10, 0.98], text: 'اللّٰه', glsl: `
    float d = length(p.xy);
    vec2 r = vec2(ext(d - 0.90, p.z, 0.12, 0.05), GOLD);
    r = U(r, vec2(ext(d - 0.80, p.z - 0.05, 0.10, 0.02), EMERALD));
    r = U(r, vec2(ext(abs(d - 0.72) - 0.010, p.z - 0.14, 0.03, 0.008), GOLD));
    r = U(r, vec2(ext(ink2(p.xy / 0.56) * 0.56, p.z - 0.15, 0.06, 0.012) * 0.7, GOLD));
    return r;` },
  madinah: { view: [-0.40, 0.22, 0.90], glsl: `
    // Masjid an-Nabawi: a long white front with arches, the green dome, a white one beside it and slender minarets.
    vec2 r = vec2(box(p - vec3(0, -0.86, 0), vec3(1.06, 0.06, 0.60), 0.03), GOLD);
    float hall = box(p - vec3(0, -0.50, 0), vec3(0.94, 0.30, 0.40), 0.02);
    vec2 a = p.xy - vec2(0, -0.55); float id = clamp(floor(a.x / 0.32 + 0.5), -2.0, 2.0); a.x -= id * 0.32;
    hall = max(hall, -ext(arch2(a, 0.10, 0.06, 0.4), p.z - 0.40, 0.10, 0.005));
    r = U(r, vec2(hall, PEARL));
    r = U(r, vec2(max(box(p - vec3(0, -0.58, 0.31), vec3(0.80, 0.24, 0.012), 0.0), -0.0), GLOW));
    r = U(r, vec2(box(p - vec3(0, -0.21, 0), vec3(0.96, 0.022, 0.42), 0.01), GOLD));
    vec3 g = p - vec3(-0.18, 0, -0.02);
    r = U(r, vec2(cyl(g - vec3(0, -0.08, 0), 0.13, 0.33, 0.015), PEARL));
    r = U(r, vec2(cyl(g - vec3(0, 0.05, 0), 0.02, 0.345, 0.008), GOLD));
    vec3 o = g - vec3(0, 0.12, 0);
    float dome = max(smin(ell(o, vec3(0.345, 0.37, 0.345)), cone(o - vec3(0, 0.36, 0), 0.09, 0.10, 0.008), 0.14), -(p.y - 0.06));
    r = U(r, vec2(dome * 0.9, EMERALD));
    r = U(r, vec2(min(cap(g, vec3(0, 0.50, 0), vec3(0, 0.72, 0), 0.014), min(sph(g - vec3(0, 0.58, 0), 0.036), sph(g - vec3(0, 0.655, 0), 0.024))), GOLD));
    vec3 w = p - vec3(0.44, 0, -0.02);
    r = U(r, vec2(cyl(w - vec3(0, -0.15, 0), 0.06, 0.21, 0.01), PEARL));
    vec3 v = w - vec3(0, -0.08, 0);
    r = U(r, vec2(max(smin(ell(v, vec3(0.215, 0.23, 0.215)), cone(v - vec3(0, 0.22, 0), 0.06, 0.06, 0.006), 0.10), -(p.y + 0.10)) * 0.9, PEARL));
    r = U(r, vec2(min(cap(w, vec3(0, 0.16, 0), vec3(0, 0.28, 0), 0.011), sph(w - vec3(0, 0.22, 0), 0.024)), GOLD));
    vec3 k = vec3(abs(p.x) - 0.90, p.y, abs(p.z) - 0.40);
    float tower = min(box(k - vec3(0, -0.40, 0), vec3(0.085, 0.42, 0.085), 0.01), min(cyl(k - vec3(0, 0.26, 0), 0.26, 0.062, 0.006), cone(k - vec3(0, 0.66, 0), 0.15, 0.046, 0.040)));
    r = U(r, vec2(tower, PEARL));
    r = U(r, vec2(min(cyl(k - vec3(0, 0.03, 0), 0.026, 0.115, 0.008), min(cyl(k - vec3(0, 0.51, 0), 0.024, 0.095, 0.008), cap(k, vec3(0, 0.80, 0), vec3(0, 0.98, 0), 0.012))), GOLD));
    r = U(r, vec2(cone(k - vec3(0, 0.85, 0), 0.055, 0.052, 0.006), EMERALD));
    return r;` },
  quran: { view: [-0.32, 0.78, 0.90], glsl: `
    vec3 q = p; float s = sign(q.x); q.x = abs(q.x);
    float lift = 0.17 * sin(clamp(q.x / 0.92, 0.0, 1.0) * 3.14159 * 0.82);
    vec3 c = q - vec3(0.47, lift - 0.10, 0.0);
    vec2 r = vec2(box(c, vec3(0.50, 0.045, 0.70), 0.03) * 0.72, EMERALD);
    vec3 e = q - vec3(0.45, lift + 0.0, 0.0);
    float page = box(e, vec3(0.44, 0.075, 0.62), 0.03) * 0.72;
    bool top = e.y > 0.055;
    float ln = abs(fract((p.z + 0.02) * 7.2) - 0.5);
    bool text = top && ln < 0.10 && abs(e.x + 0.01) < 0.31 && abs(p.z) < 0.46;
    bool frame = top && max(abs(e.x + 0.01) - 0.36, abs(p.z) - 0.53) > -0.022 && max(abs(e.x + 0.01) - 0.36, abs(p.z) - 0.53) < 0.004;
    r = U(r, vec2(page, frame ? GOLD : (text ? EMERALD : PEARL)));
    r = U(r, vec2(box(p - vec3(0.10, 0.10, 0.36), vec3(0.035, 0.015, 0.46), 0.01), GOLD));
    return r;` },
  hadith: { view: [-0.55, 0.30, 0.95], glsl: `
    vec2 r = vec2(1e5, 0.0);
    vec3 a = p - vec3(0.0, -0.62, 0.0); a.xz = rot(0.25) * a.xz;
    r = U(r, vec2(box(a - vec3(0, 0.15, 0), vec3(0.74, 0.035, 0.52), 0.02), GOLD));
    r = U(r, vec2(box(a + vec3(0, 0.15, 0), vec3(0.74, 0.035, 0.52), 0.02), GOLD));
    r = U(r, vec2(box(a + vec3(0.70, 0, 0), vec3(0.04, 0.18, 0.52), 0.02), GOLD));
    r = U(r, vec2(box(a, vec3(0.68, 0.14, 0.47), 0.01), PEARL));
    vec3 b = p - vec3(0.0, 0.26, 0.0); b.xy = rot(0.10) * b.xy;
    r = U(r, vec2(box(b - vec3(0, 0, 0.16), vec3(0.50, 0.66, 0.035), 0.02), EMERALD));
    r = U(r, vec2(box(b + vec3(0, 0, 0.16), vec3(0.50, 0.66, 0.035), 0.02), EMERALD));
    r = U(r, vec2(box(b + vec3(0.47, 0, 0), vec3(0.045, 0.66, 0.19), 0.02), EMERALD));
    r = U(r, vec2(box(b, vec3(0.45, 0.61, 0.14), 0.01), PEARL));
    // A prayer niche with a round flower.
    vec2 f = b.xy;
    float st = arch2(f - vec2(0, 0.04), 0.27, 0.32, 0.86);
    r = U(r, vec2(ext(max(st, -(st + 0.05)), b.z - 0.20, 0.022, 0.008), GOLD));
    vec2 fl = f + vec2(0, 0.06);
    r = U(r, vec2(ext((length(fl) - 0.115 - 0.028 * cos(atan(fl.y, fl.x) * 8.0)) * 0.75, b.z - 0.20, 0.022, 0.008), GOLD));
    float fr = max(abs(f.x) - 0.42, abs(f.y) - 0.58);
    r = U(r, vec2(ext(max(fr, -(fr + 0.028)), b.z - 0.195, 0.016, 0.005), GOLD));
    return r;` },
  mic: { view: [-0.4, 0.18, 0.92], glsl: `
    p.xy = rot(0.16) * p.xy;
    vec3 h = p - vec3(0, 0.36, 0);
    float head = cap(p, vec3(0, 0.22, 0), vec3(0, 0.52, 0), 0.36);
    float mesh = 0.012 * (cos(atan(p.z, p.x) * 22.0) + cos(p.y * 46.0));
    vec2 r = vec2((head + mesh) * 0.7, GOLD);
    r = U(r, vec2(cyl(p - vec3(0, 0.14, 0), 0.055, 0.385, 0.03), PEARL));
    r = U(r, vec2(max(cap(p, vec3(0, 0.22, 0), vec3(0, -0.02, 0), 0.365), p.y - 0.10), EMERALD));
    vec3 a = p - vec3(0, 0.08, 0);
    float arm = max(torz(a, 0.56, 0.055), a.y);
    r = U(r, vec2(min(arm, min(cap(p, vec3(0.56, 0.08, 0), vec3(0.56, 0.24, 0), 0.055), cap(p, vec3(-0.56, 0.08, 0), vec3(-0.56, 0.24, 0), 0.055))), GOLD));
    r = U(r, vec2(cyl(p - vec3(0, -0.66, 0), 0.20, 0.06, 0.02), GOLD));
    r = U(r, vec2(cyl(p - vec3(0, -0.88, 0), 0.065, 0.42, 0.045), EMERALD));
    return r;` },
  tasbih: { view: [-0.25, 0.42, 0.92], glsl: `
    vec3 q = p - vec3(0, 0.18, 0);
    float n = 19.0, st = 6.283185 / n, a = atan(q.x, q.y);
    float id = floor(a / st + 0.5); a -= id * st;
    vec3 b = vec3(length(q.xy) * vec2(sin(a), cos(a)), q.z); b.y -= 0.66;
    float big = abs(id) < 0.5 ? 0.0 : 1.0;
    vec2 r = vec2(sph(b, 0.105) * 0.9, mod(abs(id), 5.0) < 0.5 ? GOLD : EMERALD);
    r = U(r, vec2(torz(q, 0.66, 0.022), GOLD));
    vec3 t = p - vec3(0, -0.60, 0);
    r = U(r, vec2(cone(t - vec3(0, 0.0, 0), 0.10, 0.10, 0.05), GOLD));
    r = U(r, vec2(sph(t + vec3(0, 0.13, 0), 0.09), EMERALD));
    float tas = cone(t + vec3(0, 0.36, 0), 0.18, 0.15, 0.055) + 0.012 * cos(atan(t.z, t.x) * 16.0);
    r = U(r, vec2(tas * 0.8, GOLD));
    return r;` },
  kaaba: { view: [-0.62, 0.42, 0.95], glsl: `
    vec2 r = vec2(box(p - vec3(0, -0.72, 0), vec3(0.90, 0.07, 0.90), 0.05), PEARL);
    vec3 b = p - vec3(0, 0.0, 0);
    r = U(r, vec2(box(b, vec3(0.62, 0.68, 0.62), 0.035), INK));
    float band = box(p - vec3(0, 0.30, 0), vec3(0.632, 0.085, 0.632), 0.02);
    float w = abs(fract((abs(p.x) > 0.62 ? p.z : p.x) * 7.0) - 0.5);
    bool deco = abs(p.y - 0.30) < 0.045 && w < 0.2;
    r = U(r, vec2(band, deco ? INK : GOLD));
    r = U(r, vec2(box(p - vec3(0, 0.155, 0), vec3(0.628, 0.012, 0.628), 0.005), GOLD));
    vec3 d = p - vec3(0.20, -0.34, 0.625);
    r = U(r, vec2(ext(arch2(d.xy, 0.15, 0.14, 0.32), d.z, 0.03, 0.012), GOLD));
    r = U(r, vec2(ext(arch2(d.xy, 0.09, 0.09, 0.27), d.z - 0.018, 0.03, 0.01), INK));
    r = U(r, vec2(ext(abs(max(abs(p.x) - 0.55, abs(p.z) - 0.55)) - 0.03, p.y - 0.69, 0.02, 0.01), GOLD));
    return r;` },
  travel: { view: [-0.48, 0.24, 0.95], glsl: `
    vec3 b = p - vec3(0, -0.16, 0);
    vec2 r = vec2(box(b, vec3(0.80, 0.56, 0.30), 0.13), EMERALD);
    r = U(r, vec2(box(b, vec3(0.815, 0.025, 0.315), 0.02), GOLD));
    vec3 s = b; s.x = abs(s.x) - 0.42;
    r = U(r, vec2(box(s, vec3(0.075, 0.575, 0.318), 0.05), GOLD));
    r = U(r, vec2(box(s - vec3(0, 0.04, 0.32), vec3(0.10, 0.08, 0.02), 0.015), PEARL));
    vec3 h = p - vec3(0, 0.42, 0);
    float hd = max(abs(box(h, vec3(0.28, 0.20, 0.06), 0.06)) , 0.0);
    vec2 hh = abs(h.xy) - vec2(0.18, 0.10);
    float ring = length(vec2(length(max(hh, 0.0)) + min(max(hh.x, hh.y), 0.0) - 0.08, h.z)) - 0.045;
    r = U(r, vec2(ring, GOLD));
    vec3 w = p; w.x = abs(w.x) - 0.55; w.z = abs(w.z) - 0.16;
    r = U(r, vec2(sph(w - vec3(0, -0.76, 0), 0.09), INK));
    return r;` },
  gift: { view: [-0.6, 0.36, 0.92], glsl: `
    vec2 r = vec2(box(p - vec3(0, -0.36, 0), vec3(0.60, 0.44, 0.60), 0.04), EMERALD);
    r = U(r, vec2(box(p - vec3(0, 0.14, 0), vec3(0.70, 0.125, 0.70), 0.045), EMERALD));
    r = U(r, vec2(min(box(p - vec3(0, -0.30, 0), vec3(0.125, 0.52, 0.615), 0.01), box(p - vec3(0, -0.30, 0), vec3(0.615, 0.52, 0.125), 0.01)), GOLD));
    r = U(r, vec2(min(box(p - vec3(0, 0.14, 0), vec3(0.13, 0.14, 0.715), 0.02), box(p - vec3(0, 0.14, 0), vec3(0.715, 0.14, 0.13), 0.02)), GOLD));
    vec3 b = p - vec3(0, 0.30, 0); b.xz = rot(0.6) * b.xz; b.x = abs(b.x);
    vec3 l = b - vec3(0.30, 0.20, 0); l.xy = rot(-0.5) * l.xy;
    float loop = length(vec2(length(l.xy * vec2(1.0, 1.45)) - 0.25, max(abs(l.z) - 0.10, 0.0))) - 0.035;
    r = U(r, vec2(loop * 0.62, GOLD));
    r = U(r, vec2(ell(b - vec3(0, 0.05, 0), vec3(0.12, 0.10, 0.13)), GOLD));
    return r;` },
  cradle: { view: [-0.62, 0.42, 0.85], glsl: `
    // A cradle on two rockers with a hood; a sleeping face looks out of the blanket.
    p.x = -p.x; p = (p - vec3(0.02, -0.02, 0)) / 1.18;
    vec3 q = p - vec3(0, -0.12, 0);
    float bowl = max(ell(q, vec3(0.92, 0.62, 0.56)), q.y);
    vec2 r = vec2(bowl * 0.8, EMERALD);
    float rim = length(vec2((length(q.xz / vec2(0.92, 0.56)) - 1.0) * 0.56, q.y)) - 0.05;
    r = U(r, vec2(rim * 0.7, GOLD));
    vec3 h = p - vec3(-0.42, -0.10, 0);
    float hood = max(max(ell(h, vec3(0.50, 0.66, 0.55)), -ell(h - vec3(0.10, -0.02, 0), vec3(0.46, 0.60, 0.49))), max(-h.y, h.x - 0.06));
    r = U(r, vec2(hood * 0.7, PEARL));
    r = U(r, vec2(ell(p - vec3(0.26, -0.10, 0), vec3(0.56, 0.18, 0.44)) * 0.8, PEARL));
    r = U(r, vec2(sph(p - vec3(-0.30, 0.10, 0.02), 0.20), SKIN));
    vec3 k = p; k.z = abs(k.z) - 0.34;
    float rock = max(length(vec2(length(k.xy - vec2(0, 0.52)) - 1.32, k.z)) - 0.055, k.y + 0.56);
    r = U(r, vec2(rock * 0.8, GOLD));
    r = U(r, vec2(cyl(vec3(abs(k.x) - 0.40, k.y + 0.62, k.z), 0.16, 0.045, 0.02), GOLD));
    return r;` },
  heart: { view: [-0.35, 0.12, 0.98], glsl: `
    vec2 q = (p.xy + vec2(0, 0.86)) / 1.55;
    vec2 r = vec2(puff(heart2(q) * 1.55, p.z, 0.34), ROSE);
    vec3 s = p - vec3(0.0, 0.02, 0.0);
    float line = min(seg2(p.xy, vec2(-0.62, 0.02), vec2(-0.25, 0.02), 0.035), seg2(p.xy, vec2(-0.25, 0.02), vec2(-0.12, 0.28), 0.035));
    line = min(line, seg2(p.xy, vec2(-0.12, 0.28), vec2(0.08, -0.26), 0.035));
    line = min(line, seg2(p.xy, vec2(0.08, -0.26), vec2(0.20, 0.02), 0.035));
    line = min(line, seg2(p.xy, vec2(0.20, 0.02), vec2(0.62, 0.02), 0.035));
    r = U(r, vec2(max(max(line, puff(heart2(q) * 1.55, p.z, 0.34) - 0.035), -p.z) * 0.8, GOLD));
    return r;` },
  flower: { view: [-0.35, 0.38, 0.95], glsl: `
    vec3 q = p; float a = atan(q.x, q.y), st = 6.283185 / 6.0; a = mod(a + st * 0.5, st) - st * 0.5;
    vec3 b = vec3(length(q.xy) * vec2(sin(a), cos(a)), q.z);
    vec3 e = b - vec3(0, 0.50, 0.08); e.yz = rot(0.35) * e.yz;
    vec2 r = vec2(ell(e, vec3(0.255, 0.40, 0.10)) * 0.8, SKIN);
    float a2 = atan(q.x, q.y) + st * 0.5; a2 = mod(a2 + st * 0.5, st) - st * 0.5;
    vec3 c = vec3(length(q.xy) * vec2(sin(a2), cos(a2)), q.z + 0.10);
    r = U(r, vec2(ell(c - vec3(0, 0.62, 0), vec3(0.17, 0.32, 0.05)) * 0.8, EMERALD));
    r = U(r, vec2(sph(q - vec3(0, 0, 0.09), 0.21) + 0.010 * cos(q.x * 60.0) * cos(q.y * 60.0), GOLD));
    return r;` },
  calendar: { view: [-0.48, 0.24, 0.96], text: '15', latin: true, glsl: `
    vec3 b = p - vec3(0, -0.06, 0);
    vec2 r = vec2(box(b, vec3(0.76, 0.72, 0.17), 0.09), PEARL);
    r = U(r, vec2(max(box(b, vec3(0.775, 0.735, 0.185), 0.09), 0.30 - b.y), EMERALD));
    r = U(r, vec2(box(b - vec3(0, 0.29, 0), vec3(0.78, 0.02, 0.19), 0.015), GOLD));
    vec3 h = p; h.x = abs(h.x) - 0.40;
    r = U(r, vec2(cap(h, vec3(0, 0.52, 0.12), vec3(0, 0.86, 0.12), 0.065), GOLD));
    r = U(r, vec2(ext(ink2((p.xy - vec2(0, -0.28)) / 0.44) * 0.44, p.z - 0.17, 0.05, 0.012) * 0.7, EMERALD));
    return r;` },
  moon: { view: [-0.42, 0.10, 0.98], glsl: `
    vec2 q = rot(0.45) * (p.xy + vec2(0.08, 0.0));
    vec2 r = vec2(puff(moon2(q, 0.36, 0.86, 0.68), p.z, 0.23), PEARL);
    vec2 s = p.xy - vec2(0.42, 0.30);
    r = U(r, vec2(ext(star2(s, 0.27, 5.0, 2.9), p.z, 0.07, 0.04), GOLD));
    r = U(r, vec2(ext(star2(p.xy - vec2(0.56, -0.24), 0.13, 5.0, 2.9), p.z, 0.05, 0.025), GOLD));
    return r;` },
  weather: { view: [-0.28, 0.16, 0.92], glsl: `
    vec3 s = p - vec3(0.34, 0.34, -0.25);
    vec2 r = vec2(sph(s, 0.40), FLAME);
    float a = atan(s.x, s.y), st = 6.283185 / 12.0; a = mod(a + st * 0.5, st) - st * 0.5;
    vec3 b = vec3(length(s.xy) * vec2(sin(a), cos(a)), s.z);
    r = U(r, vec2(cap(b, vec3(0, 0.50, 0), vec3(0, 0.61, 0), 0.045), GOLD));
    vec3 c = p - vec3(-0.08, -0.30, 0.18);
    float cl = sph(c - vec3(-0.42, -0.04, 0), 0.30);
    cl = smin(cl, sph(c - vec3(-0.05, 0.16, 0), 0.40), 0.10);
    cl = smin(cl, sph(c - vec3(0.40, 0.0, 0), 0.32), 0.10);
    cl = smin(cl, cap(c, vec3(-0.45, -0.12, 0), vec3(0.45, -0.12, 0), 0.24), 0.10);
    r = U(r, vec2(cl, PEARL));
    return r;` },
  sun: { view: [-0.35, 0.14, 0.92], glsl: `
    vec3 s = p - vec3(0, -0.12, 0);
    vec2 r = vec2(max(sph(s, 0.50), -s.y - 0.10), FLAME);
    float a = atan(s.x, s.y), st = 6.283185 / 14.0; a = mod(a + st * 0.5, st) - st * 0.5;
    vec3 b = vec3(length(s.xy) * vec2(sin(a), cos(a)), s.z);
    r = U(r, vec2(max(cap(b, vec3(0, 0.66, 0), vec3(0, 0.84, 0), 0.05), -s.y - 0.02), GOLD));
    float wave = 0.045 * sin(p.x * 9.0);
    r = U(r, vec2(box(p - vec3(0, -0.36 + wave, 0), vec3(0.92, 0.10, 0.30), 0.09) * 0.8, EMERALD));
    r = U(r, vec2(box(p - vec3(0, -0.62 - wave, 0.0), vec3(0.66, 0.08, 0.26), 0.075) * 0.8, EMERALD));
    return r;` },
  drop: { view: [-0.35, 0.12, 0.95], glsl: `
    vec3 q = p + vec3(0, 0.26, 0);
    float k = clamp((q.y) / 1.12, 0.0, 1.0);
    float rad = q.y < 0.0 ? sqrt(max(0.3481 - q.y * q.y, 0.0)) : 0.59 * (1.0 - k) * (1.0 + 0.75 * k) ;
    float d = q.y < -0.0 ? length(q) - 0.59 : (length(q.xz) - rad) * 0.62;
    d = max(d, q.y - 1.10);
    vec2 r = vec2(d, WATER);
    r = U(r, vec2(tor(p - vec3(0, -0.82, 0), 0.62, 0.045), GOLD));
    return r;` },
  sleep: { view: [-0.45, 0.42, 0.95], glsl: `
    vec3 q = p - vec3(0, -0.40, 0); vec2 u = q.xz / vec2(0.86, 0.60);
    float edge = max(abs(u.x), abs(u.y)); float h = 0.24 * sqrt(max(1.0 - pow(min(edge, 1.0), 3.0), 0.0)) + 0.03;
    vec2 r = vec2(box(q, vec3(0.86, h, 0.60), 0.03) * 0.55, PEARL);
    r = U(r, vec2(length(vec2(box(vec3(q.x, 0, q.z), vec3(0.86, 0.5, 0.60), 0.10), q.y)) - 0.035, GOLD));
    vec2 m = rot(0.5) * (p.xy - vec2(-0.06, 0.40));
    r = U(r, vec2(puff(moon2(m, 0.20, 0.48, 0.37), p.z, 0.13), GOLD));
    r = U(r, vec2(ext(star2(p.xy - vec2(0.30, 0.55), 0.15, 5.0, 2.9), p.z, 0.05, 0.025), EMERALD));
    return r;` },
  steps: { view: [-0.35, 0.55, 0.92], glsl: `
    vec2 r = vec2(1e5, 0.0);
    for (int i = 0; i < 2; i++) {
      float s = i == 0 ? -1.0 : 1.0;
      vec3 q = p - vec3(s * 0.38, s * 0.20, 0.0); q.xy = rot(-0.16 * s) * q.xy; q.x *= s;
      float sole = smin(length((q.xy - vec2(0.02, 0.28)) / vec2(1.0, 1.35)) - 0.25, length((q.xy - vec2(0.0, -0.36)) / vec2(1.0, 1.15)) - 0.185, 0.35);
      r = U(r, vec2(ext(sole, q.z, 0.11, 0.07) * 0.75, i == 0 ? EMERALD : GOLD));
      float tread = max(abs(fract(q.y * 7.0) - 0.5) / 7.0 - 0.018, sole + 0.09);
      r = U(r, vec2(ext(tread, q.z - 0.10, 0.035, 0.01) * 0.75, i == 0 ? GOLD : EMERALD));
    }
    return r;` },
  care: { view: [-0.4, 0.36, 0.95], glsl: `
    vec2 r = vec2(box(p - vec3(-0.04, -0.46, 0), vec3(0.70, 0.22, 0.44), 0.19), EMERALD);
    r = U(r, vec2(ext(abs(length(vec2(p.x + 0.04, p.z) / vec2(1.5, 1.0)) - 0.22) - 0.02, p.y + 0.24, 0.03, 0.01) * 0.7, GOLD));
    r = U(r, vec2(sph(p - vec3(-0.30, 0.22, 0.05), 0.30), WATER));
    r = U(r, vec2(sph(p - vec3(0.28, 0.40, -0.05), 0.21), WATER));
    r = U(r, vec2(sph(p - vec3(0.02, 0.74, 0.0), 0.125), WATER));
    r = U(r, vec2(ext(star2(p.xy - vec2(0.62, 0.02), 0.21, 4.0, 2.5), p.z - 0.1, 0.05, 0.02), GOLD));
    r = U(r, vec2(ext(star2(p.xy - vec2(-0.55, 0.70), 0.15, 4.0, 2.5), p.z, 0.04, 0.015), GOLD));
    return r;` },
  flame: { view: [-0.35, 0.10, 0.93], glsl: `
    vec3 q = p + vec3(0, 0.28, 0); q.x += 0.13 * sin(q.y * 2.7 + 0.2) * smoothstep(-0.2, 1.0, q.y);
    float k = clamp(q.y / 1.16, 0.0, 1.0);
    float rad = 0.58 * (1.0 - k) * (1.0 + 0.95 * k);
    float d = q.y < 0.0 ? length(q) - 0.58 : (length(q.xz) - rad) * 0.55;
    d = max(d, q.y - 1.13);
    vec2 r = vec2(d, FLAME);
    vec3 f = p + vec3(0.02, 0.46, -0.36); float k2 = clamp(f.y / 0.62, 0.0, 1.0);
    float d2 = f.y < 0.0 ? length(f) - 0.31 : (length(f.xz) - 0.31 * (1.0 - k2) * (1.0 + 0.9 * k2)) * 0.55;
    r = U(r, vec2(max(d2, f.y - 0.6), GLOW));
    return r;` },
  lock: { view: [-0.45, 0.18, 0.95], glsl: `
    vec2 r = vec2(box(p - vec3(0, -0.32, 0), vec3(0.62, 0.50, 0.26), 0.13), EMERALD);
    r = U(r, vec2(box(p - vec3(0, -0.32, 0), vec3(0.635, 0.03, 0.275), 0.02) , GOLD));
    vec3 s = p - vec3(0, 0.36, 0);
    float sh = s.y > 0.0 ? torz(s, 0.36, 0.095) : length(vec2(abs(s.x) - 0.36, s.z)) - 0.095;
    r = U(r, vec2(max(sh, -s.y - 0.35), GOLD));
    vec3 k = p - vec3(0, -0.28, 0.27);
    r = U(r, vec2(length(vec2(length(k.xy) - 0.18, k.z)) - 0.035, GOLD));
    r = U(r, vec2(ext(min(length(k.xy) - 0.085, max(abs(k.x) - 0.035 + k.y * 0.08, abs(k.y + 0.13) - 0.10)), k.z, 0.03, 0.01), GOLD));
    return r;` },
  cloud: { view: [-0.3, 0.16, 0.92], glsl: `
    vec3 c = p - vec3(0, 0.02, 0);
    float cl = sph(c - vec3(-0.50, -0.10, 0), 0.34);
    cl = smin(cl, sph(c - vec3(-0.06, 0.20, 0), 0.47), 0.10);
    cl = smin(cl, sph(c - vec3(0.48, -0.04, 0), 0.37), 0.10);
    cl = smin(cl, cap(c, vec3(-0.52, -0.20, 0), vec3(0.52, -0.20, 0), 0.25), 0.10);
    vec2 r = vec2(cl, PEARL);
    vec2 a = p.xy - vec2(0, -0.10);
    float ar = min(seg2(a, vec2(0, -0.42), vec2(0, 0.24), 0.075), min(seg2(a, vec2(0, 0.26), vec2(-0.21, 0.04), 0.075), seg2(a, vec2(0, 0.26), vec2(0.21, 0.04), 0.075)));
    r = U(r, vec2(ext(ar, p.z - 0.50, 0.08, 0.04), EMERALD));
    return r;` },
  bell: { view: [-0.35, 0.16, 0.92], glsl: `
    vec3 q = p; q.xy = rot(-0.18) * q.xy;
    float y = q.y, t = clamp((y + 0.50) / 1.0, 0.0, 1.0);
    float rad = mix(0.62, 0.34, smoothstep(0.0, 0.42, t)); rad = y > 0.12 ? min(rad, sqrt(max(0.1296 - (y - 0.12) * (y - 0.12), 0.0)) * 1.0) : rad;
    float body = max((length(q.xz) - rad) * 0.62, abs(y) - 0.50); body = min(body, ell(q - vec3(0, 0.14, 0), vec3(0.355, 0.42, 0.355)));
    vec2 r = vec2(body, GOLD);
    r = U(r, vec2(tor(q + vec3(0, 0.50, 0), 0.62, 0.07), GOLD));
    r = U(r, vec2(tor(q + vec3(0, 0.24, 0), 0.475, 0.04), EMERALD));
    r = U(r, vec2(sph(q + vec3(0, 0.64, 0), 0.155), EMERALD));
    r = U(r, vec2(torz(q - vec3(0, 0.64, 0), 0.115, 0.045), GOLD));
    return r;` },
  pin: { view: [-0.35, 0.20, 0.92], glsl: `
    vec3 q = p - vec3(0, 0.28, 0);
    float k = clamp(-q.y / 1.02, 0.0, 1.0);
    float d = q.y > 0.0 ? length(q) - 0.54 : (length(q.xz) - 0.54 * (1.0 - k) * (1.0 + 0.7 * k)) * 0.62;
    d = max(d, -q.y - 1.0);
    vec2 r = vec2(d, EMERALD);
    r = U(r, vec2(torz(q - vec3(0, 0, 0.42), 0.27, 0.06), GOLD));
    r = U(r, vec2(ell(q - vec3(0, 0, 0.44), vec3(0.23, 0.23, 0.12)), PEARL));
    r = U(r, vec2(tor(p + vec3(0, 0.76, 0), 0.40, 0.045), GOLD));
    return r;` },
  palette: { view: [-0.40, 0.20, 0.95], glsl: `
    vec3 q = p; q.xy = rot(0.5) * q.xy;
    vec2 r = vec2(sph(q, 0.68), q.x > 0.0 ? EMERALD : PEARL);
    r = U(r, vec2(length(vec2(length(q.yz) - 0.68, q.x)) - 0.045, GOLD));
    vec3 o = p; o.yz = rot(1.15) * o.yz;
    r = U(r, vec2(torz(o, 0.92, 0.035), GOLD));
    return r;` },
  globe: { view: [-0.40, 0.24, 0.95], glsl: `
    vec3 q = p - vec3(0, 0.08, 0);
    vec2 r = vec2(sph(q, 0.64), EMERALD);
    float mer = 1e5; for (int i = 0; i < 3; i++) { vec3 m = q; m.xz = rot(float(i) * 1.0472) * m.xz; mer = min(mer, torz(m, 0.642, 0.022)); }
    r = U(r, vec2(min(mer, min(tor(q, 0.642, 0.022), min(tor(q - vec3(0, 0.34, 0), 0.545, 0.022), tor(q + vec3(0, 0.34, 0), 0.545, 0.022)))), GOLD));
    vec3 a = q; a.xy = rot(0.4) * a.xy;
    r = U(r, vec2(max(torz(a, 0.80, 0.04), -a.x - 0.30), GOLD));
    r = U(r, vec2(cyl(p + vec3(0, 0.86, 0), 0.05, 0.36, 0.04), GOLD));
    return r;` },
  lantern: { view: [-0.38, 0.16, 0.92], glsl: `
    float a = atan(p.x, p.z), st = 6.283185 / 6.0; a = mod(a + st * 0.5, st) - st * 0.5;
    vec3 h = vec3(length(p.xz) * sin(a), p.y, length(p.xz) * cos(a));
    vec2 r = vec2(max(h.z - 0.33, abs(p.y + 0.10) - 0.38) * 0.9, GLOW);
    vec3 e = vec3(abs(h.x) - 0.215, p.y + 0.10, h.z - 0.375);
    r = U(r, vec2(box(e, vec3(0.032, 0.42, 0.032), 0.015) * 0.9, GOLD));
    float arch = max(max(abs(h.x) - 0.22, abs(p.y + 0.10) - 0.40), -arch2(vec2(h.x, p.y + 0.02), 0.145, 0.10, 0.42));
    r = U(r, vec2(ext(arch, h.z - 0.36, 0.022, 0.008) * 0.9, EMERALD));
    r = U(r, vec2(max(h.z - 0.47, abs(p.y + 0.54) - 0.06) * 0.9, GOLD));
    r = U(r, vec2(max(h.z - 0.36, abs(p.y + 0.66) - 0.07) * 0.9, EMERALD));
    r = U(r, vec2(max(h.z - 0.47, abs(p.y - 0.34) - 0.05) * 0.9, GOLD));
    r = U(r, vec2(max(h.z * 0.72 + (p.y - 0.36) * 0.70 - 0.29, 0.38 - p.y) * 0.9, EMERALD));
    r = U(r, vec2(sph(p - vec3(0, 0.74, 0), 0.075), GOLD));
    r = U(r, vec2(torz(p - vec3(0, 0.89, 0), 0.09, 0.028), GOLD));
    return r;` },
  dates: { view: [-0.35, 0.44, 1.12], glsl: `
    p.y -= 0.28;
    vec3 b = p - vec3(0, -0.12, 0);
    float bowl = max(abs(length(b) - 0.70) - 0.035, b.y);
    vec2 r = vec2(bowl, EMERALD);
    r = U(r, vec2(tor(b, 0.70, 0.055), GOLD));
    r = U(r, vec2(cyl(p - vec3(0, -0.82, 0), 0.05, 0.34, 0.03), GOLD));
    vec3 q; float d = 1e5;
    for (int i = 0; i < 7; i++) {
      float a = float(i) * 1.0472; bool mid = i == 6;
      q = p - (mid ? vec3(0.02, 0.20, 0.04) : vec3(0.36 * cos(a), -0.02, 0.36 * sin(a)));
      q.xz = rot(mid ? 0.5 : a + 1.1) * q.xz; q.xy = rot(0.18) * q.xy;
      d = min(d, ell(q, vec3(0.30, 0.155, 0.165)) + 0.006 * sin(q.x * 38.0 + float(i)));
    }
    r = U(r, vec2(d * 0.8, DATE));
    return r;` },
  scroll: { view: [-0.38, 0.14, 0.94], glsl: `
    float ln = abs(fract(p.y * 5.2 + 0.05) - 0.5);
    bool text = p.z > 0.0 && p.y < 0.12 && p.y > -0.56 && ln < 0.13 && abs(p.x) < (p.y < -0.38 ? 0.22 : 0.38);
    float fr = max(abs(p.x) - 0.50, abs(p.y) - 0.60);
    bool frame = p.z > 0.0 && fr > -0.03 && fr < 0.0;
    vec2 r = vec2(box(p, vec3(0.58, 0.72, 0.035), 0.02), frame ? GOLD : (text ? EMERALD : PEARL));
    vec3 s = p; s.y = abs(s.y) - 0.74;
    r = U(r, vec2(cap(s, vec3(-0.64, 0, 0), vec3(0.64, 0, 0), 0.115), GOLD));
    s.x = abs(s.x) - 0.80;
    r = U(r, vec2(sph(s, 0.115), EMERALD));
    vec2 f = p.xy - vec2(0.0, 0.34);
    float st = (length(f) - 0.155 - 0.03 * cos(atan(f.y, f.x) * 8.0)) * 0.75;
    r = U(r, vec2(ext(st, p.z - 0.05, 0.045, 0.02), GOLD));
    r = U(r, vec2(sph(p - vec3(0.0, 0.34, 0.08), 0.06), EMERALD));
    return r;` },
  person: { view: [-0.35, 0.14, 0.95], glsl: `
    vec2 r = vec2(sph(p - vec3(0, 0.36, 0), 0.36), GOLD);
    float b = max(ell(p - vec3(0, -0.72, 0), vec3(0.76, 0.66, 0.44)), -p.y - 0.74);
    r = U(r, vec2(b, EMERALD));
    r = U(r, vec2(box(p - vec3(0, -0.76, 0), vec3(0.74, 0.045, 0.42), 0.04), GOLD));
    return r;` },
  man: { view: PERSON, glsl: person({ shirt: 'EMERALD', hair: SHORT_HAIR }) },
  man2: { view: PERSON, glsl: person({ shirt: 'PEARL', hair: CAPPED_HAIR, extra: TOPI }) },
  man3: { view: PERSON, glsl: person({ shirt: 'WATER', hair: CAPPED_HAIR, extra: SPORTS_CAP }) },
  woman: { view: PERSON, glsl: person({ shirt: 'EMERALD', hair: LONG_HAIR, lashes: true }) },
  woman2: { view: PERSON, glsl: person({ shirt: 'WATER', hair: TIED_HAIR, lashes: true }) },
  rulings_men: { view: [-0.14, 0.10, 0.98], glsl: reader(person({ shirt: 'EMERALD', hair: SHORT_HAIR })) },
  rulings_women: { view: [-0.14, 0.10, 0.98], glsl: reader(person({ shirt: 'EMERALD', hair: LONG_HAIR, lashes: true })) },
  shield: { view: [-0.42, 0.16, 0.95], glsl: `
    vec2 q = p.xy - vec2(0, 0.12); q.x = abs(q.x);
    float d = q.y > 0.0 ? max(q.x - 0.62, q.y - 0.56 - 0.12 * cos(q.x * 4.0)) : length(vec2(q.x + 0.36, q.y)) - 0.98;
    vec2 r = vec2(ext(d, p.z, 0.15, 0.06) * 0.85, GOLD);
    r = U(r, vec2(ext(d + 0.10, p.z - 0.05, 0.15, 0.05) * 0.85, EMERALD));
    float t = min(seg2(p.xy, vec2(-0.24, 0.02), vec2(-0.05, -0.18), 0.07), seg2(p.xy, vec2(-0.05, -0.18), vec2(0.28, 0.26), 0.07));
    r = U(r, vec2(ext(t, p.z - 0.20, 0.06, 0.03), PEARL));
    return r;` },
  refresh: { view: [-0.42, 0.16, 0.95], glsl: `
    vec2 r = vec2(ext(box(vec3(p.xy + vec2(0, 0.02), 0), vec3(0.46, 0.82, 1.0), 0.14), p.z, 0.10, 0.05), EMERALD);
    r = U(r, vec2(ext(box(vec3(p.xy + vec2(0, 0.0), 0), vec3(0.385, 0.66, 1.0), 0.05), p.z - 0.08, 0.035, 0.01), PEARL));
    vec2 a = p.xy - vec2(0, 0.02);
    float ar = min(seg2(a, vec2(0, 0.28), vec2(0, -0.20), 0.06), min(seg2(a, vec2(0, -0.24), vec2(-0.18, -0.04), 0.06), seg2(a, vec2(0, -0.24), vec2(0.18, -0.04), 0.06)));
    r = U(r, vec2(ext(ar, p.z - 0.15, 0.06, 0.03), GOLD));
    return r;` },
  chat: { view: [-0.38, 0.14, 0.95], glsl: `
    // A speech bubble with three lines of text.
    vec2 q = p.xy - vec2(0.0, 0.10);
    float b = box(vec3(q, 0.0), vec3(0.80, 0.56, 1.0), 0.26);
    b = min(b, max(seg2(p.xy, vec2(-0.40, -0.40), vec2(-0.58, -0.78), 0.12), -p.y - 0.86));
    vec2 r = vec2(ext(b, p.z, 0.15, 0.06) * 0.85, GOLD);
    r = U(r, vec2(ext(b + 0.09, p.z - 0.05, 0.14, 0.05) * 0.85, EMERALD));
    float t = min(seg2(q, vec2(-0.42, 0.22), vec2(0.42, 0.22), 0.055), min(seg2(q, vec2(-0.42, 0.0), vec2(0.42, 0.0), 0.055), seg2(q, vec2(-0.42, -0.22), vec2(0.12, -0.22), 0.055)));
    r = U(r, vec2(ext(t, p.z - 0.18, 0.05, 0.025), PEARL));
    return r;` },
  tiles: { view: [-0.42, 0.18, 0.95], glsl: `
    // Four tiles of a home screen, one of them wide.
    vec2 r = vec2(box(p - vec3(0.0, 0.40, 0.0), vec3(0.78, 0.34, 0.13), 0.10), EMERALD);
    r = U(r, vec2(box(p - vec3(-0.41, -0.40, 0.0), vec3(0.37, 0.34, 0.13), 0.10), GOLD));
    r = U(r, vec2(box(p - vec3(0.41, -0.40, 0.0), vec3(0.37, 0.34, 0.13), 0.10), PEARL));
    vec3 d = p - vec3(0.0, 0.40, 0.14); d.x = mod(d.x + 0.13, 0.26) - 0.13;
    r = U(r, vec2(max(sph(d, 0.075), abs(p.x) - 0.62), GOLD));
    return r;` },
  key: { view: [-0.40, 0.16, 0.92], glsl: `
    p.xy = rot(0.70) * p.xy;
    vec2 q = p.xy - vec2(0.0, 0.46);
    vec2 r = vec2(ext(abs(length(q) - 0.29) - 0.085, p.z, 0.09, 0.05), GOLD);
    float s = min(seg2(p.xy, vec2(0.0, 0.10), vec2(0.0, -0.86), 0.075), min(seg2(p.xy, vec2(0.0, -0.78), vec2(0.24, -0.78), 0.07), seg2(p.xy, vec2(0.0, -0.54), vec2(0.18, -0.54), 0.07)));
    r = U(r, vec2(ext(s, p.z, 0.08, 0.04), GOLD));
    r = U(r, vec2(sph(p - vec3(0.0, 0.46, 0.0), 0.15), EMERALD));
    return r;` },
  eye: { view: [-0.34, 0.12, 0.98], glsl: `
    vec2 q = vec2(p.x, abs(p.y));
    float lid = length(q + vec2(0.0, 0.62)) - 1.12;
    vec2 r = vec2(ext(lid, p.z, 0.12, 0.06) * 0.85, GOLD);
    r = U(r, vec2(ext(lid + 0.09, p.z - 0.05, 0.11, 0.04) * 0.85, PEARL));
    r = U(r, vec2(ell(p - vec3(0, 0, 0.13), vec3(0.33, 0.33, 0.12)), EMERALD));
    r = U(r, vec2(ell(p - vec3(0, 0, 0.21), vec3(0.14, 0.14, 0.09)), GOLD));
    return r;` },
}

// The calendar shows the Hijri day of today, so there is one for every day of a month.
for (let day = 1; day <= 30; day++) models[`calendar_${day}`] = { ...models.calendar, text: String(day) };
