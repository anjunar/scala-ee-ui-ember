import { test } from 'node:test'
import assert from 'node:assert/strict'
import { portions, projectIds } from '../test-in-portions.mjs'

test('the projects are the ones sbt names, without the root, the spike and colours', () => {
  const output = [
    '[info] welcome to sbt 2.1.2', '[info] In file:/ember/', '\x1b[0m[\x1b[0minfo\x1b[0m] \t * ember-root',
    '[info] \t   ember-core', '[info] \t   ember-coreJVM', '[info] \t   ember-fx-spike', '[info] \t   ember-core', '[info]   ember-actions', '[success] ember-none'
  ].join('\n')
  assert.deepEqual(projectIds(output), ['ember-actions', 'ember-core', 'ember-coreJVM'])
})

test('every project is in one portion, in order', () => {
  assert.deepEqual(portions(['a', 'b', 'c', 'd', 'e'], 2), [['a', 'b'], ['c', 'd'], ['e']])
  assert.deepEqual(portions([], 3), [])
  assert.throws(() => portions(['a'], 0))
})
