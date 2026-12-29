import { test, expect } from '@playwright/test'

// The big editor as an island (`ember-island`, `ember-island-client`, docs/ISLAND.md): the page and the program that fills
// its element are two programs that know nothing of each other but the element, as in a page that runs on a server. The
// page has the add-ins, and the editor shows what the page says of them.

async function open(page, { content = false, json = null, strict = false } = {}) {
  const problems = []
  page.on('pageerror', (error) => problems.push(String(error)))
  await page.goto(strict ? '/island?strict' : '/island')
  await page.waitForFunction(() => window.ready === true)
  await page.evaluate(
    ([c, j]) => window.island.mount(document.getElementById('root'), c, j),
    [content, json]
  )
  await expect(surface(page)).toBeVisible()
  await settle(page)
  return problems
}

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.island[method](...values), [name, args])

const element = (page) => page.locator('ember-page-editor')
const surface = (page) => element(page).locator('.ember-document-editor__surface')
const part = (page, key, at = 0) => surface(page).locator(`[data-ember-part="${key}"]`).nth(at)
const pane = (page) => page.locator('.ember-inspector')
const window_ = (page) => page.locator('.ember-part-window')
const tab = (page, name) => page.locator('.ember-ribbon [role="tab"]', { hasText: name })
const command = (page, id) => page.locator(`.ember-ribbon [data-command="${id}"]:visible, .ember-ribbon [data-menu="${id}"]:visible`).first()
const said = (page) => page.locator('.ember-ribbon [aria-live], .ember-document-editor [role="status"]')

// Where the page has an element: Firefox over WebDriver BiDi measures otherwise on a scrolled page.
async function click(page, locator, options = {}) {
  await locator.evaluate((element) => element.scrollIntoView({ block: 'center' }))
  await settle(page)
  const [x, y] = await locator.evaluate((element) => {
    const box = element.getBoundingClientRect()
    return [Math.round(box.x + Math.min(box.width / 2, 40)), Math.round(box.y + box.height / 2)]
  })
  await page.mouse.click(x, y, options)
  await settle(page)
}

const text = (page, words) => surface(page).getByText(words, { exact: true })
const parts = (page) => call(page, 'parts')
const value = async (page) => JSON.parse(await call(page, 'value'))

// Whatever is told in passing goes through an area that a screen reader hears.
const announced = (page, words) =>
  expect.poll(() => page.evaluate(() => [...document.querySelectorAll('[aria-live], [role=status]')].map((one) => one.textContent).join('|'))).toContain(words)

test.use({ viewport: { width: 1400, height: 1000 } })

