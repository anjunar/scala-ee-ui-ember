import { test, expect } from '@playwright/test'

// A page of the web profile (`ember-web`): bands across the window, a grid of three columns, a text box and a picture in
// the text. The same places in every engine, from the server's HTML and in the editor.

const settle = (page) =>
  page.evaluate(() => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve))))

async function openReader(page, width = 1280, path = '/web') {
  await page.setViewportSize({ width, height: 900 })
  await page.goto(path)
  // Pictures of the page load when they are near; their places are theirs before.
  await settle(page)
}

async function openEditor(page, ribbon = false) {
  await page.setViewportSize({ width: 1280, height: 900 })
  await page.goto('/web/editor')
  await page.waitForFunction(() => window.ready === true)
  expect(await page.evaluate((r) => window.web.mount(document.getElementById('root'), r), ribbon)).toBe('')
  await settle(page)
}

const call = (page, name, ...args) =>
  page.evaluate(([method, values]) => window.web[method](...values), [name, args])

// What a page's elements take of the window, from the left edge of the first band, rounded to the pixel.
const places = (page) =>
  page.evaluate(() => {
    const band = (tag) => document.querySelector(`#root ${tag}`)
    const left = band('header').getBoundingClientRect().x
    const box = (element) => {
      const { x, width, height } = element.getBoundingClientRect()
      return [x - left, width, height].map(Math.round)
    }
    const across = (element) => box(element).slice(0, 2)
    const grid = [...document.querySelectorAll('#root main > div')].find(
      (element) => getComputedStyle(element).display === 'grid'
    )
    const cells = [...grid.children].flatMap((row) => [...row.children])
    const floated = [...document.querySelectorAll('#root main div')].find(
      (element) => getComputedStyle(element).float === 'right'
    )
    const top = (element) => element.getBoundingClientRect().y
    return {
      header: box(band('header')),
      main: across(band('main')),
      footer: box(band('footer')),
      grid: across(grid),
      cells: cells.map(across),
      gap: Math.round(top(cells[3]) - cells[0].getBoundingClientRect().bottom),
      rows: [cells[0], cells[1], cells[2]].map((cell) => Math.round(top(cell) - top(cells[0]))),
      heading: across(document.querySelector('#root h1')),
      box: across(floated),
      beside: Math.round(top(floated) - top(floated.parentElement)),
      picture: box(document.querySelector('#root img')),
    }
  })

// The picture behind the first band: its place, whether it fades at two edges, whether a click there is the picture's, and
// what stands in it.
const behindHeader = (page) =>
  page.evaluate(() => {
    const band = document.querySelector('#root header')
    const picture = band.firstElementChild
    const { x, width, height } = picture.getBoundingClientRect()
    const left = band.getBoundingClientRect().x
    const style = getComputedStyle(picture)
    const mask = style.maskImage
    const at = document.elementFromPoint(x + width / 2, picture.getBoundingClientRect().y + 12)
    return {
      place: [x - left, width, height].map(Math.round),
      fades: mask.split('linear-gradient').length === 3 && style.maskComposite.startsWith('intersect'),
      hit: at === picture,
      kind: picture.firstElementChild ? 'some' : 'none',
    }
  })

const WIDE = {
  header: [0, 1280, 300],
  main: [0, 1280],
  footer: [0, 1280, 120],
  grid: [190, 900],
  cells: [[190, 210], [430, 420], [880, 210], [190, 210], [430, 420], [880, 210]],
  gap: 20,
  rows: [0, 0, 0],
  heading: [190, 900],
  box: [850, 240],
  beside: 0,
  picture: [190, 600, 300],
}

const NARROW = {
  header: [0, 400, 300],
  main: [0, 400],
  footer: [0, 400, 120],
  grid: [20, 360],
  cells: [[20, 75], [125, 150], [305, 75], [20, 75], [125, 150], [305, 75]],
  gap: 20,
  rows: [0, 0, 0],
  heading: [20, 360],
  box: [140, 240],
  beside: 0,
  picture: [20, 360, 180],
}

