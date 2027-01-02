import { test, expect } from '@playwright/test'

// What a web page is made of, in the editor's island: the way to the caret in the status bar, a level chosen with Escape or
// a click, its frame, the whole structure on request, and an inspector that is about the chosen level.

async function open(page) {
  const problems = []
  page.on('pageerror', (error) => problems.push(String(error)))
  await page.goto('/island')
  await page.waitForFunction(() => window.ready === true)
  await page.evaluate(() => window.island.mount(document.getElementById('root'), false, null))
  await expect(surface(page)).toBeVisible()
  await settle(page)
  return problems
}

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const surface = (page) => page.locator('ember-page-editor .ember-document-editor__surface')
const step = (page, name, at = 0) => page.locator('[data-status="path"] > button', { hasText: name }).nth(at)
const level = (page, name) => page.locator('.ember-inspector__level').getByText(name, { exact: true })
const names = (page) => page.locator('.ember-structure-name').allTextContents()

// The steps of the way to the caret, the chosen one in brackets.
const path = (page) =>
  page
    .locator('[data-status="path"] > button')
    .evaluateAll((steps) => steps.map((one) => (one.hasAttribute('aria-current') ? `[${one.textContent}]` : one.textContent)))

const sections = (page) =>
  page.locator('.ember-inspector section[data-section]').evaluateAll((all) => all.map((one) => one.dataset.section))

const frames = (page, look) => page.locator(`.ember-structure-frame[data-look="${look}"]`)

// The ribbon's list closes when its page moves: it is opened and used in one go.
async function insertGrid(page, size) {
  await page.locator('.ember-ribbon [role="tab"]', { hasText: 'Layout' }).click()
  await settle(page)
  await page.evaluate(
    (value) =>
      new Promise((resolve) => {
        document.querySelector('.ember-ribbon [data-menu="grid-insert"], .ember-ribbon [data-command="grid-insert"]').click()
        requestAnimationFrame(() => {
          document.querySelector(`.ember-ribbon__cell[data-value="${value}"]`).click()
          resolve()
        })
      }),
    size
  )
  await settle(page)
}

// A grid in the first cell of a grid, and the caret in the second cell of the inner one.
async function nested(page) {
  await surface(page).getByText('Sehen Sie sich um.', { exact: true }).click()
  await insertGrid(page, '1x2')
  await insertGrid(page, '1x3')
  await page.keyboard.type('Eins')
  await page.keyboard.press('Tab')
  await page.keyboard.type('Zwei')
  await settle(page)
}

test.use({ viewport: { width: 1400, height: 1000 } })

test('the status bar shows the way to the caret, and Escape chooses the level around', async ({ page }) => {
  const problems = await open(page)
  await nested(page)
  expect(await path(page)).toEqual(['Band · Hauptinhalt', 'Raster', 'Zelle 1', 'Raster', 'Zelle 2', '[Absatz]'])
  await expect(frames(page, 'chosen')).toHaveCount(0)
  await page.keyboard.press('Escape')
  await expect.poll(() => path(page)).toContain('[Zelle 2]')
  await page.keyboard.press('Escape')
  await expect.poll(() => path(page)).toEqual(['Band · Hauptinhalt', 'Raster', 'Zelle 1', '[Raster]', 'Zelle 2', 'Absatz'])
  await settle(page)
  await expect(frames(page, 'chosen')).toHaveCount(1)
  await expect(frames(page, 'part')).toHaveCount(3)
  expect(await names(page)).toEqual(['Raster'])
  // Out to the band, where it ends, and back to the caret with one key.
  for (let times = 0; times < 5; times++) await page.keyboard.press('Escape')
  await expect.poll(() => path(page)).toContain('[Band · Hauptinhalt]')
  await page.keyboard.press('Enter')
  await expect.poll(() => path(page)).toContain('[Absatz]')
  await page.keyboard.type('!')
  await expect(surface(page)).toContainText('Zwei!')
  expect(problems).toEqual([])
})

test('a click on a step chooses an outer grid, which no cell with the caret leads to', async ({ page }) => {
  await open(page)
  await nested(page)
  await step(page, 'Raster', 0).hover()
  await settle(page)
  await expect(frames(page, 'pointed')).toHaveCount(1)
  await step(page, 'Raster', 0).click()
  await expect.poll(() => path(page)).toEqual(['Band · Hauptinhalt', '[Raster]', 'Zelle 1', 'Raster', 'Zelle 2', 'Absatz'])
  await expect(page.locator('.ember-inspector__subject')).toHaveText('Raster · 2 Spalten')
  await expect(page.locator('.ember-inspector [data-key="grid-columns"] input, .ember-inspector input[name="grid-columns"]').or(page.getByLabel('Anteile der Spalten'))).toHaveValue('1 : 1')
  await page.mouse.move(600, 700)
  await settle(page)
  await expect(frames(page, 'pointed')).toHaveCount(0)
  await expect(frames(page, 'part')).toHaveCount(2)
  // The document has the focus still: Escape goes on from there.
  await page.keyboard.press('Escape')
  await expect.poll(() => path(page)).toContain('[Band · Hauptinhalt]')
})