test.describe('the document', () => {
  test('is shown with its parts as the page has them, and nothing of it changes', async ({ page }) => {
    const problems = await open(page)
    await expect(surface(page)).toContainText('Willkommen')
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Kaffee bei Anna')
    await expect(part(page, 'shop.offers').locator('li')).toHaveCount(3)
    // At the place where the part itself would be, so that the site's styles find it there.
    await expect(surface(page).locator('[data-ember-part="shop.offers"] > [inert] > section.offers')).toHaveCount(1)
    await expect(part(page, 'fair.stand')).toHaveText('Stand B7')
    expect(await call(page, 'value')).toBe(await call(page, 'fresh'))
    expect(await call(page, 'problem')).toBe('')
    // The page's own components, which nobody sees or reaches.
    const shelf = page.locator('[data-ember-previews]')
    await expect(shelf).toBeHidden()
    await expect(shelf).toHaveAttribute('inert', '')
    // The site's styles hold in it, in its language.
    await expect(surface(page)).toHaveClass(/site-page/)
    await expect(surface(page)).toHaveAttribute('lang', 'de')
    expect(problems).toEqual([])
  })

  test('reaches the page when the author writes, without anything of the editor’s own', async ({ page }) => {
    const problems = await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await page.keyboard.type(' Bitte!')
    await expect.poll(async () => JSON.stringify(await value(page))).toContain('Sehen Sie sich um. Bitte!')
    expect(await call(page, 'region')).toBe('intro')
    // The page reads it as it was written, and it has neither the site's colours nor the record in it.
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    const types = (await value(page)).document?.nodes?.map((node) => node.type) ?? JSON.stringify(await value(page))
    for (const own of ['theme', 'mail-merge', 'protection']) expect(JSON.stringify(types)).not.toContain(own)
    await page.keyboard.press('Control+z')
    await expect.poll(() => call(page, 'value')).toBe(await call(page, 'fresh'))
    expect(problems).toEqual([])
  })

  test('that the page changes takes the place of the one before', async ({ page }) => {
    await open(page)
    const other = (await call(page, 'fresh')).replace('Willkommen', 'Guten Tag')
    await call(page, 'set', other)
    await expect(surface(page)).toContainText('Guten Tag')
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Kaffee bei Anna')
    expect(await call(page, 'value')).toBe(other)
  })

  test('is written in where there is none yet', async ({ page }) => {
    const problems = await open(page, { json: '' })
    expect(await call(page, 'value')).toBe('')
    await click(page, surface(page))
    await page.keyboard.type('Hallo')
    await expect.poll(() => call(page, 'value')).toContain('Hallo')
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(problems).toEqual([])
  })

  test('that cannot be shown stays as it is, and the page hears why', async ({ page }) => {
    await page.goto('/island')
    await page.waitForFunction(() => window.ready === true)
    const broken = '{"formatVersion":1,"no":"document"}'
    await page.evaluate((json) => window.island.mount(document.getElementById('root'), false, json), broken)
    await expect(element(page).getByRole('alert')).toHaveText('Dieses Dokument kann nicht angezeigt werden.')
    expect(await call(page, 'problem')).not.toBe('')
    expect(await call(page, 'value')).toBe(broken)
  })
})

