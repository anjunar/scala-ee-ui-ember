import { test, expect } from '@playwright/test'

// The inspector (`ember-browser-inspector`): the pane beside the document with the fields of what is selected, on a
// narrow window a sheet from below; the settings of an add-in's part in it in the place of a dialog; and the short
// context menus an editor with an inspector has.

async function open(page, { language = 'de', inspector = true } = {}) {
  const problems = []
  page.on('pageerror', (error) => problems.push(String(error)))
  await page.goto('/inspector')
  await page.waitForFunction(() => window.ready === true)
  const error = await page.evaluate(
    ([l, i]) => window.inspector.mount(document.getElementById('root'), l, i),
    [language, inspector]
  )
  expect(error).toBe('')
  await page.waitForFunction(() => [...document.querySelectorAll('#root img')].every((image) => image.complete))
  await settle(page)
  return problems
}

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.inspector[method](...values), [name, args])

const pane = (page) => page.locator('.ember-inspector')
const subject = (page) => pane(page).locator('.ember-inspector__subject')
const field = (page, id) => pane(page).locator(`[data-field="${id}"]`)
const menu = (page) => page.locator('[role=menu].ember-context-menu')
const surface = (page) => page.locator('#root .ember-document-editor__surface')
const node = (page, id) => surface(page).locator(`[data-ember-node="${id}"]`).first()
const offers = (page) => surface(page).locator('[data-ember-part="shop.offers"]')

const sections = (page) =>
  pane(page).locator('.ember-inspector__section').evaluateAll((all) => all.map((one) => one.dataset.section))

// Where the page has an element: Firefox over WebDriver BiDi measures otherwise on a scrolled page.
async function middle(locator) {
  await locator.evaluate((element) => element.scrollIntoView({ block: 'center' }))
  return locator.evaluate((element) => {
    const box = element.getBoundingClientRect()
    return [Math.round(box.x + box.width / 2), Math.round(box.y + box.height / 2)]
  })
}

async function click(page, locator, button = 'left') {
  const [x, y] = await middle(locator)
  await settle(page)
  await page.mouse.click(x, y, { button })
  await settle(page)
}

test.use({ viewport: { width: 1400, height: 900 } })

test('the pane stands beside the document and shows what is selected', async ({ page }) => {
  const problems = await open(page)
  await click(page, node(page, 'p0'))
  await expect(pane(page)).toBeVisible()
  const beside = await page.evaluate(() => {
    const at = (name) => document.querySelector(name).getBoundingClientRect()
    return at('.ember-inspector').left >= at('.ember-document-editor__surface').right - 1
  })
  expect(beside).toBe(true)
  expect(await sections(page)).toContain('paragraph')
  await click(page, node(page, 'c01'))
  await expect(subject(page)).toContainText('Tabelle, Zeile 1, Spalte 2')
  expect(await sections(page)).toContain('table-cell')
  await click(page, node(page, 'picture'))
  await expect(subject(page)).toContainText('Bild')
  await expect(field(page, 'picture-alt').locator('textarea')).toHaveValue('Ein Bild')
  expect(problems).toEqual([])
})

test('a field changes the document at once, and a wrong value says why', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'c00'))
  const height = field(page, 'row-height').locator('input')
  await height.fill('1,27')
  await height.press('Enter')
  expect((await call(page, 'table')).heights[0]).toBeCloseTo(36, 1)
  await expect(height).toBeFocused()
  await field(page, 'cell-shading').locator('.ember-inspector__more').click()
  await field(page, 'cell-shading').locator('[data-value="#ffc000"]').click()
  expect((await call(page, 'table')).shades[0]).toContain(String(0xffc000))
  const width = field(page, 'table-width').locator('input')
  const before = (await call(page, 'table')).width
  await width.fill('viel')
  await width.press('Tab')
  await expect(field(page, 'table-width').locator('.ember-inspector__problem')).toBeVisible()
  expect((await call(page, 'table')).width).toBe(before)
  await width.focus()
  await page.keyboard.press('Escape')
  await expect(field(page, 'table-width').locator('.ember-inspector__problem')).toHaveCount(0)
})

