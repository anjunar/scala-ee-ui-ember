import { test, expect } from '@playwright/test'
import { fixturePng } from '../media-server.mjs'

// The control of a form as an island (`ember-control`, `ember-control-client`, docs/ISLAND.md): the page writes
// `editor("description") { … }` with the program that shows it, as a page that runs on a server does, and the two know
// nothing of each other but the element.

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.markdown[method](...values), [name, args])

async function open(page, text = '', options = {}, query = '') {
  const problems = []
  page.on('pageerror', (error) => problems.push(String(error)))
  await page.goto(`/markdown${query}`)
  await page.waitForFunction(() => window.ready === true)
  await page.evaluate(
    ([source, said]) => window.markdown.mount(document.getElementById('root'), source, said),
    [text, options]
  )
  await settle(page)
  return problems
}

const element = (page) => page.locator('ember-markdown-editor')
const surface = (page) => element(page).locator('.scalajs-ui-editor__surface')
const area = (page) => page.locator('ember-markdown-editor + .scalajs-ui-editor textarea')
const source = (page) => element(page).locator('textarea')
const view = (page) => element(page).locator('select')
const tool = (page, id) => element(page).locator(`[data-command="${id}"]`)
const dialog = (page) => page.locator('dialog.ember-markdown-dialog')
const value = (page) => call(page, 'value')
const told = (page) => call(page, 'told')

// Selects the first `words` of the text, as a user who drags over them.
async function select(page, words) {
  await surface(page).evaluate((root, wanted) => {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const at = node.data.indexOf(wanted)
      if (at < 0) continue
      root.focus()
      getSelection().setBaseAndExtent(node, at, node, at + wanted.length)
      return
    }
    throw new Error(`no ${wanted}`)
  }, words)
  await settle(page)
}

async function atTheEnd(page) {
  await surface(page).evaluate((root) => {
    root.focus()
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT)
    let last = null
    for (let node = walker.nextNode(); node; node = walker.nextNode()) last = node
    if (last) getSelection().collapse(last, last.data.length)
  })
  await settle(page)
}

test.use({ viewport: { width: 1100, height: 900 } })