test.describe('a part', () => {
  test('is set in the inspector, and the page checks and shows it', async ({ page }) => {
    const problems = await open(page)
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect.poll(() => call(page, 'part')).toBe('shop.offers')
    expect(await call(page, 'region')).toBe('offers')
    const title = pane(page).locator('input[name=title]')
    await expect(title).toHaveValue('Kaffee')
    await title.fill('Tee')
    await title.press('Tab')
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Tee bei Anna')
    expect((await parts(page))[0]).toContain('"title":"Tee"')
    await pane(page).locator('select[name=tone]').selectOption('loud')
    await expect(part(page, 'shop.offers').locator('section')).toHaveAttribute('data-tone', 'loud')
    // What is wrong says so below the form, and the document keeps what it had.
    const count = pane(page).locator('input[name=count]')
    await count.fill('zwei')
    await count.press('Tab')
    await expect(pane(page)).toContainText('Die Anzahl ist eine Zahl von 1 bis 9.')
    expect((await parts(page))[0]).toContain('"count":3')
    await count.fill('2')
    await count.press('Tab')
    await expect(part(page, 'shop.offers').locator('li')).toHaveCount(2)
    await expect(pane(page)).not.toContainText('Die Anzahl ist eine Zahl von 1 bis 9.')
    // Each is a step of the history, and the words of the part go with its settings.
    await expect(part(page, 'shop.offers')).toHaveAttribute('aria-label', 'Angebote: Tee')
    await title.press('Escape')
    await page.keyboard.press('Control+z')
    await expect(part(page, 'shop.offers').locator('li')).toHaveCount(3)
    await expect(count).toHaveValue('3')
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(problems).toEqual([])
  })

  test('takes a setting whose answer comes when the author is somewhere else', async ({ page }) => {
    const problems = await open(page)
    // As from a page on a server far away.
    await element(page).evaluate((island) => {
      island.addEventListener('settings', (event) => {
        if (event.late) return
        event.stopImmediatePropagation()
        const { detail } = event
        setTimeout(() => island.dispatchEvent(Object.assign(new CustomEvent('settings', { detail }), { late: true })), 400)
      }, true)
    })
    const title = pane(page).locator('input[name=title]')
    const heading = part(page, 'shop.offers').locator('h2')
    await click(page, heading)
    await expect(title).toHaveValue('Kaffee')
    await title.fill('Tee')
    // Not the line above the part, which the name of the part covers.
    await click(page, text(page, 'Willkommen'))
    await page.keyboard.press('End')
    await page.keyboard.type(', Anna')
    await expect(heading).toHaveText('Tee bei Anna')
    await page.keyboard.type(' und Otto')
    await expect.poll(async () => JSON.stringify(await value(page))).toContain('Willkommen, Anna und Otto')
    expect((await parts(page))[0]).toContain('"title":"Tee"')
    // What is wrong is said, since the field that has it is not there any more.
    await click(page, heading)
    await expect(title).toHaveValue('Tee')
    await pane(page).locator('input[name=count]').fill('zwei')
    await click(page, text(page, 'Willkommen, Anna und Otto'))
    await announced(page, 'Die Anzahl ist eine Zahl von 1 bis 9.')
    expect((await parts(page))[0]).toContain('"count":3')
    expect(problems).toEqual([])
  })

  test('has a window of the page where its form is no list of fields', async ({ page }) => {
    const problems = await open(page)
    await click(page, part(page, 'fair.stand'))
    await expect.poll(() => call(page, 'part')).toBe('fair.stand')
    await page.keyboard.press('Enter')
    await expect(window_(page)).toBeVisible()
    await window_(page).getByLabel('Nummer').fill('')
    await window_(page).getByRole('button', { name: 'Übernehmen' }).click()
    await expect(window_(page)).toContainText('Der Stand hat keine Nummer.')
    await window_(page).getByLabel('Nummer').fill('C3')
    await window_(page).getByRole('button', { name: 'Übernehmen' }).click()
    await expect(window_(page)).toHaveCount(0)
    await expect(part(page, 'fair.stand')).toHaveText('Stand C3')
    expect((await parts(page))[1]).toContain('"at":"C3"')
    // It opens again, and closes without a change.
    await click(page, part(page, 'fair.stand'))
    await page.keyboard.press('Enter')
    await expect(window_(page).getByLabel('Nummer')).toHaveValue('C3')
    await page.keyboard.press('Escape')
    await expect(window_(page)).toHaveCount(0)
    expect((await parts(page))[1]).toContain('"at":"C3"')
    expect(problems).toEqual([])
  })

  test('comes from the catalogue and is shown as soon as the page has it', async ({ page }) => {
    const problems = await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await tab(page, 'Einfügen').click()
    await command(page, 'part-insert').click()
    const menu = page.locator('.ember-ribbon [popover]:popover-open')
    await expect(menu.getByRole('option', { name: 'Defekt', exact: true })).toBeVisible()
    await menu.getByRole('option', { name: 'Stand', exact: true }).click()
    await expect(part(page, 'fair.stand', 1)).toBeVisible()
    await expect(surface(page).getByText('Stand A1')).toBeVisible()
    expect((await parts(page)).filter((one) => one.includes('fair.stand'))).toHaveLength(2)
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(problems).toEqual([])
  })

  test('that fails shows its name, and the others and the page go on', async ({ page }) => {
    await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await tab(page, 'Einfügen').click()
    await command(page, 'part-insert').click()
    await page.locator('.ember-ribbon [popover]:popover-open').getByRole('option', { name: 'Defekt', exact: true }).click()
    await expect(part(page, 'shop.broken')).toBeVisible()
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect(pane(page).locator('input[name=title]')).toHaveValue('Kaffee')
  })
})

