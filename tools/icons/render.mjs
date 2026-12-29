// Renders the 3D icons with the graphics card, through Edge without a window.
// node tools/icons/render.mjs <work folder> [name,name]   -> app/src/main/res/drawable-nodpi/art_<name>.webp
import { execFile } from 'node:child_process'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { promisify } from 'node:util'
import { models } from './models.mjs'

const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe'
const SIZE = 320
// The same mosque for the card on Home and for the page of the Azan, where it fills half the screen.
const LARGE = { mosque_large: 'mosque' }
const here = dirname(fileURLToPath(import.meta.url))
const out = resolve(here, '../../app/src/main/res/drawable-nodpi')
const work = resolve(process.argv[2] ?? '.')
const wanted = process.argv[3]?.split(',') ?? [...Object.keys(models), ...Object.keys(LARGE)]

const scene = await readFile(join(here, 'scene.glsl'), 'utf8')
const jobs = wanted.map((name) => {
  const model = models[LARGE[name] ?? name]
  return { name, view: model.view, text: model.text, latin: model.latin, size: name === 'logo' ? 640 : LARGE[name] ? 800 : SIZE, shader: scene.replace('/*MODEL*/', model.glsl) }
})

const font = (await readFile(resolve(here, '../../app/src/main/res/font/quran.ttf'))).toString('base64')

const page = `<!doctype html><meta charset="utf-8"><body><script type="module">
const jobs = ${JSON.stringify(jobs)}
const results = {}
// How far every place is from the outline of a word, as a picture for the shader.
function wordField(job) {
  const n = 256, big = Object.assign(document.createElement('canvas'), { width: n, height: n }), c = big.getContext('2d')
  const face = (px) => c.font = job.latin ? '800 ' + px + 'px "Segoe UI"' : px + 'px quran'
  face(100); c.textBaseline = 'alphabetic'
  let b = c.measureText(job.text)
  const w = b.actualBoundingBoxLeft + b.actualBoundingBoxRight, h = b.actualBoundingBoxAscent + b.actualBoundingBoxDescent
  // A single number keeps clear of the edge of the page it stands on.
  face(100 * n * 0.92 / Math.max(w, job.latin ? h * 1.32 : h)); b = c.measureText(job.text)
  c.fillText(job.text, n / 2 + (b.actualBoundingBoxLeft - b.actualBoundingBoxRight) / 2, n / 2 + (b.actualBoundingBoxAscent - b.actualBoundingBoxDescent) / 2)
  const a = c.getImageData(0, 0, n, n).data, inside = new Uint8Array(n * n), out = new Uint8Array(n * n * 4), reach = 64
  for (let i = 0; i < n * n; i++) inside[i] = a[i * 4 + 3] > 127 ? 1 : 0
  const far = (which) => { // two passes of nearest places
    const px = new Int16Array(n * n).fill(-9999), py = new Int16Array(n * n).fill(-9999)
    for (let i = 0; i < n * n; i++) if (inside[i] === which) { px[i] = i % n; py[i] = (i / n) | 0 }
    const d = (i, x, y) => (px[i] - x) ** 2 + (py[i] - y) ** 2
    const look = (x, y, dx, dy) => { const u = x + dx, v = y + dy; if (u < 0 || v < 0 || u >= n || v >= n) return; const i = y * n + x, j = v * n + u; if (d(j, x, y) < d(i, x, y)) { px[i] = px[j]; py[i] = py[j] } }
    for (let k = 0; k < 2; k++) {
      for (let y = 0; y < n; y++) { for (let x = 0; x < n; x++) for (const o of [[-1, 0], [0, -1], [-1, -1], [1, -1]]) look(x, y, ...o); for (let x = n - 1; x >= 0; x--) look(x, y, 1, 0) }
      for (let y = n - 1; y >= 0; y--) { for (let x = n - 1; x >= 0; x--) for (const o of [[1, 0], [0, 1], [-1, 1], [1, 1]]) look(x, y, ...o); for (let x = 0; x < n; x++) look(x, y, -1, 0) }
    }
    return (i) => Math.sqrt(d(i, i % n, (i / n) | 0))
  }
  const toInk = far(1), toPaper = far(0)
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) {
    const i = y * n + x, away = inside[i] ? -(toPaper(i) - 0.5) : toInk(i) - 0.5, j = ((n - 1 - y) * n + x) * 4
    out[j] = Math.max(0, Math.min(255, 127.5 - away / reach * 255)); out[j + 3] = 255
  }
  return [n, out]
}
document.fonts.add(await new FontFace('quran', 'url(data:font/ttf;base64,${font})').load())
for (const job of jobs) {
  const side = job.size * 3
  const canvas = Object.assign(document.createElement('canvas'), { width: side, height: side })
  const gl = canvas.getContext('webgl', { alpha: true, premultipliedAlpha: true, preserveDrawingBuffer: true })
  const compile = (type, text) => {
    const shader = gl.createShader(type); gl.shaderSource(shader, text); gl.compileShader(shader)
    if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) throw new Error(job.name + ': ' + gl.getShaderInfoLog(shader))
    return shader
  }
  try {
    const program = gl.createProgram()
    gl.attachShader(program, compile(gl.VERTEX_SHADER, 'attribute vec2 a; void main() { gl_Position = vec4(a, 0.0, 1.0); }'))
    gl.attachShader(program, compile(gl.FRAGMENT_SHADER, job.shader))
    gl.linkProgram(program); gl.useProgram(program)
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW)
    gl.enableVertexAttribArray(0); gl.bindAttribLocation(program, 0, 'a'); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0)
    gl.viewport(0, 0, side, side)
    gl.uniform2f(gl.getUniformLocation(program, 'res'), side, side)
    gl.uniform3f(gl.getUniformLocation(program, 'view'), ...job.view)
    if (job.text) {
      const [n, field] = wordField(job)
      gl.bindTexture(gl.TEXTURE_2D, gl.createTexture())
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, n, n, 0, gl.RGBA, gl.UNSIGNED_BYTE, field)
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v)
    }
    gl.enable(gl.SCISSOR_TEST)
    for (let y = 0; y < side; y += 160) { gl.scissor(0, y, side, 160); gl.drawArrays(gl.TRIANGLES, 0, 3); gl.finish() }
    const small = Object.assign(document.createElement('canvas'), { width: job.size, height: job.size })
    const c = small.getContext('2d'); c.imageSmoothingQuality = 'high'; c.drawImage(canvas, 0, 0, job.size, job.size)
    results[job.name] = small.toDataURL('image/webp', 0.9)
    job.canvas = small
  } catch (error) { results['error_' + job.name] = String(error) }
  gl.getExtension('WEBGL_lose_context').loseContext()
}
// One picture of everything, half on dark and half on light, to look at.
const good = jobs.filter((job) => job.canvas), columns = Math.min(8, Math.max(good.length, 1)), cell = good.length > 8 ? 170 : 300
const sheet = Object.assign(document.createElement('canvas'), { width: columns * cell, height: Math.ceil(good.length / columns) * cell })
const s = sheet.getContext('2d')
good.forEach((job, i) => {
  const x = (i % columns) * cell, y = Math.floor(i / columns) * cell
  s.fillStyle = i % 2 ? '#10231c' : '#f3f6f1'; s.fillRect(x, y, cell, cell); s.drawImage(job.canvas, x + 10, y + 10, cell - 20, cell - 20)
})
if (good.length) results.sheet = sheet.toDataURL('image/png')
document.body.innerHTML = '<pre id="r">' + JSON.stringify(results) + '</pre>'
</script>`

