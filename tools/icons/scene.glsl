precision highp float;
uniform vec2 res;
uniform vec3 view; // yaw, pitch, zoom
uniform sampler2D ink; // distance to a written word, for models with a text

// Materials
#define GOLD 1.0
#define EMERALD 2.0
#define PEARL 3.0
#define INK 4.0
#define GLOW 5.0
#define ROSE 6.0
#define WATER 7.0
#define FLAME 8.0
#define SKIN 9.0
#define DATE 10.0
#define FACE 11.0
#define HAIR 12.0

mat2 rot(float a) { float c = cos(a), s = sin(a); return mat2(c, -s, s, c); }
float smin(float a, float b, float k) { float h = max(k - abs(a - b), 0.0) / k; return min(a, b) - h * h * k * 0.25; }
vec2 U(vec2 a, vec2 b) { return a.x < b.x ? a : b; }

float sph(vec3 p, float r) { return length(p) - r; }
float ell(vec3 p, vec3 r) { float a = length(p / r), b = length(p / (r * r)); return a * (a - 1.0) / b; }
float box(vec3 p, vec3 b, float r) { vec3 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r; }
float cyl(vec3 p, float h, float r, float e) { vec2 d = vec2(length(p.xz) - r, abs(p.y) - h) + e; return min(max(d.x, d.y), 0.0) + length(max(d, 0.0)) - e; }
float tor(vec3 p, float R, float r) { return length(vec2(length(p.xz) - R, p.y)) - r; }
float torz(vec3 p, float R, float r) { return length(vec2(length(p.xy) - R, p.z)) - r; }
float cap(vec3 p, vec3 a, vec3 b, float r) { vec3 q = p - a, d = b - a; return length(q - d * clamp(dot(q, d) / dot(d, d), 0.0, 1.0)) - r; }
float cone(vec3 p, float h, float r1, float r2) {
  vec2 q = vec2(length(p.xz), p.y), k1 = vec2(r2, h), k2 = vec2(r2 - r1, 2.0 * h);
  vec2 ca = vec2(q.x - min(q.x, q.y < 0.0 ? r1 : r2), abs(q.y) - h);
  vec2 cb = q - k1 + k2 * clamp(dot(k1 - q, k2) / dot(k2, k2), 0.0, 1.0);
  return (cb.x < 0.0 && ca.y < 0.0 ? -1.0 : 1.0) * sqrt(min(dot(ca, ca), dot(cb, cb)));
}
// A flat outline given thickness, with soft edges; puff makes it bulge like a cushion.
float ext(float d, float z, float h, float r) { vec2 w = vec2(d + r, abs(z) - h + r); return min(max(w.x, w.y), 0.0) + length(max(w, 0.0)) - r; }
float puff(float d, float z, float r) { return (length(vec2(max(d + r, 0.0), z)) - r) * 0.8; }