test.describe('the page', () => {
  test('has commands of its own in the ribbon', async ({ page }) => {
    const problems = await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await tab(page, 'Website').click()
    await command(page, 'site.keep').click()
    await expect.poll(() => call(page, 'told')).toEqual(['keep true'])
    await expect(command(page, 'site.open')).toHaveAttribute('aria-pressed', 'false')
    await command(page, 'site.open').click()
    await expect(command(page, 'site.open')).toHaveAttribute('aria-pressed', 'true')
    await call(page, 'enable', false)
    await expect(command(page, 'site.keep')).toBeDisabled()
    // One in a tab of the editor's, which puts something into the document.
    await tab(page, 'Einfügen').click()
    await command(page, 'site.piece').click()
    await expect(surface(page)).toContainText('Neues aus dem Laden.')
    await expect.poll(() => call(page, 'value')).toContain('Neues aus dem Laden.')
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(problems).toEqual([])
  })

  test('has a section of its own beside the settings of a part', async ({ page }) => {
    await open(page)
    const section = pane(page).locator('[data-section="site-scope"]')
    await click(page, text(page, 'Sehen Sie sich um.'))
    await expect(section).toHaveCount(0)
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect(section).toBeVisible()
    const choice = section.locator('select')
    const chosen = () => choice.evaluate((one) => one.selectedOptions[0]?.textContent)
    await expect.poll(chosen).toBe('Alle Geräte')
    await choice.selectOption({ label: 'Dieses Gerät' })
    await expect.poll(() => call(page, 'told')).toEqual(['scope one'])
    await expect.poll(chosen).toBe('Dieses Gerät')
    // It stands above what it is about.
    const order = await pane(page).locator('.ember-inspector__section').evaluateAll((all) => all.map((one) => one.dataset.section))
    expect(order.indexOf('site-scope')).toBeLessThan(order.indexOf('part-content'))
  })

  test('says what is to happen in the document', async ({ page }) => {
    const problems = await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await call(page, 'order', 'field', 'title')
    await expect(surface(page)).toContainText('Kaffee des Tages')
    await call(page, 'order', 'go', 'title')
    await expect.poll(() => call(page, 'region')).toBe('title')
    await page.keyboard.type('Herzlich ')
    await expect(surface(page).locator('h1')).toHaveText('Herzlich Willkommen')
    await call(page, 'order', 'go', 'nowhere')
    await announced(page, 'Diesen Teil hat die Seite nicht mehr.')
    await call(page, 'order', 'say', 'Gesichert.')
    await announced(page, 'Gesichert.')
    await call(page, 'order', 'stand', 'D4')
    await expect(part(page, 'fair.stand')).toHaveText('Stand D4')
    // A part of this layout only, and content again.
    await call(page, 'order', 'own', 'offers')
    await expect.poll(async () => (await parts(page))[0]).toContain('shop.offers')
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect.poll(() => call(page, 'region')).toBe('')
    const id = (await parts(page))[0].split(' ')[0]
    await call(page, 'order', 'share', id)
    await expect.poll(() => call(page, 'region')).not.toBe('')
    // The browser shows the part as selected where it is now.
    const selected = await page.evaluate(() => {
      const { startContainer, startOffset, endContainer, endOffset } = getSelection().getRangeAt(0)
      return [startContainer.childNodes[startOffset]?.dataset?.emberPart, startContainer === endContainer, endOffset - startOffset]
    })
    expect(selected).toEqual(['shop.offers', true, 1])
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(problems).toEqual([])
  })

  test('offers what its records have', async ({ page }) => {
    await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await tab(page, 'Einfügen').click()
    await command(page, 'page-field').click()
    await page.locator('.ember-ribbon [popover]:popover-open').getByRole('option', { name: 'Titel' }).click()
    await expect(surface(page)).toContainText('Kaffee des Tages')
    // The field is in the document, and not what one record says.
    await expect.poll(() => call(page, 'value')).toContain('"title"')
    expect(await call(page, 'value')).not.toContain('Kaffee des Tages')
  })

  test('takes the pictures an author chooses', async ({ page }) => {
    await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await tab(page, 'Einfügen').click()
    const picture = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64')
    const choose = async (name) => {
      const [chooser] = await Promise.all([page.waitForEvent('filechooser'), choosePicture(page)])
      await chooser.setFiles({ name, mimeType: 'image/png', buffer: picture })
    }
    await choose('ein Bild.png')
    await expect(surface(page).locator('img[src="/picture.svg"]')).toHaveCount(1)
    await expect.poll(() => call(page, 'value')).toContain('/picture.svg')
  })
})

