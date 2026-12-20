import { test, expect } from '@playwright/test'

// Regions (`ember-browser-sdt`): the document editor over a page whose layout and content are apart. Whatever is typed is
// content, the layout's regions have a frame, and a region goes for good only where an author says so.

async function openEditor(page, { language = 'de', ribbon = true, design = true, inspector = false } = {}) {
  await page.goto('/regions')
  await page.waitForFunction(() => window.ready === true)
  const error = await page.evaluate(
    ([l, r, d, i]) => window.regions.mount(document.getElementById('root'), l, r, d, i),
    [language, ribbon, design, inspector]
  )
  expect(error).toBe('')
  await settle(page)
}

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.regions[method](...values), [name, args])

const regions = (page) => call(page, 'regions')

async function caret(page, words, offset) {
  await call(page, 'caret', words, offset)
  await settle(page)
}

const command = (page, id) =>
  page.locator(`.ember-ribbon [data-command="${id}"], .ember-toolbar [data-command="${id}"]`).first()

const frames = (page) => page.locator('.ember-region-frame')
const name = (page) => page.locator('.ember-region-name')
const question = (page) => page.locator('.ember-region-question')
const dialog = (page) => page.locator('dialog.ember-form-dialog')

const DESIGNED = [
  'title: Willkommen (Placed)',
  'intro: Schön, dass Sie da sind.|Sehen Sie sich um. (Placed)',
  'more: Mehr erfahren Sie unten. (InRest)',
]

test.use({ viewport: { width: 1280, height: 900 } })