test.describe('writing', () => {
  test('shows the text and tells the page what the author makes of it, as Markdown', async ({ page }) => {
    const problems = await open(page, '# Guten Morgen\n\nEin Kaffee.\n')
    await expect(surface(page).locator('h1')).toHaveText('Guten Morgen')
    await expect(area(page)).toBeHidden()
    expect(await value(page)).toBe('# Guten Morgen\n\nEin Kaffee.\n')
    expect(await call(page, 'isDirty')).toBe(false)

    await atTheEnd(page)
    await page.keyboard.type(' Und Kuchen.')
    await expect.poll(() => value(page)).toBe('# Guten Morgen\n\nEin Kaffee. Und Kuchen.\n')
    expect(await call(page, 'isDirty')).toBe(true)
    // The page shows it too, and the text has kept its cursor and its history.
    await expect(page.locator('.shown p')).toHaveText('Ein Kaffee. Und Kuchen.')
    await page.keyboard.type('!')
    await expect.poll(() => value(page)).toContain('Kuchen.!')
    await tool(page, 'undo').click()
    await expect.poll(() => value(page)).not.toContain('!')
    expect(problems).toEqual([])
  })

  test('has the tools of the plug-ins that the page names, with drawings and words of their own', async ({ page }) => {
    await open(page, 'Ein Kaffee.', { short: true })
    const commands = await element(page).locator('.ember-toolbar [data-command]').evaluateAll((all) => all.map((one) => one.dataset.command))
    expect(commands).toEqual(['undo', 'redo', 'bold', 'italic', 'inline-code', 'bullet-list', 'ordered-list', 'indent', 'outdent', 'link'])
    // No icon font: a page needs none for the editor.
    await expect(element(page).locator('.material-icons')).toHaveCount(0)
    await expect(tool(page, 'bold').locator('svg')).toHaveCount(1)
    // One word is the page's, the others are the program's.
    await expect(tool(page, 'bold')).toHaveAttribute('aria-label', 'Kräftig')
    await expect(tool(page, 'italic')).toHaveAttribute('aria-label', 'Kursiv')
    await expect(surface(page)).toHaveAttribute('aria-label', 'Beschreibung')

    await select(page, 'Kaffee')
    await tool(page, 'bold').click()
    await expect.poll(() => value(page)).toBe('Ein **Kaffee**.\n')
    await expect(tool(page, 'bold')).toHaveAttribute('aria-pressed', 'true')
    await tool(page, 'bullet-list').click()
    await expect.poll(() => value(page)).toBe('- Ein **Kaffee**.\n')
  })

  test('has every tool where the page names none', async ({ page }) => {
    await open(page, 'Text')
    for (const id of ['heading-1', 'quote', 'link', 'image', 'upload-image', 'code-block', 'rule']) await expect(tool(page, id)).toHaveCount(1)
    await expect(element(page).locator('.material-icons')).toHaveCount(0)
  })

  test('sends no form of the page with its own', async ({ page }) => {
    const problems = await open(page, 'Zur Karte.')
    await select(page, 'Karte')
    await tool(page, 'link').click()
    await expect(dialog(page)).toBeVisible()
    await expect(dialog(page).locator('h2')).toHaveText('Link bearbeiten')
    const address = dialog(page).getByLabel('Adresse')
    await expect(address).toBeFocused()

    await address.fill('javascript:alert(1)')
    await page.keyboard.press('Enter')
    await expect(dialog(page).getByRole('alert')).toContainText('Diese Adresse ist nicht erlaubt.')
    expect(await value(page)).toBe('Zur Karte.')

    await address.fill('https://example.org/karte')
    await page.keyboard.press('Enter')
    await expect(dialog(page)).toHaveCount(0)
    await expect.poll(() => value(page)).toBe('Zur [Karte](https://example.org/karte).\n')
    expect(await told(page)).toEqual([])
    // Back in the text, where the author was.
    await expect(surface(page)).toBeFocused()

    await page.getByRole('button', { name: 'Speichern' }).click()
    expect(await told(page)).toEqual(['submit Zur [Karte](https://example.org/karte).\n'])
    expect(problems).toEqual([])
  })

  test('closes a dialog with Escape and changes nothing', async ({ page }) => {
    await open(page, 'Zur Karte.')
    await select(page, 'Karte')
    await tool(page, 'link').click()
    await dialog(page).getByLabel('Adresse').fill('https://example.org')
    await page.keyboard.press('Escape')
    await expect(dialog(page)).toHaveCount(0)
    expect(await value(page)).toBe('Zur Karte.')
    // Nothing is selected that could be a link.
    await atTheEnd(page)
    await tool(page, 'link').click()
    await dialog(page).getByLabel('Adresse').fill('https://example.org')
    await page.keyboard.press('Enter')
    await expect(dialog(page).getByRole('alert')).toHaveText('Wählen Sie zuerst den Text für den Link aus.')
    await dialog(page).getByRole('button', { name: 'Abbrechen' }).click()
    await expect(dialog(page)).toHaveCount(0)
  })

  test('saves what was just written, however fast the author is', async ({ page }) => {
    await open(page, 'Kaffee')
    await atTheEnd(page)
    await page.keyboard.type(' schwarz', { delay: 0 })
    await page.getByRole('button', { name: 'Speichern' }).click()
    expect(await told(page)).toEqual(['submit Kaffee schwarz\n'])
  })

  test('shows its hint while there is no text', async ({ page }) => {
    await open(page, '', { placeholder: 'Was gibt es Neues?' })
    const hint = element(page).locator('.scalajs-ui-editor__placeholder')
    await expect(hint).toBeVisible()
    await expect(hint).toHaveText('Was gibt es Neues?')
    await call(page, 'say', 'Und sonst?')
    await expect(hint).toHaveText('Und sonst?')
    await surface(page).click()
    await page.keyboard.type('Alles')
    await expect(hint).toBeHidden()
    await expect.poll(() => value(page)).toBe('Alles\n')
  })
})