test.describe('a page of bands and a grid', () => {
  test("takes the same places in every engine, from the server's HTML", async ({ page }) => {
    await openReader(page)
    expect(await places(page)).toEqual(WIDE)
    // The heading stands in the middle of its band.
    const middle = await page.evaluate(() => {
      const band = document.querySelector('#root header').getBoundingClientRect()
      const title = document.querySelector('#root h1')
      const range = document.createRange()
      range.selectNodeContents(title)
      const words = range.getBoundingClientRect()
      return Math.abs(band.y + band.height / 2 - (words.y + words.height / 2))
    })
    expect(middle).toBeLessThan(24)
  })

  test('has a picture behind a band, at its side and fading out', async ({ page }) => {
    await openReader(page)
    expect(await behindHeader(page)).toEqual({
      place: [768, 512, 300],
      fades: true,
      hit: false,
      kind: 'none',
    })
  })

  test('shares a narrow window out by the same shares', async ({ page }) => {
    await openReader(page, 400)
    expect(await places(page)).toEqual(NARROW)
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(400)
  })

  test('is a component of an application as well, which the browser takes over in place', async ({ page }) => {
    await openReader(page, 1280, '/web/page')
    await page.waitForFunction(() => window.ready === true)
    expect(await places(page)).toEqual(WIDE)
    const served = await page.evaluate(() => {
      const root = document.getElementById('root')
      window.kept = [...root.querySelectorAll('*')]
      return root.innerHTML
    })
    expect(await page.evaluate(() => window.web.hydratePage(document.getElementById('root')))).toBe('')
    expect(await page.evaluate(() => document.getElementById('root').innerHTML)).toBe(served)
    expect(await page.evaluate(() => window.kept.every((element) => element.isConnected))).toBe(true)
    expect(await places(page)).toEqual(WIDE)
  })

  test('opens and closes a heading for a reader', async ({ page }) => {
    await openReader(page)
    const answer = page.getByText('Eine Antwort')
    await expect(answer).toBeHidden()
    await page.getByText('Eine Frage').click()
    await expect(answer).toBeVisible()
    await expect(page.locator('#root summary h2')).toHaveCount(1)
  })

  test('is the same page in the editor, with all of it open', async ({ page }) => {
    await openEditor(page)
    const shown = await places(page)
    const width = shown.header[1]
    const side = Math.max(20, (width - 900) / 2)
    const content = Math.min(900, width - 40)
    const share = (content - 60) / 4
    const near = (actual, expected) => expect(Math.abs(actual - expected)).toBeLessThanOrEqual(1)
    near(shown.main[1], width)
    near(shown.grid[0], side)
    near(shown.grid[1], content)
    shown.cells.forEach(([x, w], index) => {
      near(x, side + [0, share + 30, 3 * share + 60][index % 3])
      near(w, [share, 2 * share, share][index % 3])
    })
    near(shown.box[0], side + content - 240)
    expect(shown.header[2]).toBe(300)
    await expect(page.getByText('Eine Antwort')).toBeVisible()
  })

  test('is typed into in a band, a cell and a text box', async ({ page }) => {
    await openEditor(page)
    for (const [words, at] of [['Willkommen', 10], ['Zwei', 4], ['Im Kasten', 9], ['Fuß', 3]]) {
      await call(page, 'caret', words, at)
      await settle(page)
      await page.keyboard.type('!')
    }
    expect(await call(page, 'bands')).toEqual([
      'Willkommen!',
      'Eins Zwei! Drei Vier Fünf Sechs Im Kasten! Neben diesem Text steht ein Kasten, und darunter ein Bild. Eine Frage Eine Antwort',
      'Fuß!',
    ])
    await expect(page.locator('#root main')).toContainText('Zwei!')
  })

  // A site dresses its pages: what its style sheet makes of the words is what an author sees, and so what the tools say.
  test('says in its tools how the words look, also where only the site says it', async ({ page }) => {
    await openEditor(page)
    await page.addStyleTag({
      content: `
        #root h1 { font-family: system-ui, "Courier New", monospace !important; font-size: 40px !important; font-weight: 700 !important }
        #root footer p { font-style: italic }`,
    })
    const tool = (name) => page.locator(`[data-command="${name}"]`)
    const pressed = (name, on) => expect(tool(name)).toHaveAttribute('aria-pressed', String(on))
    const heading = page.locator('#root h1')
    const look = () =>
      heading.evaluate((element) => {
        const { fontWeight, fontFamily } = getComputedStyle(element.querySelector('span'))
        return [fontWeight, fontFamily.replaceAll('"', '')]
      })

    // The document's own word where the site says nothing.
    await call(page, 'caret', 'Zwei', 2)
    await expect(tool('font-size')).toHaveValue('11')
    const own = await tool('font-family').inputValue()
    expect(own).not.toBe('')
    await pressed('bold', false)
    await pressed('italic', false)

    // The site's.
    await call(page, 'caret', 'Willkommen', 10)
    await expect(tool('font-family')).toHaveValue('Courier New')
    await expect(tool('font-size')).toHaveValue('30')
    await pressed('bold', true)
    await pressed('italic', false)
    await call(page, 'caret', 'Fuß', 1)
    await expect(tool('font-family')).toHaveValue(own)
    await pressed('bold', false)
    await pressed('italic', true)

    // It is so after a change as well: the tools read what the page shows then.
    await call(page, 'caret', 'Willkommen', 10)
    await page.keyboard.type('!')
    await expect(heading).toHaveText('Willkommen!')
    await expect(tool('font-family')).toHaveValue('Courier New')

    // Switched off by the button, and on again; and by the keys.
    await page.keyboard.press('Home')
    await page.keyboard.press('Shift+End')
    await tool('bold').click()
    await pressed('bold', false)
    expect(await look()).toEqual(['400', 'system-ui, Courier New, monospace'])
    await tool('bold').click()
    await pressed('bold', true)
    expect((await look())[0]).toBe('700')
    await page.keyboard.press('ControlOrMeta+b')
    await pressed('bold', false)
    expect((await look())[0]).toBe('400')
    await page.keyboard.press('ControlOrMeta+i')
    await pressed('italic', true)
  })

  test('follows its bands when they change, move, come and go', async ({ page }) => {
    await openEditor(page)
    const tags = () =>
      page.evaluate(() =>
        [...document.querySelectorAll('#root [data-ember-band]')].map(
          (band) => `${band.tagName.toLowerCase()}: ${band.textContent.trim().slice(0, 10)}`
        )
      )
    expect(await tags()).toEqual(['header: Willkommen', 'main: EinsZweiDr', 'footer: Fuß'])
    // The text keeps its element while its band moves around it.
    await page.evaluate(() => {
      window.kept = [...document.querySelectorAll('#root [data-ember-node="h"], #root [data-ember-node="foot"]')]
    })
    await call(page, 'caret', 'Fuß', 3)
    expect(await call(page, 'moveBand', true)).toBe('Handled')
    expect(await call(page, 'moveBand', true)).toBe('Handled')
    expect(await tags()).toEqual(['footer: Fuß', 'header: Willkommen', 'main: EinsZweiDr'])
    expect(await page.evaluate(() => window.kept.every((element) => element.isConnected))).toBe(true)
    await settle(page)
    await page.keyboard.type('!')
    expect((await call(page, 'bands'))[0]).toBe('Fuß!')
    // The first band's looks are in the document's head: the page follows them too.
    expect(await call(page, 'changeBand', 'Navigation', 60)).toBe('Handled')
    expect(await tags()).toEqual(['nav: Fuß!', 'header: Willkommen', 'main: EinsZweiDr'])
    expect(await page.evaluate(() => document.querySelector('#root nav').getBoundingClientRect().height)).toBe(60)
    expect(await call(page, 'insertBand')).toBe('Handled')
    await settle(page)
    await page.keyboard.type('Neu')
    expect(await tags()).toEqual(['nav: Fuß!', 'section: Neu', 'header: Willkommen', 'main: EinsZweiDr'])
    expect(await call(page, 'deleteBand')).toBe('Handled')
    expect(await tags()).toEqual(['nav: Fuß!', 'header: Willkommen', 'main: EinsZweiDr'])
    await page.keyboard.press('ControlOrMeta+z')
    await page.keyboard.press('ControlOrMeta+z')
    expect(await tags()).toEqual(['nav: Fuß!', 'section: ', 'header: Willkommen', 'main: EinsZweiDr'])
  })

  test('is laid out from the ribbon', async ({ page }) => {
    await openEditor(page, true)
    const item = (id) => page.locator(`.ember-ribbon [data-command="${id}"]`).first()
    const dialog = page.locator('dialog.ember-form-dialog')
    const nav = page.locator('#root nav')
    await call(page, 'caret', 'Fuß', 3)
    await settle(page)
    await item('band-setup').click()
    await dialog.getByLabel('Teil der Seite').selectOption({ label: 'Navigation' })
    await dialog.getByLabel('Mindesthöhe').fill('64 px')
    await dialog.getByLabel('Breite des Inhalts').selectOption({ label: 'Wie die Website' })
    await dialog.getByRole('button', { name: 'OK' }).click()
    await expect(dialog).toHaveCount(0)
    await expect(nav).toHaveCSS('min-height', '64px')
    await expect(page.locator('#root footer')).toHaveCount(0)
    await item('band-up').click()
    await item('band-up').click()
    expect((await call(page, 'bands'))[0]).toBe('Fuß')
    await expect(item('band-up')).toHaveAttribute('aria-disabled', 'true')
    await item('band-insert').click()
    await page.keyboard.type('Frisch')
    expect((await call(page, 'bands')).slice(0, 2)).toEqual(['Fuß', 'Frisch'])
    // The looks of the paragraph at the caret.
    await item('looks-setup').click()
    await dialog.getByLabel('Höchstens so breit').fill('320')
    await dialog.getByLabel('Schatten').selectOption({ label: 'Mittel' })
    await dialog.getByRole('button', { name: 'OK' }).click()
    const fresh = page.locator('#root [data-ember-band] p', { hasText: 'Frisch' })
    await expect(fresh).toHaveCSS('max-width', '320px')
    await expect(fresh).not.toHaveCSS('box-shadow', 'none')
  })
})