test.describe('the regions of a page', () => {
  test('have a frame where the layout places them, and the rest a name', async ({ page }) => {
    await openEditor(page)
    expect(await regions(page)).toEqual(DESIGNED)
    await caret(page, 'Schön', 2)
    await expect(frames(page)).toHaveCount(1)
    await expect(name(page)).toHaveText('Schön, dass Sie da sind. Sehen Sie sich…')
    const [outer, inner] = await page.evaluate(() =>
      ['.ember-region-frame', '#root [data-ember-region="intro"]'].map((selector) => {
        const box = document.querySelector(selector).getBoundingClientRect()
        return [box.x, box.y, box.width, box.height].map(Math.round)
      })
    )
    expect(Math.abs(outer[0] + 3 - inner[0])).toBeLessThanOrEqual(1)
    expect(Math.abs(outer[1] + 3 - inner[1])).toBeLessThanOrEqual(1)
    expect(Math.abs(outer[2] - 6 - inner[2])).toBeLessThanOrEqual(1)
    await expect(page.locator('.ember-region-rest')).toHaveText('Übrige Inhalte')
    // What stands in the rest is text like any other.
    await caret(page, 'Mehr', 2)
    await expect(frames(page)).toHaveCount(0)
  })

  test('keep their frame in an editor over the whole window, wherever that stands on the site', async ({ page }) => {
    await openEditor(page)
    const cut = async () => {
      await caret(page, 'Schön', 2)
      const clip = await page.evaluate(() => document.querySelector('.ember-region-layer').style.clipPath)
      const points = clip.match(/-?[\d.]+px -?[\d.]+px/g).map((point) => point.split(' ').map(parseFloat))
      return [Math.min(...points.map(([x]) => x)), Math.max(...points.map(([x]) => x))]
    }
    // A scrolling box beside the site's menu cuts an editor in it, but not one that is fixed to the window.
    await page.evaluate(() => {
      const main = document.createElement('main')
      main.style.cssText = 'margin-left:300px;width:600px;height:800px;overflow:auto'
      const root = document.getElementById('root')
      root.before(main)
      main.append(root)
      root.style.width = '900px'
    })
    const box = await page.evaluate(() => {
      const { left, right } = document.querySelector('main').getBoundingClientRect()
      return [left, right]
    })
    expect(await cut()).toEqual(box)
    await page.evaluate(() => {
      document.getElementById('root').style.cssText = 'position:fixed;inset:0;overflow:auto'
    })
    const [left, right] = await cut()
    expect(left).toBeLessThan(20)
    expect(right).toBeGreaterThan(1200)
  })

  test('are not to be seen on a page whose layout says nothing', async ({ page }) => {
    await openEditor(page, { design: false })
    await caret(page, 'Schön', 2)
    await expect(frames(page)).toHaveCount(0)
    await expect(page.locator('.ember-region-rest')).toHaveCount(0)
    await page.keyboard.type('!')
    expect((await regions(page))[1]).toBe('intro: Sc!hön, dass Sie da sind.|Sehen Sie sich um. (InRest)')
    expect(await call(page, 'problem')).toBe('')
  })

  test('take what is typed into the layout', async ({ page }) => {
    await openEditor(page)
    // The empty line of the layout, by the keyboard: behind the region above it.
    await caret(page, 'Sehen', 18)
    await page.keyboard.press('ArrowDown')
    await page.keyboard.type('Neu hier')
    await settle(page)
    expect(await regions(page)).toEqual([DESIGNED[0], DESIGNED[1], 'r: Neu hier (Placed)', DESIGNED[2]])
    await expect(name(page)).toHaveText('Neu hier')
    expect(await call(page, 'problem')).toBe('')
    // The first letter makes the region, a step of its own; the others are typed into it.
    await page.keyboard.press('ControlOrMeta+z')
    await page.keyboard.press('ControlOrMeta+z')
    expect(await regions(page)).toEqual(DESIGNED)
  })

  test('take what an input method wrote, as one step', { tag: '@chromium' }, async ({ page }) => {
    await openEditor(page)
    await caret(page, 'Sehen', 18)
    await page.keyboard.press('ArrowDown')
    const client = await page.context().newCDPSession(page)
    await client.send('Input.imeSetComposition', { text: 'に', selectionStart: 1, selectionEnd: 1 })
    await client.send('Input.imeSetComposition', { text: 'にほん', selectionStart: 3, selectionEnd: 3 })
    await settle(page)
    await client.send('Input.insertText', { text: '日本' })
    await expect.poll(() => regions(page)).toEqual([DESIGNED[0], DESIGNED[1], 'r: 日本 (Placed)', DESIGNED[2]])
    expect(await call(page, 'problem')).toBe('')
    await page.keyboard.type('!')
    expect((await regions(page))[2]).toBe('r: 日本! (Placed)')
    await page.keyboard.press('ControlOrMeta+z')
    await page.keyboard.press('ControlOrMeta+z')
    await expect.poll(() => regions(page)).toEqual(DESIGNED)
  })

  test('are placed, hidden and taken back from the ribbon', async ({ page }) => {
    await openEditor(page)
    await caret(page, 'Schön', 2)
    await page.locator('.ember-ribbon [data-command="region-place"], .ember-ribbon [data-menu="region-place"]').first().click()
    const menu = page.locator('.ember-ribbon [popover]:popover-open')
    await expect(menu).toContainText('Willkommen (platziert)')
    await menu.getByText('Mehr erfahren Sie unten.', { exact: true }).click()
    expect((await regions(page))[2]).toBe('more: Mehr erfahren Sie unten. (Placed)')
    await caret(page, 'Mehr', 2)
    await expect(name(page)).toHaveText('Mehr erfahren Sie unten.')
    await command(page, 'region-release').click()
    expect(await regions(page)).toEqual(DESIGNED)
    await caret(page, 'Schön', 2)
    await command(page, 'region-hide').click()
    expect((await regions(page)).find((found) => found.startsWith('intro'))).toContain('(Hidden)')
    await expect(page.locator('#root')).not.toContainText('Schön, dass Sie da sind.')
    expect(await call(page, 'problem')).toBe('')
  })

  test('move up and down from the inspector', async ({ page }) => {
    await openEditor(page, { inspector: true })
    const move = (id) => page.locator(`.ember-inspector [data-item="${id}"]`)
    await caret(page, 'Schön', 2)
    await expect(move('region-down')).toBeEnabled()
    await move('region-up').click()
    await settle(page)
    expect(await page.evaluate(() => document.querySelector('#root h1').previousElementSibling.textContent)).toContain('Sehen Sie sich um.')
    await expect(move('region-up')).toBeDisabled()
    await expect(name(page)).toHaveText('Schön, dass Sie da sind. Sehen Sie sich…')
    // What stands in the rest stands in the order of the content.
    await caret(page, 'Mehr', 2)
    await expect(move('region-up')).toBeDisabled()
    await page.keyboard.press('ControlOrMeta+z')
    expect(await regions(page)).toEqual(DESIGNED)
    expect(await call(page, 'problem')).toBe('')
  })

  test('a command that stands in two sections of the inspector is one button', async ({ page }) => {
    await openEditor(page, { inspector: true })
    const move = (section) => page.locator(`.ember-inspector [data-section="${section}"] [data-item="region-up"]`)
    await caret(page, 'Schön', 2)
    await expect(move('region')).toHaveCount(1)
    await caret(page, 'Mehr', 2)
    await expect(move('near')).toBeVisible()
    await expect(move('region')).toHaveCount(0)
    await expect(page.locator('.ember-inspector [data-section="region"] [data-item="region-down"]')).toBeVisible()
    // Nobody sees the first one any more.
    await page.locator('.ember-inspector [data-section="near"] .ember-inspector__heading').click()
    await expect(move('region')).toBeVisible()
  })

  test('have every command in their group of the ribbon', async ({ page }) => {
    await openEditor(page)
    await expect(command(page, 'region-up')).toBeVisible()
    await expect(page.locator('.ember-ribbon [role="tab"]', { hasText: 'Weitere' })).toHaveCount(0)
  })

  test('have a frame that stays below the commands where the page scrolls in itself', async ({ page }) => {
    await openEditor(page)
    await page.addStyleTag({ content: '#root .ember-document-editor__surface { height: 6rem !important; min-height: 0 !important; overflow: auto !important; }' })
    await caret(page, 'Schön', 2)
    const cut = () => page.evaluate(() => {
      const top = Number(/polygon\([^ ]+ ([\d.]+)px/.exec(document.querySelector('.ember-region-layer').style.clipPath)[1])
      return Math.round(document.querySelector('#root .ember-document-editor__surface').getBoundingClientRect().top - top)
    })
    await page.locator('#root .ember-document-editor__surface').evaluate((surface) => { surface.scrollTop = 0 })
    await settle(page)
    await expect.poll(cut).toBe(18)
    await page.locator('#root .ember-document-editor__surface').evaluate((surface) => { surface.scrollTop = 20 })
    await settle(page)
    await expect.poll(cut).toBe(0)
  })

  test('are split and joined', async ({ page }) => {
    await openEditor(page)
    await caret(page, 'Sehen', 0)
    await command(page, 'region-split').click()
    expect(await regions(page)).toEqual([
      DESIGNED[0],
      'intro: Schön, dass Sie da sind. (Placed)',
      'r: Sehen Sie sich um. (Placed)',
      DESIGNED[2],
    ])
    await expect(name(page)).toHaveText('Sehen Sie sich um.')
    await caret(page, 'Schön', 1)
    await command(page, 'region-join').click()
    expect(await regions(page)).toEqual(DESIGNED)
  })

  test('are deleted for good after a question', async ({ page }) => {
    await openEditor(page)
    await caret(page, 'Mehr', 2)
    await command(page, 'region-delete').click()
    await expect(dialog(page)).toContainText('„Mehr erfahren Sie unten.“ ist dann auf allen Geräten und in allen Sprachen weg.')
    await dialog(page).getByRole('button', { name: 'Abbrechen' }).click()
    expect(await regions(page)).toEqual(DESIGNED)
    await command(page, 'region-delete').click()
    await dialog(page).getByRole('button', { name: 'Löschen' }).click()
    await expect(dialog(page)).toHaveCount(0)
    expect(await regions(page)).toEqual(DESIGNED.slice(0, 2))
    expect(await call(page, 'deleted')).toEqual(['more'])
    await page.keyboard.press('ControlOrMeta+z')
    expect(await regions(page)).toEqual(DESIGNED)
  })

  test('stay when their place is deleted, and the editor asks', async ({ page }) => {
    await openEditor(page)
    await call(page, 'select', 'intro')
    await page.keyboard.press('Delete')
    await settle(page)
    const returned = 'intro: Schön, dass Sie da sind.|Sehen Sie sich um. (InRest)'
    expect(await regions(page)).toEqual([DESIGNED[0], returned, DESIGNED[2]])
    await expect(question(page)).toContainText('steht jetzt bei den übrigen Inhalten')
    await question(page).locator('[data-region-action="keep"]').click()
    await expect(question(page)).toHaveCount(0)
    expect(await regions(page)).toEqual([DESIGNED[0], returned, DESIGNED[2]])
    await page.keyboard.press('ControlOrMeta+z')
    expect(await regions(page)).toEqual(DESIGNED)
    // The other answer, as one step with the edit.
    await call(page, 'select', 'intro')
    await page.keyboard.press('Delete')
    await question(page).locator('[data-region-action="delete"]').click()
    await expect(question(page)).toHaveCount(0)
    expect(await regions(page)).toEqual([DESIGNED[0], DESIGNED[2]])
    expect(await call(page, 'deleted')).toEqual(['intro'])
    await page.keyboard.press('ControlOrMeta+z')
    expect(await regions(page)).toEqual(DESIGNED)
  })

  test('work from the toolbar, in English', async ({ page }) => {
    await openEditor(page, { language: 'en', ribbon: false })
    await caret(page, 'Schön', 2)
    await page.locator('.ember-toolbar [data-command="region-insert"]').click()
    await page.keyboard.type('News')
    expect(await regions(page)).toEqual([DESIGNED[0], DESIGNED[1], 'r: News (Placed)', DESIGNED[2]])
    await expect(page.locator('.ember-region-rest')).toHaveText('Other content')
  })
})