test.describe('the page', () => {
  test('changes the text, and is told of nothing it knows', async ({ page }) => {
    await open(page, 'Alt')
    await call(page, 'set', '- eins\n- zwei\n')
    await expect(surface(page).locator('li')).toHaveCount(2)
    expect(await value(page)).toBe('- eins\n- zwei\n')
    expect(await call(page, 'isDirty')).toBe(false)
    await call(page, 'set', '')
    await expect(surface(page)).toHaveText('')
    expect(await value(page)).toBe('')
  })

  test('keeps the text area behind the editor as the text is', async ({ page }) => {
    await open(page, 'Alt')
    await atTheEnd(page)
    await page.keyboard.type('er Text')
    // It is what the author gets if the editor should not come the next time.
    await expect(area(page)).toHaveValue('Alter Text\n')
    await call(page, 'set', 'Neu')
    await expect(area(page)).toHaveValue('Neu')
    await expect(surface(page)).toHaveText('Neu')
  })

  test('decides whether the text can be written', async ({ page }) => {
    await open(page, 'Fest.', { editable: false, views: false })
    await expect(surface(page)).toHaveAttribute('contenteditable', 'false')
    await expect(element(page).locator('.ember-toolbar')).toBeHidden()
    await call(page, 'edit', true)
    await expect(surface(page)).toHaveAttribute('contenteditable', 'true')
    await expect(element(page).locator('.ember-toolbar').first()).toBeVisible()
    await call(page, 'edit', false)
    await expect(surface(page)).toHaveAttribute('contenteditable', 'false')
    expect(await value(page)).toBe('Fest.')
  })

  test('speaks another language', async ({ page }) => {
    await open(page, 'Text')
    await atTheEnd(page)
    await expect(view(page).locator('option').nth(1)).toHaveText('Schreibgeschützt')
    await call(page, 'speak', 'en')
    await expect(tool(page, 'italic')).toHaveAttribute('aria-label', 'Italic')
    await expect(view(page).locator('option').nth(1)).toHaveText('Readonly')
    await call(page, 'speak', 'de')
    await expect(tool(page, 'bold')).toHaveAttribute('aria-label', 'Kräftig')
    // The author has gone on writing in the same editor.
    await page.keyboard.type('!')
    await expect.poll(() => value(page)).toBe('Text!\n')
  })

  test('has another program beside this one', async ({ page }) => {
    const problems = await open(page, 'Text', {}, '?both')
    expect(await page.evaluate(() => customElements.get('ember-page-editor') !== undefined)).toBe(true)
    await atTheEnd(page)
    await page.keyboard.type('!')
    await expect.poll(() => value(page)).toBe('Text!\n')
    expect(problems).toEqual([])
  })
})

test.describe('the view', () => {
  test('is the author\'s to choose, and the page follows', async ({ page }) => {
    await open(page, 'Ein **Kaffee**.')
    await expect(view(page)).toHaveValue('visual')
    await view(page).selectOption('markdown')
    await expect(source(page)).toHaveValue('Ein **Kaffee**.')
    await expect.poll(() => call(page, 'isSource')).toBe(true)
    await source(page).fill('Ein *Tee*.')
    await expect.poll(() => value(page)).toBe('Ein *Tee*.')

    await view(page).selectOption('visual')
    await expect(surface(page).locator('em')).toHaveText('Tee')
    await expect.poll(() => call(page, 'isSource')).toBe(false)

    await view(page).selectOption('readonly')
    await expect(surface(page)).toHaveAttribute('contenteditable', 'false')
    await expect.poll(() => call(page, 'isEditable')).toBe(false)
    await view(page).selectOption('visual')
    await expect.poll(() => call(page, 'isEditable')).toBe(true)
    await expect(surface(page)).toHaveAttribute('contenteditable', 'true')
  })

  test('is the page\'s to choose, and the author follows', async ({ page }) => {
    await open(page, 'Ein **Kaffee**.')
    await page.evaluate(() => {
      window.said = []
      const element = document.querySelector('ember-markdown-editor')
      for (const event of ['view', 'input']) element.addEventListener(event, (said) => window.said.push(`${event} ${said.detail}`))
    })
    await call(page, 'source', true)
    await expect(source(page)).toHaveValue('Ein **Kaffee**.')
    await call(page, 'edit', false)
    await expect(surface(page)).toBeVisible()
    await expect(surface(page)).toHaveAttribute('contenteditable', 'false')
    await expect(surface(page).locator('strong')).toHaveText('Kaffee')
    await expect(view(page)).toHaveValue('readonly')
    // Two words of the page, and one step of the editor's.
    await page.evaluate(() => {
      window.markdown.edit(true)
      window.markdown.source(true)
    })
    await expect(source(page)).toBeVisible()
    await call(page, 'source', false)
    await expect(surface(page).locator('strong')).toHaveText('Kaffee')
    expect(await page.evaluate(() => window.said)).toEqual([])
  })

  test('is the Markdown where the editor cannot show it', async ({ page }) => {
    const problems = await open(page, 'Ein <video src="x"></video>\n\n![Fern](https://example.org/a.png)\n')
    await expect(source(page)).toHaveValue(/!\[Fern\]/)
    await expect(element(page).getByRole('status').filter({ hasText: /\S/ })).toHaveCount(1)
    await expect.poll(() => call(page, 'isSource')).toBe(true)
    // The page's check says it as well, once the author has been there: the text has a picture from elsewhere.
    await source(page).fill('![Fern](https://example.org/a.png)')
    await expect.poll(() => call(page, 'errors')).toHaveLength(1)
    await source(page).fill('Ohne Bild')
    await view(page).selectOption('visual')
    await expect(surface(page)).toHaveText('Ohne Bild')
    await expect.poll(() => call(page, 'errors')).toEqual([])
    expect(problems).toEqual([])
  })
})