async function choosePicture(page) {
  await command(page, 'picture').click()
  await page.locator('.ember-ribbon [popover]:popover-open').getByText('Bild aus Datei').click()
}

test.describe('the editor', () => {
  test('goes on where it was when the page makes another one of it', async ({ page }) => {
    const problems = await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await page.keyboard.type(' Ja')
    await tab(page, 'Website').click()
    await click(page, text(page, 'Sehen Sie sich um. Ja'))
    await page.keyboard.press('End')
    await call(page, 'language', 'en')
    await expect(tab(page, 'Insert')).toBeVisible()
    await expect(tab(page, 'Website')).toHaveAttribute('aria-selected', 'true')
    await page.keyboard.type(' und Amen')
    await expect(surface(page)).toContainText('Sehen Sie sich um. Ja und Amen')
    await expect.poll(() => call(page, 'value')).toContain('Ja und Amen')
    // The colours are changed in the editor that is there.
    const before = await surface(page).elementHandle()
    await call(page, 'theme', 'dark')
    await expect(page.locator('.ember-ribbon')).toHaveAttribute('data-theme', 'dark')
    await expect(pane(page)).toHaveAttribute('data-theme', 'dark')
    expect(await page.evaluate((one) => one.isConnected, before)).toBe(true)
    expect(problems).toEqual([])
  })

  test('goes on where it was when its element comes back', async ({ page }) => {
    const problems = await open(page)
    await click(page, part(page, 'shop.offers').locator('h2'))
    await tab(page, 'Layout').click()
    await page.evaluate(async () => {
      const editor = document.querySelector('ember-page-editor')
      const [parent, next] = [editor.parentElement, editor.nextSibling]
      editor.remove()
      await new Promise((resolve) => setTimeout(resolve, 50))
      parent.insertBefore(editor, next)
    })
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Kaffee bei Anna')
    await expect(tab(page, 'Layout')).toHaveAttribute('aria-selected', 'true')
    await expect(pane(page).locator('input[name=title]')).toHaveValue('Kaffee')
    expect(await page.locator('.ember-ribbon').count()).toBe(1)
    expect(problems).toEqual([])
  })

  test('changes nothing where the page may only be read', async ({ page }) => {
    await open(page)
    await call(page, 'readOnly', true)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.type('x')
    await call(page, 'order', 'field', 'title')
    await settle(page)
    expect(await call(page, 'value')).toBe(await call(page, 'fresh'))
    await call(page, 'readOnly', false)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('Home')
    await page.keyboard.type('x')
    await expect.poll(() => call(page, 'value')).toContain('xSehen Sie sich um.')
  })

  test('offers the colours of the site and stores a design only when there is one', async ({ page }) => {
    await open(page)
    await click(page, text(page, 'Sehen Sie sich um.'))
    const ink = await surface(page).evaluate((one) => getComputedStyle(one).color)
    expect(ink).toBe('rgb(26, 43, 60)')
    const colours = await page.evaluate(() => [...document.querySelectorAll('.ember-ribbon [data-value], .ember-inspector [data-value]')].map((one) => one.dataset.value))
    expect(colours.join('|').toLowerCase()).toMatch(/1a2b3c|text1/)
    expect(await call(page, 'value')).not.toContain('1a2b3c')
  })

  test('sends no form of the page with one of its own', async ({ page }) => {
    await open(page)
    // As the form around the editor hears it.
    await page.evaluate(() => {
      window.sent = 0
      document.querySelector('main').addEventListener('submit', () => window.sent++)
    })
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await page.keyboard.press('Shift+Home')
    await tab(page, 'Einfügen').click()
    await settle(page)
    await command(page, 'link').click()
    const window_ = page.locator('dialog[open]')
    await window_.locator('input').first().fill('https://example.org/karte')
    await page.keyboard.press('Enter')
    await expect(window_).toHaveCount(0)
    await expect(surface(page).locator('a[href="https://example.org/karte"]')).toHaveCount(1)
    expect(await page.evaluate(() => window.sent)).toBe(0)
  })

  test('looks as ever where the page lets nobody write styles into it', async ({ page }) => {
    await page.addInitScript(() => {
      window.refused = []
      document.addEventListener('securitypolicyviolation', (event) => window.refused.push(event.violatedDirective))
    })
    const problems = await open(page, { strict: true })
    await click(page, part(page, 'shop.offers').locator('h2'))
    await expect(page.locator('.ember-part-frame')).toHaveCSS('border-top-style', 'solid')
    await expect(pane(page)).toHaveCSS('display', 'flex')
    // The harness's own styles, and none of the editor's.
    expect(await page.evaluate(() => window.refused)).toHaveLength(1)

    // Rules that change while the editor runs: the cells of a table.
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await tab(page, 'Einfügen').click()
    // The page scrolled to the tab, and a menu closes when what is under it moves.
    await settle(page)
    await command(page, 'table-grid').click()
    await page.locator('.ember-ribbon [popover]:popover-open [data-value="1x2"]').click()
    const cells = surface(page).locator('td, th')
    await expect(cells).toHaveCount(2)
    const [from, to] = [await cells.nth(0).boundingBox(), await cells.nth(1).boundingBox()]
    await page.mouse.move(from.x + 8, from.y + 8)
    await page.mouse.down()
    await page.mouse.move(to.x + 10, to.y + 8, { steps: 8 })
    await page.mouse.up()
    await expect(cells.nth(0)).toHaveCSS('background-color', 'rgba(56, 120, 255, 0.2)')
    // WebKit can deliver the live-sheet fallback violations after the selection has painted.
    await settle(page)
    const before = (await page.evaluate(() => window.refused)).length
    await click(page, cells.nth(0), { button: 'right' })
    await expect(page.locator('.ember-context-menu--short')).toHaveCSS('position', 'fixed')
    await settle(page)
    expect(await page.evaluate(() => window.refused)).toHaveLength(before)
    // An installed Firefox (EMBER_FIREFOX_CHANNEL) tells what a policy refuses as an error of the page.
    expect(problems.filter((problem) => !problem.startsWith('Content-Security-Policy'))).toEqual([])
  })
})

test.describe('who only writes', () => {
  test('changes the text of the regions and nothing of the layout', async ({ page }) => {
    const problems = await open(page, { content: true })
    await expect(tab(page, 'Layout')).toHaveCount(0)
    await click(page, text(page, 'Sehen Sie sich um.'))
    await page.keyboard.press('End')
    await page.keyboard.type(' Bitte!')
    await expect.poll(() => call(page, 'value')).toContain('Sehen Sie sich um. Bitte!')
    expect(await call(page, 'checked')).toBe(await call(page, 'value'))
    expect(await call(page, 'value')).not.toContain('protection')
    await expect(pane(page).locator('[data-section="region"]')).toHaveCount(0)
    // The settings of a part are content.
    await click(page, part(page, 'shop.offers').locator('h2'))
    const title = pane(page).locator('input[name=title]')
    await title.fill('Tee')
    await title.press('Tab')
    await expect(part(page, 'shop.offers').locator('h2')).toHaveText('Tee bei Anna')
    expect(problems).toEqual([])
  })
})
