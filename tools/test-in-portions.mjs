// node tools/test-in-portions.mjs [projects per portion]
//
// Every test of every project, some projects at a time, each portion in an sbt server of its own. The Scala.js linker
// keeps what it linked for each project in the server's heap: all projects in one server run out of its 8 GB, and then
// whatever happens to run fails with it. A portion that fails does not stop the ones after it.
import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

// The root would run them all at once, and the JavaFX spike is left out of every gate (docs/JAVAFX-PLAN.md).
const apart = ['ember-root', 'ember-fx-spike']

/** The sbt IDs `sbt projects` names, without the ones that stand apart. */
export function projectIds(output) {
  const plain = output.replace(/\x1b\[[0-9;]*[A-Za-z]/g, '')
  const ids = [...plain.matchAll(/^\[info\]\s+(?:\*\s+)?(ember-[\w-]+)\s*$/gm)].map(match => match[1])
  return [...new Set(ids)].filter(id => !apart.includes(id)).sort()
}

export function portions(ids, size) {
  if (!Number.isInteger(size) || size < 1) throw new Error(`Not a number of projects: ${size}`)
  return Array.from({ length: Math.ceil(ids.length / size) }, (_, at) => ids.slice(at * size, (at + 1) * size))
}

const root = fileURLToPath(new URL('../', import.meta.url))
// sbt is a script on both systems, so it needs a shell; what is in the quotes means the same to sh and to cmd.
const sbt = (command, options) => spawnSync(`sbt --server "${command}"`, { cwd: root, shell: true, ...options })

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const listed = sbt('projects', { encoding: 'utf8', maxBuffer: 1 << 26, stdio: ['ignore', 'pipe', 'inherit'] })
  const ids = projectIds(listed.stdout ?? '')
  if (listed.status !== 0 || !ids.length) {
    console.error(listed.stdout)
    throw new Error('sbt named no projects')
  }
  const all = portions(ids, Number(process.argv[2] ?? 20))
  const failed = all.filter((portion, at) => {
    console.log(`\n=== Portion ${at + 1} of ${all.length}: ${portion.join(' ')}`)
    const run = sbt(portion.map(id => `${id}/Test/testOnly *`).join('; '), { stdio: ['ignore', 'inherit', 'inherit'] })
    sbt('shutdown', { stdio: 'ignore' })
    if (run.status !== 0) console.error(`=== Portion ${at + 1} failed`)
    return run.status !== 0
  })
  console.log(`\n=== ${ids.length} projects in ${all.length} portions, ${failed.length} failed`)
  process.exitCode = failed.length ? 1 : 0
}