test.describe('pictures', () => {
  test('go to the page\'s address and stand in the text at the one it answers', async ({ page }) => {
    const sent = []
    page.on('request', (request) => {
      if (request.method() === 'POST') sent.push([new URL(request.url()).pathname, request.headers()['content-type'], request.headers()['x-file-name']])
    })
    await open(page, 'Bild:')
    await atTheEnd(page)
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), tool(page, 'upload-image').click()])
    await chooser.setFiles({ name: 'Straße.png', mimeType: 'image/png', buffer: fixturePng })
    await expect(surface(page).locator('img')).toHaveAttribute('src', '/picture.svg')
    await expect.poll(() => value(page)).toContain('](/picture.svg)')
    expect(sent).toEqual([['/pictures', 'image/png', 'Stra%C3%9Fe.png']])
    const log = await told(page)
    expect(log[0]).toBe('1')
    expect(log.at(-1)).toBe('0')
  })

  test('say so when the page refuses one', async ({ page }) => {
    await open(page, 'Bild:')
    await atTheEnd(page)
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), tool(page, 'upload-image').click()])
    await chooser.setFiles({ name: 'zu groß.png', mimeType: 'image/png', buffer: fixturePng })
    const status = element(page).locator('.scalajs-ui-editor__media-status')
    await expect(status).toContainText('zu groß.png')
    await expect.poll(async () => (await told(page)).at(-1)).toContain('zu groß.png')
    expect(await value(page)).toBe('Bild:')
  })

  test('come only from where the page has them', async ({ page }) => {
    await open(page, 'Bild:')
    await atTheEnd(page)
    await tool(page, 'image').click()
    const address = dialog(page).getByRole('textbox').first()
    await address.fill('/elsewhere/a.png')
    await page.keyboard.press('Enter')
    await expect(dialog(page).getByRole('alert')).not.toBeEmpty()
    await address.fill('/media/a.png')
    await page.keyboard.press('Enter')
    await expect(dialog(page)).toHaveCount(0)
    await expect.poll(() => value(page)).toContain('](/media/a.png)')
    expect(await call(page, 'errors')).toEqual([])
  })

  test('cannot be sent where the page takes none', async ({ page }) => {
    await open(page, 'Bild:', { pictures: false })
    await expect(tool(page, 'image')).toHaveCount(1)
    await expect(tool(page, 'upload-image')).toHaveCount(0)
  })
})

test.describe('before the program', () => {
  const come = (page) =>
    page.evaluate(
      () =>
        new Promise((resolve, reject) => {
          const script = document.createElement('script')
          script.src = '/markdown-editor.js'
          script.onload = resolve
          script.onerror = reject
          document.head.append(script)
        })
    )

  test('the author writes Markdown into the text area', async ({ page }) => {
    const problems = await open(page, 'Ein **Kaffee**.', { placeholder: 'Neues?' }, '?late')
    await expect(area(page)).toBeVisible()
    await expect(area(page)).toHaveValue('Ein **Kaffee**.')
    await expect(area(page)).toHaveAttribute('aria-label', 'Beschreibung')
    await area(page).fill('Ein *Tee*.')
    expect(await value(page)).toBe('Ein *Tee*.')
    await call(page, 'set', 'Neu')
    await expect(area(page)).toHaveValue('Neu')
    await page.getByRole('button', { name: 'Speichern' }).click()
    expect(await told(page)).toEqual(['submit Neu'])
    expect(problems).toEqual([])
  })

  test('nobody loses what they have begun', async ({ page }) => {
    await open(page, '', {}, '?late')
    await area(page).click()
    await page.keyboard.type('Ein **Tee**')
    await come(page)
    await settle(page)
    // Not from under the author's fingers.
    await expect(area(page)).toBeFocused()
    await page.keyboard.type(', bitte')
    await page.locator('input[name="title"]').click()
    await expect(surface(page).locator('strong')).toHaveText('Tee')
    await expect(area(page)).toBeHidden()
    expect(await value(page)).toBe('Ein **Tee**, bitte')
    await atTheEnd(page)
    await page.keyboard.type('!')
    await expect.poll(() => value(page)).toBe('Ein **Tee**, bitte!\n')
  })

  test('who has not begun begins in the editor', async ({ page }) => {
    await open(page, '', {}, '?late')
    await area(page).click()
    await come(page)
    await expect(surface(page)).toBeFocused()
    await page.keyboard.type('Tee')
    await expect.poll(() => value(page)).toBe('Tee\n')
  })
})

