import { test, expect } from '@playwright/test'

// Add-ins (`ember-browser-addin`): a page whose parts are components reads the same from Node and from the browser, which
// takes it over without a word; and in the document editor an author inserts a part, sets it, copies and deletes it.

const root = (page) => page.locator('#root')

// An element's content in one form: without the anchors of the component tree, the attributes by name, a style as the
// engine reads it (it writes `0` as `0px`).
const html = (page, selector) =>
  page.evaluate((found) => {
    const write = (node) => {
      if (node.nodeType === Node.TEXT_NODE) return node.data.replaceAll('&', '&amp;').replaceAll('<', '&lt;')
      if (node.nodeType !== Node.ELEMENT_NODE) return ''
      const attributes = [...node.attributes]
        .map(({ name, value }) => ` ${name}="${name === 'style' ? node.style.cssText : value}"`)
        .sort()
        .join('')
      const tag = node.localName
      return `<${tag}${attributes}>${[...node.childNodes].map(write).join('')}</${tag}>`
    }
    return [...document.querySelector(found).childNodes].map(write).join('')
  }, selector)

async function openPage(page, query = '') {
  const errors = []
  page.on('console', (message) => { if (message.type() === 'error') errors.push(message.text()) })
  page.on('pageerror', (error) => errors.push(String(error)))
  await page.goto(`/addins${query}`)
  await page.waitForFunction(() => window.ready === true)
  return errors
}

async function openEditor(page, { language = 'de', ribbon = true, pages = false, off = '', windows = false } = {}) {
  await page.goto('/addins/editor')
  await page.waitForFunction(() => window.ready === true)
  const error = await page.evaluate(
    ([l, r, p, o, w]) => window.addins.mount(document.getElementById('root'), l, r, p, o, w),
    [language, ribbon, pages, off, windows]
  )
  expect(error).toBe('')
  await settle(page)
}

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.addins[method](...values), [name, args])

const parts = async (page) =>
  (await call(page, 'parts')).map((part) => ({ ...part, settings: JSON.parse(part.settings) }))

const part = (page, key, at = 0) => page.locator(`#root [data-ember-part="${key}"]`).nth(at)
const dialog = (page) => page.locator('dialog.ember-part-dialog')
const bar = (page) => page.locator('.ember-part-bar')

// The middle of an element as the page has it: Firefox over WebDriver BiDi measures otherwise on a scrolled page.
async function center(locator) {
  await locator.evaluate((element) => element.scrollIntoView({ block: 'center' }))
  return locator.evaluate((element) => {
    const box = element.getBoundingClientRect()
    return [Math.round(box.x + box.width / 2), Math.round(box.y + box.height / 2)]
  })
}

async function click(page, locator, options = {}) {
  const [x, y] = await center(locator)
  await page.mouse.click(x, y, options)
  await settle(page)
}

test.use({ viewport: { width: 1280, height: 900 } })

test.describe('a page of parts', () => {
  test('is the same from Node and from the browser', async ({ page }) => {
    const errors = await openPage(page)
    const served = await html(page, '#root')
    expect(served).toContain('<h2>Kaffee bei Anna</h2>')
    expect(served).toContain('<strong class="price">4,50 €</strong>')
    // The part nobody knows: an empty, hidden element.
    expect(served).toContain('<div hidden=""></div>')
    expect(served).not.toContain('Eine Karte')

    await page.evaluate(() => {
      const own = document.createElement('div')
      own.id = 'own'
      document.body.append(own)
      window.addins.mountPage(own)
    })
    expect(await html(page, '#own')).toBe(served)
    expect(errors).toEqual([])
  })

  test('is taken over in place, and its parts work', async ({ page }) => {
    const errors = await openPage(page)
    const served = await html(page, '#root')
    const kept = await page.evaluateHandle(() => document.querySelector('#root .offers'))
    const refused = await page.evaluate(() => window.addins.hydratePage(document.getElementById('root')))
    expect(refused).toBe('')
    expect(await html(page, '#root')).toBe(served)
    expect(await page.evaluate((before) => before === document.querySelector('#root .offers'), kept)).toBe(true)
    await page.getByRole('button', { name: 'Gemerkt: 0' }).click()
    await expect(page.getByRole('button', { name: 'Gemerkt: 1' })).toBeVisible()
    expect(errors).toEqual([])
  })

  test('shows nothing of a part that is switched off', async ({ page }) => {
    const errors = await openPage(page, '?off=shop.offers')
    const served = await html(page, '#root')
    expect(served).not.toContain('Kaffee')
    expect(served).toContain('4,50 €')
    const refused = await page.evaluate(() => window.addins.hydratePage(document.getElementById('root'), 'shop.offers'))
    expect(refused).toBe('')
    expect(errors).toEqual([])
  })
})

