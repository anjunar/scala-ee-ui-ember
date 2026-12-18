// What a visitor's page costs: the display profile against the document editor, their sizes as a site serves them,
// and the time a server's Node needs for a page of the CMS (M1 of the CMS plan).
//
//   sbt --server "ember-profile-display/fullLinkJS" "ember-profile-document/fullLinkJS"
//   node benchmarks/display.mjs [--esbuild <path to esbuild's bin>] [--runs 200] [--bands 1,6,20]
//
// Sizes are byte statistics of the generated files; nothing here reads their source.
import { execFileSync } from 'node:child_process'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { brotliCompressSync, constants, gzipSync } from 'node:zlib'

const root = fileURLToPath(new URL('../', import.meta.url))
const argument = (name, otherwise) => {
  const at = process.argv.indexOf(`--${name}`)
  return at < 0 ? otherwise : process.argv[at + 1]
}
const runs = Number(argument('runs', '200'))
const bands = argument('bands', '1,6,20').split(',').map(Number)
const esbuild = argument('esbuild')
const output = resolve(root, 'target/display')
await mkdir(output, { recursive: true })

// The linker's output, and the same shortened as a site ships it.
async function size(name) {
  const linked = resolve(root, 'target/editor-profiles', name, 'main.js')
  const files = { linked }
  if (esbuild) {
    files.minified = resolve(output, `${name}.min.js`)
    execFileSync(process.execPath, [esbuild, linked, '--minify', '--format=esm', '--target=es2018',
      '--log-level=warning', `--outfile=${files.minified}`], { stdio: 'inherit' })
  }
  const sizes = {}
  for (const [kind, file] of Object.entries(files)) {
    const bytes = await readFile(file)
    sizes[kind] = { bytes: bytes.length, gzip: gzipSync(bytes, { level: 9 }).length,
      brotli: brotliCompressSync(bytes, { params: { [constants.BROTLI_PARAM_QUALITY]: 11 } }).length }
  }
  return sizes
}

const median = values => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)]
const round = value => Math.round(value * 1000) / 1000
function timed(body) {
  const started = performance.now()
  const result = body()
  return [performance.now() - started, result]
}
// First call cold, then warm: the median of the second half of the runs.
function measured(body) {
  const times = []
  for (let run = 0; run < runs; run++) times.push(timed(body)[0])
  return { first: round(times[0]), warm: round(median(times.slice(runs / 2))) }
}

const sizes = {}
for (const name of ['display', 'document']) sizes[name] = await size(name)

const started = performance.now()
const { profile } = await import(pathToFileURL(resolve(root, 'target/editor-profiles/display/main.js')).href)
const load = round(performance.now() - started)
const pages = []
for (const count of bands) {
  const json = profile.sample(count)
  profile.read(json)
  const plain = profile.render()
  const mounted = profile.page()
  pages.push({ bands: count, jsonBytes: Buffer.byteLength(json), htmlBytes: Buffer.byteLength(mounted),
    htmlGzip: gzipSync(mounted).length, plainBytes: Buffer.byteLength(plain),
    read: measured(() => profile.read(json)), session: measured(() => profile.session()),
    render: measured(() => profile.render()), page: measured(() => profile.page()) })
}

const report = { measuredAt: new Date().toISOString(), node: process.version, runs, load, sizes, pages }
await writeFile(resolve(output, 'display.json'), JSON.stringify(report, null, 2))
console.log(`Node ${process.version}, module loaded in ${load} ms, ${runs} runs each`)
console.table(Object.entries(sizes).flatMap(([name, kinds]) =>
  Object.entries(kinds).map(([kind, value]) => ({ profile: name, kind, ...value }))))
console.table(pages.map(page => ({ bands: page.bands, 'JSON B': page.jsonBytes, 'HTML B': page.htmlBytes,
  'HTML gzip B': page.htmlGzip, 'read ms': page.read.warm, 'session ms': page.session.warm,
  'render ms': page.render.warm, 'page ms': page.page.warm, 'page cold ms': page.page.first })))