test('the inspector has the fields of the chosen level alone, in the lengths of the web', async ({ page }) => {
  // The region the words stand in is made a moment after they are written.
  const content = ['text', 'paragraph', 'looks', 'region']
  await open(page)
  await nested(page)
  await expect.poll(() => sections(page)).toEqual(content)
  await expect(page.getByLabel('Abstand davor')).toHaveValue('0 px')
  await expect(page.locator('.ember-inspector__level')).toHaveText(['Absatz', 'Zelle', 'Raster', 'Raster außen', 'Band'])
  await level(page, 'Zelle').click()
  await expect.poll(() => sections(page)).toEqual(['grid-cell', 'table-grid'])
  await level(page, 'Raster').click()
  await expect.poll(() => sections(page)).toEqual(['grid', 'grid-format', 'grid-lines', 'grid-cells'])
  await level(page, 'Band').click()
  await expect.poll(() => sections(page)).toEqual(['band', 'band-space', 'band-behind'])
  await level(page, 'Absatz').click()
  await expect.poll(() => sections(page)).toEqual(content)
  await expect(page.locator('.ember-inspector')).not.toContainText(' cm')
})

test('what is typed goes to the caret, and Delete takes the chosen grid away', async ({ page }) => {
  await open(page)
  await nested(page)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await page.keyboard.type('mal')
  await expect(surface(page)).toContainText('Zweimal')
  await expect(surface(page)).toContainText('Eins')
  await expect.poll(() => path(page)).toContain('[Absatz]')
  // Another column, and the grid is still the chosen one.
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await settle(page)
  await page.locator('.ember-inspector button', { hasText: 'Spalte rechts' }).click()
  await settle(page)
  await expect(frames(page, 'part')).toHaveCount(4)
  await page.keyboard.press('Delete')
  await expect.poll(async () => (await path(page)).filter((one) => one.includes('Raster')).length).toBe(1)
})

test('the whole structure shows on request, empty cells too, and a click on a name chooses its level', async ({ page }) => {
  await open(page)
  await nested(page)
  const show = page.locator('.ember-document-editor__status [data-command="structure-outline"]')
  await expect(show).toHaveAttribute('aria-pressed', 'false')
  await show.click()
  await expect(show).toHaveAttribute('aria-pressed', 'true')
  await settle(page)
  // Two bands, two grids, and the two and three cells of them.
  await expect(frames(page, 'outline')).toHaveCount(9)
  expect((await names(page)).sort()).toEqual(['Band', 'Band · Hauptinhalt', 'Raster', 'Raster'])
  const sizes = await frames(page, 'outline').evaluateAll((all) => all.map((one) => one.getBoundingClientRect().height))
  expect(Math.min(...sizes)).toBeGreaterThanOrEqual(10)
  await page.locator('.ember-structure-name', { hasText: 'Hauptinhalt' }).click()
  await expect.poll(() => path(page)).toContain('[Band · Hauptinhalt]')
  await show.click()
  await settle(page)
  await expect(frames(page, 'outline')).toHaveCount(0)
  await expect(frames(page, 'chosen')).toHaveCount(1)
  // An editor that is built again shows it as the one before did.
  await show.click()
  await page.evaluate(() => window.island.language('en'))
  await expect(show).toHaveText('Show structure')
  await expect(show).toHaveAttribute('aria-pressed', 'true')
  await expect.poll(async () => (await frames(page, 'outline').count())).toBeGreaterThan(0)
  // So does another one in its place: a site has one for each device.
  await page.evaluate(() => window.island.mount(document.getElementById('root'), false, null))
  await expect(show).toHaveAttribute('aria-pressed', 'true')
  await show.click()
  await page.evaluate(() => window.island.mount(document.getElementById('root'), false, null))
  await expect(show).toHaveAttribute('aria-pressed', 'false')
})

test('a site\'s own rules for its buttons leave the names and the path as they are, and a dark page has lighter frames', async ({ page }) => {
  await open(page)
  await page.addStyleTag({ content: 'button { min-height: 44px; min-width: 44px } :root { color-scheme: dark }' })
  await nested(page)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await settle(page)
  const name = page.locator('.ember-structure-name[data-look="chosen"]')
  expect((await name.boundingBox()).height).toBe(18)
  const step = page.locator('[data-status="path"] > button[aria-current]')
  expect((await step.boundingBox()).height).toBeLessThan(30)
  await expect(step).toHaveCSS('color', 'rgb(143, 179, 238)')
  await expect(frames(page, 'chosen')).toHaveCSS('border-top-color', 'rgb(63, 116, 201)')
})

test('a frame follows the page when something moves it', async ({ page }) => {
  await open(page)
  await nested(page)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Escape')
  await settle(page)
  const distance = () =>
    page.evaluate(() => {
      const frame = document.querySelector('.ember-structure-frame[data-look="chosen"]').getBoundingClientRect()
      const grids = [...document.querySelectorAll('[data-ember-node]')].filter((one) => getComputedStyle(one).display === 'grid')
      return Math.round(grids[1].getBoundingClientRect().top - frame.top)
    })
  expect(await distance()).toBe(3)
  await page.evaluate(() => {
    const message = document.createElement('div')
    message.style.height = '60px'
    document.body.prepend(message)
  })
  await expect.poll(distance).toBe(3)
})