test('undo in a field takes the last change back, and Escape goes to the document', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'c00'))
  const height = field(page, 'row-height').locator('input')
  await height.fill('1,27')
  await height.press('Enter')
  await page.keyboard.press('Control+z')
  await expect.poll(async () => (await call(page, 'table')).heights[0]).toBe(-1)
  await page.keyboard.press('Escape')
  await expect.poll(() => page.evaluate(() => !!document.activeElement.closest('.ember-inspector'))).toBe(false)
})

test('what is typed into a field and not confirmed is taken when the author goes on', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'picture'))
  await field(page, 'picture-alt').locator('textarea').fill('Ein anderes Bild')
  await click(page, node(page, 'p0'))
  expect((await call(page, 'picture')).alt).toBe('Ein anderes Bild')
})

test('the settings of an add-in stand in the pane, each change is one step, and no dialog opens', async ({ page }) => {
  const problems = await open(page)
  await click(page, offers(page))
  await expect(subject(page)).toContainText('Add-in „Angebote“')
  expect(await sections(page)).toEqual(['part-content', 'part-actions'])
  const title = pane(page).locator('input[name=title]')
  await page.keyboard.press('Enter')
  await expect(title).toBeFocused()
  await expect(page.locator('dialog[open]')).toHaveCount(0)
  await title.fill('Tee')
  await title.press('Tab')
  await expect(offers(page).locator('h2')).toContainText('Tee')
  await pane(page).locator('select[name=tone]').selectOption('loud')
  await expect(offers(page).locator('section')).toHaveAttribute('data-tone', 'loud')
  await call(page, 'undo')
  await expect(offers(page).locator('section')).toHaveAttribute('data-tone', 'quiet')
  await expect(pane(page).locator('select[name=tone]')).toHaveValue('quiet')
  await expect(title).toHaveValue('Tee')
  expect(problems).toEqual([])
})

test('settings an add-in refuses stay in the form, with its reason', async ({ page }) => {
  await open(page)
  await click(page, offers(page))
  const before = await call(page, 'part')
  const count = pane(page).locator('input[name=count]')
  await count.fill('12')
  await count.press('Enter')
  await expect(pane(page).locator('.ember-part-panel__problems')).toContainText('Die Anzahl ist eine Zahl von 1 bis 9.')
  expect(await call(page, 'part')).toBe(before)
  await count.fill('2')
  await count.press('Enter')
  await expect(offers(page).locator('li')).toHaveCount(2)
  await expect(pane(page).locator('.ember-part-panel__problems')).toBeEmpty()
})

test('the command in the pane deletes the part', async ({ page }) => {
  await open(page)
  await click(page, offers(page))
  await pane(page).locator('[data-item="part-delete"]').click()
  await expect(offers(page)).toHaveCount(0)
  expect(await call(page, 'part')).toBe('')
})

test('an editor that is only read shows its settings and changes none', async ({ page }) => {
  await open(page)
  await click(page, offers(page))
  await call(page, 'editable', false)
  await settle(page)
  await expect(pane(page).locator('.ember-part-panel')).toHaveJSProperty('inert', true)
})

test('a cell has a short menu: the clipboard, three commands, and the inspector', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'c00'), 'right')
  await expect(menu(page).getByRole('menuitem')).toHaveText([
    'Ausschneiden', 'Kopieren', 'Einfügen',
    'Zeile darunter einfügen', 'Spalte rechts einfügen', 'Zeile löschen', 'Im Inspector öffnen',
  ])
  await menu(page).getByRole('menuitem', { name: 'Zeile darunter einfügen' }).click()
  await expect(menu(page)).toHaveCount(0)
  expect((await call(page, 'table')).rows).toEqual([2, 2, 2])
})

test('the short menu works from the keys', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'c00'))
  await page.keyboard.press('Shift+F10')
  const items = menu(page).getByRole('menuitem')
  await expect(menu(page)).toBeVisible()
  await page.keyboard.press('End')
  await expect(items.last()).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(menu(page)).toHaveCount(0)
  await expect(pane(page).locator(':focus')).toHaveCount(1)
  await page.keyboard.press('Escape')
  await page.keyboard.press('Shift+F10')
  await page.keyboard.press('Escape')
  await expect(menu(page)).toHaveCount(0)
})