float moon2(vec2 p, float d, float ra, float rb) {
  p.y = abs(p.y);
  float a = (ra * ra - rb * rb + d * d) / (2.0 * d), b = sqrt(max(ra * ra - a * a, 0.0));
  if (d * (p.x * b - p.y * a) > d * d * max(b - p.y, 0.0)) return length(p - vec2(a, b));
  return max(length(p) - ra, -(length(p - vec2(d, 0.0)) - rb));
}
float star2(vec2 p, float r, float n, float m) {
  float an = 3.141593 / n, en = 3.141593 / m;
  vec2 acs = vec2(cos(an), sin(an)), ecs = vec2(cos(en), sin(en));
  float bn = mod(atan(p.x, p.y), 2.0 * an) - an;
  p = length(p) * vec2(cos(bn), abs(sin(bn)));
  p -= r * acs;
  p += ecs * clamp(-dot(p, ecs), 0.0, r * acs.y / ecs.y);
  return length(p) * sign(p.x);
}
float heart2(vec2 p) {
  p.x = abs(p.x);
  if (p.y + p.x > 1.0) return length(p - vec2(0.25, 0.75)) - 0.353553;
  vec2 a = p - vec2(0.0, 1.0), b = p - 0.5 * max(p.x + p.y, 0.0);
  return sqrt(min(dot(a, a), dot(b, b))) * sign(p.x - p.y);
}
// Pointed mihrab arch standing on y = -h, springing at y = 0.
float arch2(vec2 p, float w, float c, float h) {
  float d = p.y > 0.0 ? length(vec2(abs(p.x) + c, p.y)) - (w + c) : abs(p.x) - w;
  return max(d, -h - p.y);
}
// The outline of a square with round corners, b from the middle to a side.
float sq2(vec2 p, float b, float r) { vec2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
float seg2(vec2 p, vec2 a, vec2 b, float r) { vec2 q = p - a, d = b - a; return length(q - d * clamp(dot(q, d) / dot(d, d), 0.0, 1.0)) - r; }

// The written word, one unit wide to each side of the middle.
float ink2(vec2 p) {
  vec2 q = clamp(p, -1.0, 1.0);
  return (0.5 - texture2D(ink, q * 0.5 + 0.5).r) * 0.5 + length(p - q);
}

vec2 map(vec3 p) {
  /*MODEL*/
}

vec3 normal(vec3 p) {
  vec2 e = vec2(0.0012, -0.0012);
  return normalize(e.xyy * map(p + e.xyy).x + e.yyx * map(p + e.yyx).x + e.yxy * map(p + e.yxy).x + e.xxx * map(p + e.xxx).x);
}
// A small photo studio: soft sky, one large light above left, one strip on the right.
vec3 env(vec3 d) {
  vec3 c = mix(vec3(0.10, 0.13, 0.12), vec3(0.62, 0.70, 0.68), smoothstep(-0.5, 0.9, d.y));
  c += vec3(2.6, 2.4, 2.1) * smoothstep(0.72, 0.95, dot(d, normalize(vec3(-0.5, 0.75, 0.55))));
  c += vec3(1.0, 1.05, 1.1) * smoothstep(0.80, 0.93, dot(d, normalize(vec3(0.92, 0.15, 0.35))));
  c += vec3(0.30, 0.22, 0.10) * smoothstep(0.1, 1.0, -d.y);
  return c;
}
float shadow(vec3 p, vec3 l) {
  float s = 1.0, t = 0.03;
  for (int i = 0; i < 26; i++) { float h = map(p + l * t).x; s = min(s, 9.0 * h / t); t += clamp(h, 0.02, 0.12); if (s < 0.01 || t > 2.2) break; }
  return smoothstep(0.0, 1.0, s);
}
float occlusion(vec3 p, vec3 n) {
  float o = 0.0, k = 1.0;
  for (int i = 1; i <= 5; i++) { float h = 0.055 * float(i); o += (h - map(p + n * h).x) * k; k *= 0.72; }
  return clamp(1.0 - 1.7 * o, 0.0, 1.0);
}
vec3 aces(vec3 x) { return clamp(x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0); }

vec3 shade(vec3 p, vec3 rd, float m) {
  vec3 n = normal(p), l = normalize(vec3(-0.5, 0.75, 0.55)), r = reflect(rd, n);
  float ao = occlusion(p, n), sh = shadow(p + n * 0.01, l), nl = max(dot(n, l), 0.0);
  float fr = pow(1.0 - max(dot(n, -rd), 0.0), 5.0);
  float glint = pow(max(dot(n, normalize(l - rd)), 0.0), 90.0);
  if (m < 1.5) { // polished gold
    vec3 g = vec3(1.0, 0.56, 0.13);
    return g * env(r) * mix(0.55, 1.0, ao) * (0.65 + 0.35 * sh) + g * (0.10 + 0.34 * nl * sh) + vec3(1.0, 0.82, 0.5) * (fr * 0.35 + glint * sh * 0.8);
  }
  vec3 a = vec3(0.80, 0.755, 0.66); // pearl
  float gloss = 0.35;
  if (m < 2.5) { a = vec3(0.004, 0.125, 0.074); gloss = 0.85; }
  else if (m < 3.5) { }
  else if (m < 4.5) { a = vec3(0.018, 0.022, 0.026); gloss = 0.45; }
  else if (m < 5.5) return vec3(1.7, 1.12, 0.45) * (0.75 + 0.5 * max(dot(n, -rd), 0.0));
  else if (m < 6.5) { a = vec3(0.62, 0.05, 0.11); gloss = 0.7; }
  else if (m < 7.5) { a = vec3(0.02, 0.22, 0.46); gloss = 1.1; }
  else if (m < 8.5) return mix(vec3(1.9, 0.95, 0.22), vec3(1.05, 0.22, 0.03), smoothstep(-0.7, 0.75, p.y)) * (0.55 + 0.55 * max(dot(n, -rd), 0.0)) + glint * 0.6;
  else if (m < 9.5) { a = vec3(0.92, 0.55, 0.58); gloss = 0.4; }
  else if (m < 10.5) { a = vec3(0.21, 0.055, 0.018); gloss = 0.9; }
  else if (m < 11.5) { a = vec3(0.60, 0.36, 0.22); gloss = 0.3; }
  else { a = vec3(0.050, 0.018, 0.010); gloss = 0.5; }
  vec3 dif = a * (vec3(2.5, 2.35, 2.1) * nl * sh + mix(vec3(0.28, 0.24, 0.18), vec3(0.62, 0.72, 0.74), 0.5 + 0.5 * n.y) * ao);
  float rim = pow(1.0 - max(dot(n, -rd), 0.0), 3.0);
  if (m > 6.5 && m < 7.5) dif += a * vec3(0.8, 1.1, 1.2) * smoothstep(0.4, -0.7, p.y);
  return dif + env(r) * (0.045 + fr) * gloss * ao + a * rim * 0.8 + glint * gloss * sh * 1.2;
}

void main() {
  vec2 uv = (gl_FragCoord.xy * 2.0 - res) / res.y / view.z;
  vec3 ro = vec3(uv * 1.0, 6.0), rd = vec3(uv * 0.055, -1.0);
  rd = normalize(rd);
  mat2 px = rot(view.y), yw = rot(view.x);
  ro.yz = px * ro.yz; rd.yz = px * rd.yz; ro.xz = yw * ro.xz; rd.xz = yw * rd.xz;
  float t = 3.0, m = -1.0;
  for (int i = 0; i < 150; i++) {
    vec2 h = map(ro + rd * t);
    if (h.x < 0.0006) { m = h.y; break; }
    t += h.x * 0.82;
    if (t > 9.5) break;
  }
  if (m < 0.0) { gl_FragColor = vec4(0.0); return; }
  // The lights stay with the camera, so every icon is lit from the same side.
  gl_FragColor = vec4(pow(aces(shade(ro + rd * t, rd, m) * 0.70), vec3(1.0 / 2.2)), 1.0);
}