test.describe('the editor', () => {
  test('shows parts as they are, inert, and a placeholder for what it cannot show', async ({ page }) => {
    await openEditor(page)
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Kaffee bei Anna')
    await expect(part(page, 'shop.offers')).toHaveAttribute('contenteditable', 'false')
    await expect(part(page, 'shop.offers')).toHaveAttribute('aria-label', 'Angebote: Kaffee')
    await expect(part(page, 'maps.map')).toContainText('Eine Karte')
    // A click on the part's own button selects the part.
    await click(page, part(page, 'shop.offers').locator('button'))
    await expect(part(page, 'shop.offers').locator('button')).toHaveText('Gemerkt: 0')
    expect(await call(page, 'selection')).toBe('offers')
    await expect(bar(page)).toContainText('Angebote')
  })

  test('inserts a part from the ribbon and asks for what it needs', async ({ page }) => {
    await openEditor(page)
    await call(page, 'caret', 't3', 4)
    await page.locator('.ember-ribbon [data-command="part-insert"], .ember-ribbon [data-menu="part-insert"]').first().click()
    const menu = page.locator('.ember-ribbon [popover]:popover-open')
    // Parts have names and no look to preview.
    await expect(menu.getByRole('option').first()).toBeVisible()
    await expect(menu).not.toContainText('AaBbCc')
    await menu.getByRole('option', { name: 'Angebote', exact: true }).click()
    // The part has no title yet, so its settings open by themselves.
    await expect(dialog(page)).toBeVisible()
    await dialog(page).locator('[data-dialog="apply"]').click()
    await expect(dialog(page).locator('.ember-dialog-error')).toHaveText('Der Titel fehlt.')
    await dialog(page).getByLabel('Titel').fill('Tee')
    await dialog(page).getByLabel('Anzahl').fill('zwei')
    await dialog(page).locator('[data-dialog="apply"]').click()
    await expect(dialog(page).locator('.ember-dialog-error')).toHaveText('Die Anzahl ist eine Zahl von 1 bis 9.')
    await dialog(page).getByLabel('Anzahl').fill('1')
    await dialog(page).getByLabel('Art').selectOption('loud')
    await dialog(page).locator('[data-dialog="apply"]').click()
    await expect(dialog(page)).toHaveCount(0)
    const offers = (await parts(page)).filter((found) => found.key === 'shop.offers')
    expect(offers.map((found) => found.settings.title)).toEqual(['Kaffee', 'Tee'])
    expect(offers[1]).toMatchObject({ alt: 'Tee', settings: { title: 'Tee', count: 1, tone: 'loud' } })
    await expect(part(page, 'shop.offers', 1).locator('h2')).toHaveText('Tee bei Anna')
    await expect(part(page, 'shop.offers', 1).locator('section')).toHaveAttribute('data-tone', 'loud')
  })

  test('sets a part after a double click, as one step', async ({ page }) => {
    await openEditor(page)
    const [x, y] = await center(part(page, 'shop.price'))
    await page.mouse.dblclick(x, y)
    await expect(dialog(page)).toBeVisible()
    await expect(dialog(page).getByLabel('Preis')).toHaveValue('4,50')
    await expect(dialog(page).getByLabel('Preis')).toBeFocused()
    await dialog(page).getByLabel('Preis').fill('3,20')
    await page.keyboard.press('Enter')
    await expect(dialog(page)).toHaveCount(0)
    await expect(part(page, 'shop.price').locator('strong')).toHaveText('3,20 €')
    expect(await call(page, 'selection')).toBe('price')
    await call(page, 'undo')
    await expect(part(page, 'shop.price').locator('strong')).toHaveText('4,50 €')
  })

  test('opens the settings in a window of the application, where it has one', async ({ page }) => {
    await openEditor(page, { windows: true })
    const own = page.getByRole('dialog', { name: 'Angebote' })
    await click(page, part(page, 'shop.offers'))
    await bar(page).locator('[data-part-action="settings"]').click()
    await expect(own.getByRole('heading')).toHaveText('Angebote von Anna')
    await expect(dialog(page)).toHaveCount(0)
    await expect(own.getByLabel('Titel')).toBeFocused()
    await own.getByLabel('Titel').fill('')
    await own.getByRole('button', { name: 'Sichern' }).click()
    await expect(own.locator('.problem')).toHaveText('Der Titel fehlt.')
    await own.getByLabel('Titel').fill('Tee')
    await own.getByRole('button', { name: 'Sichern' }).click()
    await expect(own).toHaveCount(0)
    expect((await parts(page))[0].settings).toEqual({ title: 'Tee', count: 3, tone: 'quiet' })
    expect(await call(page, 'selection')).toBe('offers')
    // Back in the document: Enter opens it again, and the window goes with the editor.
    await page.keyboard.press('Enter')
    await expect(own).toHaveCount(1)
    await own.getByRole('button', { name: 'Schließen' }).click()
    await expect(own).toHaveCount(0)
    // What the application has no window for stays in the editor's dialog.
    await click(page, part(page, 'shop.price'))
    await page.keyboard.press('Enter')
    await expect(dialog(page)).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog(page)).toHaveCount(0)
  })

  test('shows no tip of the ribbon over the dialog its button opened', async ({ page }) => {
    await openEditor(page)
    await click(page, part(page, 'shop.offers'))
    const tab = page.locator('.ember-ribbon [role="tab"]', { hasText: 'Add-in' })
    if ((await tab.getAttribute('aria-selected')) !== 'true') await tab.click()
    const button = page.locator('.ember-ribbon [data-command="part-settings"]').first()
    const tip = page.locator('.ember-ribbon [role="tooltip"]:popover-open')
    await button.hover()
    await expect(tip).toBeVisible()
    await button.click()
    await expect(dialog(page)).toBeVisible()
    await page.waitForTimeout(900)
    await expect(tip).toHaveCount(0)
    await page.keyboard.press('Escape')
    await expect(dialog(page)).toHaveCount(0)
  })

  test('opens the settings with Enter and closes them with Escape, changing nothing', async ({ page }) => {
    await openEditor(page)
    const before = await call(page, 'json')
    await click(page, part(page, 'shop.offers').locator('h2'))
    await page.keyboard.press('Enter')
    await expect(dialog(page)).toBeVisible()
    await dialog(page).getByLabel('Titel').fill('Anderes')
    await page.keyboard.press('Escape')
    await expect(dialog(page)).toHaveCount(0)
    expect(await call(page, 'json')).toBe(before)
    expect(await call(page, 'selection')).toBe('offers')
  })

  test('deletes a part with its bar and with a key', async ({ page }) => {
    await openEditor(page)
    await click(page, part(page, 'shop.offers').locator('h2'))
    await bar(page).locator('[data-part-action="delete"]').click()
    expect((await parts(page)).map((found) => found.key)).toEqual(['shop.price', 'maps.map'])
    await expect(bar(page)).toHaveCount(0)
    await click(page, part(page, 'shop.price'))
    await page.keyboard.press('Delete')
    expect((await parts(page)).map((found) => found.key)).toEqual(['maps.map'])
    await call(page, 'undo')
    await call(page, 'undo')
    expect((await parts(page)).map((found) => found.key)).toEqual(['shop.offers', 'shop.price', 'maps.map'])
  })

  test('keeps the bar of a part at the end of a line within the editor', async ({ page }) => {
    await openEditor(page)
    const price = part(page, 'shop.price')
    await page.addStyleTag({
      content: '#root p:has(> [data-ember-part="shop.price"]){display:flex}' +
        '#root p > [data-ember-part="shop.price"]{order:1;margin-left:auto}'
    })
    await click(page, price)
    const right = (locator) => locator.evaluate((element) => element.getBoundingClientRect().right)
    const edge = await right(page.locator('.ember-document-editor__surface'))
    expect(await right(price)).toBeGreaterThan(edge - 60)
    expect(await right(bar(page))).toBeLessThanOrEqual(edge)
    await bar(page).locator('[data-part-action="settings"]').click()
    await expect(dialog(page)).toBeVisible()
  })

  test('copies a part with its settings', async ({ page }) => {
    await openEditor(page)
    await click(page, part(page, 'shop.offers').locator('h2'))
    // The events of the clipboard, as the engines send them, with a clipboard of the test's own: not every engine
    // lets a test use the system's.
    await page.evaluate(() => {
      const surface = document.querySelector('#root .ember-document-editor__surface [contenteditable="true"], #root [contenteditable="true"]')
      window.copied = new DataTransfer()
      const event = new ClipboardEvent('copy', { bubbles: true, cancelable: true, clipboardData: window.copied })
      Object.defineProperty(event, 'clipboardData', { value: window.copied })
      surface.dispatchEvent(event)
    })
    await call(page, 'caret', 't3', 8)
    await page.evaluate(() => {
      const surface = document.querySelector('#root .ember-document-editor__surface [contenteditable="true"], #root [contenteditable="true"]')
      const event = new ClipboardEvent('paste', { bubbles: true, cancelable: true, clipboardData: window.copied })
      Object.defineProperty(event, 'clipboardData', { value: window.copied })
      surface.dispatchEvent(event)
    })
    await settle(page)
    const offers = (await parts(page)).filter((found) => found.key === 'shop.offers')
    expect(offers).toHaveLength(2)
    expect(offers[1].settings).toEqual(offers[0].settings)
    expect(offers[1].id).not.toBe(offers[0].id)
    await expect(part(page, 'shop.offers', 1).locator('h2')).toHaveText('Kaffee bei Anna')
  })

  test('opens a pane beside the document that inserts', async ({ page }) => {
    await openEditor(page)
    await call(page, 'caret', 't0', 3)
    await page.getByRole('button', { name: 'Lager' }).first().click()
    const pane = page.locator('[data-ember-pane="pane-shop-stock"]')
    await expect(pane).toContainText('Lager von Anna')
    await pane.getByRole('button', { name: 'Tee einfügen' }).click()
    expect((await parts(page)).map((found) => found.settings.title ?? found.key)).toEqual(['Tee', 'Kaffee', 'shop.price', 'maps.map'])
    await pane.locator('[data-pane="close"]').click()
    await expect(pane).toHaveCount(0)
  })

  test('works with the toolbar, in English', async ({ page }) => {
    await openEditor(page, { language: 'en', ribbon: false })
    await click(page, part(page, 'shop.offers').locator('h2'))
    await page.locator('.ember-toolbar [data-command="part-settings"]').click()
    await expect(dialog(page)).toBeVisible()
    await dialog(page).getByRole('button', { name: 'Cancel' }).click()
    await expect(dialog(page)).toHaveCount(0)
  })

  test('works on pages, and a switch of the view keeps the pane', async ({ page }) => {
    await openEditor(page, { pages: true })
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Kaffee bei Anna')
    await click(page, part(page, 'shop.offers').locator('h2'))
    expect(await call(page, 'selection')).toBe('offers')
    const frame = page.locator('.ember-part-frame')
    await expect(frame).toBeVisible()
    const [outer, inner] = await page.evaluate(() =>
      ['.ember-part-frame', '#root [data-ember-part="shop.offers"]'].map((selector) => {
        const box = document.querySelector(selector).getBoundingClientRect()
        return [box.x, box.y, box.width, box.height].map(Math.round)
      })
    )
    expect(Math.abs(outer[0] + 2 - inner[0])).toBeLessThanOrEqual(1)
    expect(Math.abs(outer[1] + 2 - inner[1])).toBeLessThanOrEqual(1)
    expect(Math.abs(outer[2] - 4 - inner[2])).toBeLessThanOrEqual(1)
    await page.getByRole('button', { name: 'Lager' }).first().click()
    await expect(page.locator('.ember-part-pane')).toContainText('Lager von Anna')
    expect(await call(page, 'showPages', false)).toBe(false)
    await settle(page)
    await expect(page.locator('.ember-part-pane')).toHaveCount(1)
    expect(await call(page, 'selection')).toBe('offers')
    await expect(page.locator('.ember-part-frame')).toHaveCount(1)
  })

  test('leaves a read-only document alone', async ({ page }) => {
    await openEditor(page)
    await call(page, 'editable', false)
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect(bar(page)).toHaveCount(0)
    const [x, y] = await center(part(page, 'shop.offers').locator('h2'))
    await page.mouse.dblclick(x, y)
    await expect(dialog(page)).toHaveCount(0)
  })

  test('keeps a part that is switched off, as a placeholder', async ({ page }) => {
    await openEditor(page, { off: 'shop.offers' })
    await expect(part(page, 'shop.offers')).toHaveText('Angebote: Kaffee')
    await expect(part(page, 'shop.offers').locator('h2')).toHaveCount(0)
  })
})