await mkdir(work, { recursive: true })
await mkdir(out, { recursive: true })
const file = join(work, 'icons.html')
await writeFile(file, page)
const { stdout } = await promisify(execFile)(EDGE, [
  '--headless=new', '--no-first-run', '--disable-extensions', `--user-data-dir=${join(work, 'edge')}`,
  '--ignore-gpu-blocklist', '--force_high_performance_gpu', '--enable-unsafe-swiftshader', '--virtual-time-budget=100000', '--dump-dom', pathToFileURL(file).href,
], { maxBuffer: 1 << 28, timeout: 110_000 })
const text = stdout.match(/<pre id="r">(.*?)<\/pre>/s)?.[1]
if (!text) throw new Error('no result from Edge: ' + stdout.slice(0, 300))
let total = 0
for (const [name, value] of Object.entries(JSON.parse(text.replaceAll('&gt;', '>').replaceAll('&lt;', '<').replaceAll('&amp;', '&')))) {
  if (name.startsWith('error_')) { console.error(value); process.exitCode = 1; continue }
  const bytes = Buffer.from(value.split(',')[1], 'base64')
  if (name === 'sheet') await writeFile(join(work, 'sheet.png'), bytes)
  else { await writeFile(join(out, `art_${name}.webp`), bytes); total += bytes.length }
}
console.log(`${wanted.length} icons, ${Math.round(total / 1024)} KB`)