test.describe('a page that is built again', () => {
  // As the browser of a page on a server does it: the new element gets what the old one had to say of its state.
  const again = (page) =>
    page.evaluate(() => {
      const old = document.querySelector('ember-markdown-editor')
      const kept = old.viewState
      const hadFocus = old.contains(document.activeElement)
      window.markdown.again()
      const next = document.querySelector('ember-markdown-editor')
      next.viewState = kept
      if (hadFocus) next.focus()
      return kept
    })

  test('leaves the author where they were', async ({ page }) => {
    const problems = await open(page, '- eins\n- zwei drei\n')
    await select(page, 'zwei')
    await again(page)
    await settle(page)
    await expect(surface(page)).toBeFocused()
    await page.keyboard.type('vier')
    await expect.poll(() => value(page)).toBe('- eins\n- vier drei\n')
    expect(problems).toEqual([])
  })

  test('leaves the author in the Markdown', async ({ page }) => {
    await open(page, 'Ein Kaffee.')
    await view(page).selectOption('markdown')
    await source(page).evaluate((one) => {
      one.focus()
      one.setSelectionRange(4, 10)
    })
    await again(page)
    await expect(source(page)).toBeFocused()
    await page.keyboard.type('Tee')
    await expect.poll(() => value(page)).toBe('Ein Tee.')
  })
})

test('needs no permission to write styles or programs into the page', async ({ page }) => {
  await page.addInitScript(() => {
    window.refused = []
    document.addEventListener('securitypolicyviolation', (event) => window.refused.push(`${event.violatedDirective} ${event.blockedURI}`))
  })
  const problems = await open(page, 'Ein  Kaffee mit Karte.\n\n```scala\nval a = 1\n```\n\n| a | b |\n| --- | --- |\n| c | d |\n', {}, '?strict')
  // What the editor writes as a style has come through.
  await expect(surface(page).locator('p').first()).toHaveCSS('white-space-collapse', 'preserve')
  await select(page, 'Karte')
  await tool(page, 'link').click()
  await expect(dialog(page)).toHaveCSS('position', 'fixed')
  await page.keyboard.press('Escape')
  const cells = surface(page).locator('td')
  const [from, to] = [await cells.nth(0).boundingBox(), await cells.nth(1).boundingBox()]
  await page.mouse.move(from.x + 8, from.y + 8)
  await page.mouse.down()
  await page.mouse.move(to.x + 10, to.y + 8, { steps: 8 })
  await page.mouse.up()
  // Rules that change while the editor runs go another way where the browser refuses them.
  await expect(cells.nth(0)).not.toHaveCSS('background-color', 'rgba(0, 0, 0, 0)')
  expect(await page.evaluate(() => window.refused.filter((one) => !one.startsWith('style-src-elem')))).toEqual([])
  // An installed Firefox (EMBER_FIREFOX_CHANNEL) tells what a policy refuses as an error of the page.
  expect(problems.filter((one) => !one.startsWith('Content-Security-Policy'))).toEqual([])
})

test.describe('on a phone', () => {
  test.use({ viewport: { width: 390, height: 800 } })

  test('has its tools behind three buttons and stays on the page', async ({ page }) => {
    const problems = await open(page, 'Ein Kaffee.')
    await select(page, 'Kaffee')
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
    await tool(page, 'mobile-format').click()
    const panel = page.locator('.scalajs-ui-editor__mobile-panel:popover-open')
    await expect(panel).toBeVisible()
    const box = await panel.boundingBox()
    expect(box.x).toBeGreaterThanOrEqual(0)
    expect(box.x + box.width).toBeLessThanOrEqual(390)
    await expect(panel.locator('.material-icons')).toHaveCount(0)
    await panel.locator('[data-command="inline-code"]').click()
    await expect.poll(() => value(page)).toBe('Ein `Kaffee`.\n')
    await tool(page, 'mobile-insert').click()
    await panel.locator('[data-command="link"]').click()
    await expect(dialog(page)).toBeVisible()
    const window_ = await dialog(page).boundingBox()
    expect(window_.width).toBeLessThanOrEqual(390)
    await dialog(page).getByLabel('Adresse').fill('https://example.org')
    await dialog(page).getByRole('button', { name: 'Übernehmen' }).click()
    await expect.poll(() => value(page)).toContain('https://example.org')
    expect(await told(page)).toEqual([])
    expect(problems).toEqual([])
  })
})