test('a picture and an add-in have their own short menu, and text has the browser\'s', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'picture'), 'right')
  await expect(menu(page).getByRole('menuitem').last()).toHaveText('Im Inspector öffnen')
  await expect(menu(page).getByRole('menuitem', { name: 'Zuschneiden' })).toBeVisible()
  await page.keyboard.press('Escape')
  await click(page, offers(page), 'right')
  await expect(menu(page).getByRole('menuitem')).toHaveText([
    'Ausschneiden', 'Kopieren', 'Einfügen', 'Löschen', 'Im Inspector öffnen',
  ])
  await menu(page).getByRole('menuitem', { name: 'Im Inspector öffnen' }).click()
  await expect(pane(page).locator('input[name=title]')).toBeFocused()
  await click(page, node(page, 'p0'), 'right')
  await expect(menu(page)).toHaveCount(0)
})

test('the button of the ribbon closes and opens the pane', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'p0'))
  const button = page.locator('.ember-ribbon [data-item="inspector"], .ember-ribbon [data-command="inspector"]').first()
  await pane(page).locator('.ember-inspector__tool--close').click()
  await expect(pane(page)).toBeHidden()
  await button.click()
  await expect(pane(page)).toBeVisible()
})

test('without an inspector the settings open in their dialog and the menu has every command', async ({ page }) => {
  await open(page, { inspector: false })
  await expect(pane(page)).toHaveCount(0)
  await click(page, offers(page))
  await page.keyboard.press('Enter')
  await expect(page.locator('dialog.ember-part-dialog')).toBeVisible()
})

test('every word of the pane is there in English too', async ({ page }) => {
  await open(page, { language: 'en' })
  await click(page, node(page, 'c00'))
  await expect(subject(page)).toContainText('Table, row 1, column 1')
})

test('the pane gives way where another one needs the room, and comes back with it', async ({ page }) => {
  await open(page)
  await click(page, node(page, 'p0'))
  await expect(pane(page)).toHaveAttribute('data-form', 'side')
  // A pane of another module, as the review puts its own beside the document: the editor's mark and the pane.
  await page.evaluate(() => {
    const editor = document.querySelector('.ember-inspector').closest('.ember-document-editor')
    const other = document.createElement('aside')
    other.className = 'ember-review-pane'
    other.style.width = '46rem'
    editor.append(other)
    editor.classList.add('ember-review-side')
  })
  await expect(pane(page)).toHaveAttribute('data-form', 'sheet')
  await expect(pane(page)).toBeHidden()
  await page.evaluate(() => {
    const other = document.querySelector('.ember-review-pane')
    const editor = other.parentElement
    other.remove()
    editor.classList.remove('ember-review-side')
  })
  await expect(pane(page)).toHaveAttribute('data-form', 'side')
  await expect(pane(page)).toBeVisible()
})

test.describe('on a phone', () => {
  test.use({ viewport: { width: 390, height: 780 } })

  test('the pane is a sheet from below that leaves the selection in sight', async ({ page }) => {
    await open(page)
    await expect(pane(page)).toBeHidden()
    await click(page, node(page, 'c10'), 'right')
    await menu(page).getByRole('menuitem', { name: 'Im Inspector öffnen' }).click()
    await expect(pane(page)).toBeVisible()
    await settle(page)
    const [sheet, cell] = await page.evaluate(() => {
      const box = (name) => {
        const { top, bottom, left, right } = document.querySelector(name).getBoundingClientRect()
        return { top, bottom, left, right }
      }
      return [box('.ember-inspector'), box('#root [data-ember-node="c10"]')]
    })
    expect(Math.round(sheet.bottom)).toBe(780)
    expect(sheet.top).toBeGreaterThan(780 * 0.4)
    expect(sheet.right - sheet.left).toBeGreaterThan(380)
    expect(cell.bottom).toBeLessThanOrEqual(sheet.top + 1)
    await pane(page).locator('.ember-inspector__tool--close').click()
    await expect(pane(page)).toBeHidden()
  })
})
