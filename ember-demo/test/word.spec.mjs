import { test, expect } from '@playwright/test'

// The Word editor's page (D-WL123): DocumentEditor with pages over the demos' sample document, under the ribbon
// (docs/RIBBON-PLAN.md).
const host = page => page.locator('.word-host')
const status = page => page.locator('.word-host .ember-document-editor__status')
const pageStatus = page => status(page).locator('[data-status="page"]')
const firstPage = page => page.locator('.word-host .ember-page').first()
// The sheets the reader sees, not the copies the page view measures with.
const sheets = page => page.locator('.word-host .ember-document-editor__surface:not(.ember-page-measure) .ember-page')

// The ribbon's tabs, and a command in the panel of the selected one or in an open menu.
const tab = (page, name) => page.locator('.word-host .ember-ribbon').getByRole('tab', { name, exact: true })
const command = (page, id) => page.locator(`.word-host .ember-ribbon [data-command="${id}"]`).first()

async function open(page) {
  await page.goto('./#word')
  await expect(host(page)).toHaveAttribute('data-word', 'ready')
}

// Chooses an option of a list in the ribbon by its name.
async function choose(page, id, name) {
  await page.locator(`.word-host .ember-ribbon [data-menu="${id}"]`).click()
  await page.locator('.word-host .ember-ribbon').getByRole('option', { name, exact: true }).click()
}

test('the Word page shows the sample on pages, in English, and switches to the flow view and back', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  await expect(page.getByRole('link', { name: 'Word document' })).toHaveAttribute('aria-current', 'page')
  await expect(page.getByRole('heading', { name: 'A document with pages.' })).toBeVisible()
  await expect(pageStatus(page)).toHaveText(/^Page 1 of \d+$/)
  const count = Number((await pageStatus(page).textContent()).match(/of (\d+)/)[1])
  expect(count).toBeGreaterThanOrEqual(3)
  await expect(status(page).locator('[data-status="language"]')).toHaveAttribute('lang', 'en-US')
  await expect(firstPage(page)).toContainText('Ember Word editor')
  // The headings, the outline list, the table with its merged row.
  await expect(host(page)).toContainText('Styles and characters')
  await expect(host(page)).toContainText('Collect goals')
  // The merged row may break across two pages (D-WL225): its first part starts the text.
  await expect(host(page).locator('td[colspan="3"]').first()).toContainText('Shared')
  // The ribbon is the only command surface; the caret is in the document, so it works.
  await expect(page.locator('.word-host .ember-toolbar')).toHaveCount(0)
  await expect(tab(page, 'Home')).toHaveAttribute('aria-selected', 'true')
  // Every command has its place, WL10's and WL11's among them (D-RB66): there is no tab "More".
  await expect(page.locator('.word-host .ember-ribbon').getByRole('tab'))
    .toHaveText(['File', 'Home', 'Insert', 'Layout', 'References', 'Mailings', 'Review', 'View'])
  await tab(page, 'File').click()
  await expect(page.locator('.word-host .ember-ribbon__label')).toHaveText(['Templates', 'Document', 'Output', 'Options'])
  await tab(page, 'Home').click()
  await expect(command(page, 'bold')).toBeVisible()
  await expect(command(page, 'bold')).not.toHaveAttribute('aria-disabled', 'true')

  await status(page).locator('[data-command="view-flow"]').click()
  await expect(pageStatus(page)).toBeHidden()
  await expect(page.locator('.word-host .ember-page')).toHaveCount(0)
  await expect(status(page).locator('[data-command="view-flow"]')).toHaveAttribute('aria-pressed', 'true')
  await expect(host(page)).toContainText('Ember Word editor')
  await status(page).locator('[data-command="view-pages"]').click()
  await expect(pageStatus(page)).toHaveText(`Page 1 of ${count}`)
  expect(errors).toEqual([])
})

test('typing in the Word page, then another page and back, keeps the document', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  await page.keyboard.type('New: ')
  await expect(firstPage(page)).toContainText('New: Ember Word editor')
  await page.getByRole('link', { name: 'Write an article' }).click()
  await expect(host(page)).toHaveCount(0)
  await page.getByRole('link', { name: 'Word document' }).click()
  await expect(host(page)).toHaveAttribute('data-word', 'ready')
  await expect(firstPage(page)).toContainText('New: Ember Word editor')
  expect(errors).toEqual([])
})

// Autocorrect (WL10) as the browser types: the sample is English, so quotes are English ones; the
// demo's own entries and a symbol are replaced; undo right after a correction takes back that
// correction alone and keeps the typing. The options dialog, on the File tab as Word has it under File,
// Options, shows the options as they are.
test('typing in the Word page corrects as Word does, and undo takes a correction back', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  await page.keyboard.type('adn "so" (c) teh ')
  await expect(firstPage(page)).toContainText('And “so” © the Ember Word editor')
  await page.keyboard.press('Control+z')
  await expect(firstPage(page)).toContainText('And “so” © teh Ember Word editor')
  await tab(page, 'File').click()
  await command(page, 'autocorrect-options').click()
  const dialog = page.locator('dialog.ember-form-dialog')
  await expect(dialog).toHaveAttribute('aria-label', 'AutoCorrect Options')
  await expect(dialog.locator('textarea[name="entries"]')).toHaveValue(/^adn and$/m)
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  expect(errors).toEqual([])
})

// Restrict Editing (WL10), in the group Protect of the Review tab: read only with a password; typing is
// refused until the protection is lifted with the same password, which the dialogs ask for in fields
// that do not show it.
test('Restrict Editing protects the Word page until its password lifts it', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const button = page.locator('.word-host [data-command="restrict-editing"]')
  const dialog = page.locator('dialog.ember-form-dialog')
  await tab(page, 'Review').click()
  await expect(page.locator('.word-host .ember-ribbon').getByRole('group', { name: 'Protect' })).toBeVisible()
  await button.click()
  await expect(dialog).toHaveAttribute('aria-label', 'Start Enforcing Protection')
  await expect(dialog.locator('input[name="password"]')).toHaveAttribute('type', 'password')
  await dialog.locator('select[name="restriction"]').selectOption('readOnly')
  await dialog.locator('input[name="password"]').fill('secret')
  await dialog.locator('input[name="confirmation"]').fill('secert')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(dialog.locator('.ember-dialog-error')).toHaveText('The passwords do not match.')
  await dialog.locator('input[name="confirmation"]').fill('secret')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(dialog).toBeHidden()
  await expect(button).toHaveAttribute('aria-pressed', 'true')
  await firstPage(page).getByText('Ember Word editor', { exact: true }).click()
  await page.keyboard.type('New')
  await expect(firstPage(page)).not.toContainText('New')
  await button.click()
  await expect(dialog).toHaveAttribute('aria-label', 'Stop Protection')
  await dialog.locator('input[name="password"]').fill('wrong')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(dialog.locator('.ember-dialog-error')).toHaveText('The password is incorrect.')
  await dialog.locator('input[name="password"]').fill('secret')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(dialog).toBeHidden()
  await expect(button).toHaveAttribute('aria-pressed', 'false')
  await firstPage(page).getByText('Ember Word editor', { exact: true }).click()
  await page.keyboard.type('New')
  await expect(firstPage(page)).toContainText('New')
  expect(errors).toEqual([])
})

// The template gallery (WL10), on the File tab: a template's styles give the sample the minutes' look,
// New from Template makes the page a letter; each is a step undo takes back.
test('a template\'s styles and New from Template, each a step undo takes back', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const title = () => firstPage(page).getByText('Ember Word editor', { exact: true })
  const font = async () => title().evaluate(element => getComputedStyle(element).fontFamily)
  expect(await font()).not.toContain('Arial')
  await tab(page, 'File').click()
  // The styles open as a gallery of the templates, each with the look of its headings.
  const gallery = page.locator('.word-host .ember-ribbon [data-menu="template-styles"]')
  const entries = page.locator('.word-host .ember-ribbon').getByRole('option')
  await gallery.click()
  expect(await entries.evaluateAll(all => all.map(entry => entry.getAttribute('aria-label'))))
    .toEqual(['Blank document', 'Letter', 'Report', 'Meeting minutes'])
  await entries.nth(3).click()
  await expect.poll(font).toContain('Arial')
  await gallery.click()
  await expect(entries.nth(3)).toHaveAttribute('aria-selected', 'true')
  await page.keyboard.press('Escape')
  await expect(entries).toHaveCount(0)
  await title().click()
  await page.keyboard.press('Control+z')
  await expect.poll(font).not.toContain('Arial')
  await page.locator('.word-host [data-command="new-from-template"]').click()
  const dialog = page.locator('dialog.ember-form-dialog')
  await expect(dialog).toHaveAttribute('aria-label', 'New from Template')
  await dialog.locator('select[name="template"]').selectOption('letter')
  await dialog.getByRole('button', { name: 'Create' }).click()
  await expect(dialog).toBeHidden()
  await expect(firstPage(page)).toContainText('[Subject]')
  await expect(sheets(page)).toHaveCount(1)
  await firstPage(page).getByText('[Subject]').click()
  await page.keyboard.press('Control+z')
  await expect(firstPage(page)).toContainText('Ember Word editor')
  expect(errors).toEqual([])
})

test('Ctrl+F finds a word over all pages', async ({ page }) => {
  await open(page)
  await page.keyboard.press('Control+f')
  const dialog = page.locator('dialog.ember-form-dialog')
  await expect(dialog).toHaveAttribute('aria-label', 'Find and Replace')
  await dialog.locator('input[name="find"]').fill('page')
  await dialog.locator('input[name="find"]').press('Enter')
  await expect(dialog.locator('.ember-dialog-error')).toHaveText(/^Match 1 \/ \d+$/)
})

// The Word page wears the demo's theme, light and dark: the ribbon, the ruler and the status bar in
// its colours, the pages on its desk, the sheets white with black ink (Word's colours are made for
// paper), and the flow view a sheet as well. The ribbon draws its icons, of the size the design gives
// them, the demo's own two on the File tab among them.
for (const scheme of ['light', 'dark']) {
  test(`the Word page wears the demo's ${scheme} theme`, async ({ page }) => {
    await page.emulateMedia({ colorScheme: scheme })
    await open(page)
    if ((await page.evaluate(() => document.documentElement.dataset.theme)) !== scheme) {
      await page.getByRole('button', { name: 'Light / Dark' }).click()
    }
    await expect(page.locator('html')).toHaveAttribute('data-theme', scheme)

    const look = () => page.evaluate(() => {
      const token = name => {
        const probe = document.createElement('div')
        probe.style.background = `var(${name})`
        document.body.append(probe)
        const value = getComputedStyle(probe).backgroundColor
        probe.remove()
        return value
      }
      const style = selector => getComputedStyle(document.querySelector(`.word-host ${selector}`))
      const surface = document.querySelector('.word-host .ember-document-editor__surface:not(.ember-page-measure)')
      return {
        desk: token('--desk'), panel: token('--panel'), canvas: token('--canvas'),
        pages: document.querySelector('.word-host .ember-pages') && style('.ember-pages').backgroundColor,
        paper: document.querySelector('.word-host .ember-page') && style('.ember-page').backgroundColor,
        ink: document.querySelector('.word-host .ember-page') && style('.ember-page').color,
        surface: getComputedStyle(surface).backgroundColor,
        surfaceInk: getComputedStyle(surface).color,
        ruler: style('.ember-ruler__page').backgroundColor,
        strip: style('.ember-ribbon').backgroundColor,
        ribbon: style('.ember-ribbon__panel').backgroundColor,
        ribbonInk: style('.ember-ribbon').color,
        status: style('.ember-document-editor__status').backgroundColor,
        icons: [...document.querySelectorAll('.word-host .ember-ribbon__groups svg')].map(icon => {
          const [box, drawing] = [icon.getBoundingClientRect(), icon.querySelector('path').getBBox()]
          return box.width > 11 && box.width === box.height && drawing.width > 0
        }),
      }
    })
    const brightness = color => color.match(/\d+/g).slice(0, 3).map(Number).reduce((sum, part) => sum + part, 0) / 3

    const pages = await look()
    expect(pages.pages).toBe(pages.desk)
    expect(brightness(pages.desk)).toBeLessThan(scheme === 'dark' ? 60 : 250)
    if (scheme === 'light') expect(brightness(pages.desk)).toBeGreaterThan(190)
    expect(pages.paper).toBe('rgb(255, 255, 255)')
    expect(pages.ink).toBe('rgb(0, 0, 0)')
    expect(pages.ruler).toBe(pages.panel)
    expect(pages.strip).toBe(pages.canvas)
    expect(pages.ribbon).toBe(pages.panel)
    expect(Math.abs(brightness(pages.ribbonInk) - brightness(pages.ribbon))).toBeGreaterThan(150)
    expect(pages.status).toBe(pages.canvas)
    expect(pages.icons.length).toBeGreaterThan(20)
    expect(pages.icons.every(drawn => drawn)).toBe(true)
    await tab(page, 'File').click()
    const file = await look()
    // The templates' two and the arrow of their gallery, the demo's own two, Print and the options.
    expect(file.icons.length).toBe(7)
    expect(file.icons.every(drawn => drawn)).toBe(true)

    await status(page).locator('[data-command="view-flow"]').click()
    await expect(page.locator('.word-host .ember-page')).toHaveCount(0)
    const flow = await look()
    expect(flow.surface).toBe('rgb(255, 255, 255)')
    expect(flow.surfaceInk).toBe('rgb(0, 0, 0)')
  })
}

// WL8: the review on the Word page. Track Changes on, typing is inserted text on the page, with a
// change bar; the display for review hides it, the reviewing pane lists it beside the pages.
test('the Word page tracks changes and lists them in the reviewing pane', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const count = Number((await pageStatus(page).textContent()).match(/of (\d+)/)[1])
  // The sample brings two changes of its own (WL8): each has its bar already.
  const bars = page.locator('.word-host .ember-review-bar')
  await expect(bars.first()).toBeAttached()
  const before = await bars.count()
  await tab(page, 'Review').click()
  await command(page, 'track-changes').click()
  await expect(command(page, 'track-changes')).toHaveAttribute('aria-pressed', 'true')
  await page.keyboard.type('New: ')
  await expect(firstPage(page).locator('ins')).toHaveText('New: ')
  await expect.poll(() => bars.count()).toBe(before + 1)
  await choose(page, 'review-display', 'Original')
  await expect(firstPage(page)).not.toContainText('New:', { useInnerText: true })
  await choose(page, 'review-display', 'All Markup')
  await expect(firstPage(page)).toContainText('New: Ember Word editor', { useInnerText: true })
  await command(page, 'reviewing-pane').click()
  await expect(command(page, 'reviewing-pane')).toHaveAttribute('aria-pressed', 'true')
  const pane = page.locator('.word-host aside.ember-review-pane')
  await expect(pane).toBeVisible()
  const changes = pane.locator('.ember-review-pane__change')
  await expect(changes).toHaveCount(3)
  const typed = changes.filter({ hasText: 'New:' })
  await expect(typed.locator('.ember-review-pane__byline')).toHaveText(/^Demo, /)
  await typed.getByRole('button', { name: 'Reject' }).click()
  await expect(changes).toHaveCount(2)
  await expect(changes.filter({ hasText: 'New:' })).toHaveCount(0)
  await expect(firstPage(page)).toContainText('Ember Word editor')
  await expect(pageStatus(page)).toHaveText(`Page 1 of ${count}`)
  expect(errors).toEqual([])
})

// WL6 to WL9 in the sample: header and footer with "Page X of Y", the table of contents, a
// footnote, fields, a comment, two tracked changes, a floating picture, a text box, line numbers
// and automatic hyphenation.
test('the Word page shows the sample\'s header, footer, contents, notes, review and objects', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const count = Number((await pageStatus(page).textContent()).match(/of (\d+)/)[1])
  await expect(firstPage(page).locator('[data-ember-story="header"]')).toContainText('Ember Word editor · Sample document')
  await expect(firstPage(page).locator('[data-ember-story="footer"]')).toHaveText(`Page 1 of ${count}`)
  await expect(sheets(page).nth(count - 1).locator('[data-ember-story="footer"]')).toHaveText(`Page ${count} of ${count}`)
  const contents = firstPage(page).locator('.ember-toc-entry')
  expect(await contents.count()).toBeGreaterThanOrEqual(7)
  await expect(contents.filter({ hasText: 'Objects, line numbers and hyphenation' })).toHaveCount(1)
  await expect(host(page)).toContainText('The footnote stands at the bottom of the page of its reference')
  // A date field in the text shows today's date, as the one in a header would.
  await expect(sheets(page).filter({ hasText: 'a cross-reference;' })).toContainText(/today is [A-Z][a-z]+ \d{1,2}, \d{4}\./)
  await expect(sheets(page).locator('ins').filter({ hasText: 'this text is marked as inserted' })).toHaveCount(1)
  await expect(sheets(page).locator('del').filter({ hasText: 'this one as deleted' })).toHaveCount(1)
  const picture = sheets(page).locator('img[alt="Abstract landscape in warm evening colors"]')
  await expect(picture).toBeVisible()
  await expect.poll(() => picture.evaluate(image => image.complete && image.naturalWidth > 0)).toBe(true)
  await expect(sheets(page).locator('img[data-ember-float]')).toHaveCount(1)
  await expect(sheets(page).locator('.ember-text-box')).toContainText('A text box')
  expect(await sheets(page).locator('.ember-page-line-numbers').count()).toBeGreaterThanOrEqual(1)
  await expect(host(page).locator('.ember-pages[data-ember-hyphenate]').first()).toBeAttached()
  // The comment and the two changes in the reviewing pane: Word's balloons are not built (D-WL202).
  await tab(page, 'Review').click()
  await command(page, 'reviewing-pane').click()
  const pane = page.locator('.word-host aside.ember-review-pane')
  await expect(pane.locator('.ember-review-pane__thread')).toContainText('A comment: the reviewing pane shows it')
  await expect(pane.locator('.ember-review-pane__change')).toHaveCount(2)
  expect(errors).toEqual([])
})

// The contextual tabs (docs/RIBBON-PLAN.md, 6.2) over the sample: the table's tab comes with the caret and takes no
// tab away, the picture's with a click and is opened by a double click, the header's is selected on entering and
// left with Escape; and the ribbon's dialogs (10.7) change the document.
test('the sample\'s table, picture and header have their tabs, and the ribbon\'s dialogs change it', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const strip = page.locator('.word-host .ember-ribbon').getByRole('tab')
  const dialog = page.locator('dialog.ember-form-dialog[open]')
  await expect(strip).toHaveCount(8)
  await sheets(page).locator('td').first().click()
  await expect(strip.last()).toHaveText('Table')
  await expect(tab(page, 'Home')).toHaveAttribute('aria-selected', 'true')
  await tab(page, 'Table').click()
  // The handles' "select table" is in the group Table, in the menu Select (D-RB66).
  const selectMenu = page.locator('.word-host .ember-ribbon [data-menu="table-select-menu"]').first()
  await expect(selectMenu).toHaveAccessibleName('Select')
  await selectMenu.click()
  await expect(page.locator('.word-host .ember-ribbon [popover]:popover-open [data-command="table-select"]')).toHaveText(/Select table/)
  await page.keyboard.press('Escape')
  await command(page, 'table-properties').click()
  await expect(dialog).toHaveAttribute('aria-label', 'Table Properties')
  await dialog.locator('select[name="table-place"]').selectOption('center')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(dialog).toHaveCount(0)
  await command(page, 'table-properties').click()
  await expect(dialog.locator('select[name="table-place"]')).toHaveValue('center')
  await page.keyboard.press('Escape')
  await expect(dialog).toHaveCount(0)
  // The picture.
  const picture = sheets(page).locator('img[alt="Abstract landscape in warm evening colors"]')
  await picture.click()
  await expect(strip.last()).toHaveText('Picture')
  await expect(tab(page, 'Picture')).toHaveAttribute('aria-selected', 'false')
  await picture.dblclick()
  await expect(tab(page, 'Picture')).toHaveAttribute('aria-selected', 'true')
  // The handles' commands on the Picture tab (D-RB66): crop with the size, the turns in the menu Rotate of
  // Arrange, the reset with Picture.
  const groupOf = id => command(page, id).locator('xpath=ancestor::*[@data-group][1]')
  await expect(groupOf('image-crop')).toHaveAttribute('data-group', 'picture-size')
  await expect(groupOf('image-reset-size')).toHaveAttribute('data-group', 'picture-adjust')
  const rotate = page.locator('.word-host .ember-ribbon [data-menu="picture-rotate"]').first()
  await expect(rotate.locator('xpath=ancestor::*[@data-group][1]')).toHaveAttribute('data-group', 'picture-arrange')
  await rotate.click()
  const turns = page.locator('.word-host .ember-ribbon [popover]:popover-open [data-command]')
  await expect(turns).toHaveCount(2)
  expect(await turns.evaluateAll(entries => entries.map(entry => entry.dataset.command))).toEqual(['image-rotate-right', 'image-rotate-left'])
  await page.keyboard.press('Escape')
  await command(page, 'alt-text').click()
  await expect(dialog).toHaveAttribute('aria-label', 'Alt Text')
  await dialog.locator('textarea[name="picture-alt"]').fill('A landscape in the evening')
  await dialog.getByRole('button', { name: 'OK' }).click()
  await expect(sheets(page).locator('img[alt="A landscape in the evening"]')).toBeVisible()
  // The header, from Insert and back to it.
  await firstPage(page).click({ position: { x: 300, y: 160 } })
  await tab(page, 'Insert').click()
  await command(page, 'header').click()
  await expect(tab(page, 'Header & Footer')).toHaveAttribute('aria-selected', 'true')
  await page.keyboard.press('Escape')
  await expect(tab(page, 'Header & Footer')).toHaveCount(0)
  await expect(tab(page, 'Insert')).toHaveAttribute('aria-selected', 'true')
  // A link by its dialog, at the caret.
  await firstPage(page).click({ position: { x: 300, y: 160 } })
  await command(page, 'link').click()
  await expect(dialog).toHaveAttribute('aria-label', 'Insert Link')
  await dialog.locator('input[name="link-address"]').fill('www.example.org')
  await dialog.locator('input[name="link-text"]').fill('Example')
  await page.keyboard.press('Enter')
  await expect(dialog).toHaveCount(0)
  await expect(sheets(page).locator('a[href="https://www.example.org"]')).toHaveText('Example')
  expect(errors).toEqual([])
})

// The File tab is the demo's own (docs/RIBBON-PLAN.md, 6.5): it writes the document as a DOCX file, a download, and
// opens one from the disk. Nothing leaves the browser.
test('the File tab saves the document as DOCX and opens it again', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  const sent = []
  await open(page)
  page.on('request', request => { if (/^https?:/.test(request.url()) && request.method() !== 'GET') sent.push(request.url()) })
  await page.keyboard.type('Saved: ')
  await expect(firstPage(page)).toContainText('Saved: Ember Word editor')
  await tab(page, 'File').click()
  const [download] = await Promise.all([page.waitForEvent('download'), command(page, 'save-docx').click()])
  expect(download.suggestedFilename()).toBe('Ember-Document.docx')
  const file = test.info().outputPath('Ember-Document.docx')
  await download.saveAs(file)
  await page.locator('.word-host .ember-page').first().click({ position: { x: 300, y: 160 } })
  // In lower case: the caret may stand in a word, where autocorrect (WL10) would take a second capital back.
  await page.keyboard.type('afterwards ')
  await expect(host(page)).toContainText('afterwards ')
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), command(page, 'open-docx').click()])
  await chooser.setFiles(file)
  await expect(host(page)).not.toContainText('afterwards ')
  await expect(firstPage(page)).toContainText('Saved: Ember Word editor')
  await expect(sheets(page).locator('img[alt="Abstract landscape in warm evening colors"]')).toBeVisible()
  await expect(tab(page, 'Home')).toHaveAttribute('aria-selected', 'true')
  expect(sent).toEqual([])
  expect(errors).toEqual([])
})

// The example add-in (`ember-browser-addin`): its parts stand in the document as components, an author inserts, sets,
// copies and deletes them.
test('an add-in: a notice is inserted, set, copied and deleted', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await open(page)
  const notices = sheets(page).locator('.demo-notice')
  await expect(notices).toHaveCount(0)
  await page.locator('.word-host .ember-document-editor__surface').first().press('Control+Home')
  await tab(page, 'Insert').click()
  await choose(page, 'part-insert', 'Notice')

  // A notice without words asks for them: its settings stand in the inspector beside the pages, and show at once.
  const inspector = page.locator('.word-host .ember-inspector')
  await expect(inspector.locator('.ember-inspector__subject')).toContainText('Notice')
  await expect(page.locator('dialog.ember-part-dialog')).toHaveCount(0)
  await inspector.getByLabel('Title').fill('Deadline')
  await inspector.getByLabel('Kind').selectOption('warning')
  await inspector.getByLabel('Text').fill('By Friday.')
  await inspector.getByLabel('Text').press('Tab')
  await expect(notices).toHaveCount(1)
  await expect(notices).toContainText('Warning')
  await expect(notices).toContainText('By Friday.')

  // The selected part has its tab and its bar, which leads to the settings with the part's values.
  await page.locator('.ember-part-bar [data-part-action="settings"]').click()
  await expect(inspector.getByLabel('Title')).toBeFocused()
  await expect(inspector.getByLabel('Title')).toHaveValue('Deadline')
  await inspector.getByLabel('Title').fill('New deadline')
  await inspector.getByLabel('Title').press('Enter')
  await expect(notices).toContainText('New deadline')

  // A pane with ready notices puts one in beside it.
  await command(page, 'pane-demo-ready').click()
  await page.locator('.ember-part-pane').getByRole('button', { name: 'Note: Draft' }).click()
  await expect(notices).toHaveCount(2)
  await page.locator('.ember-part-pane [data-pane="close"]').click()

  // Copied and pasted with the keys, then deleted.
  await page.keyboard.press('ControlOrMeta+c')
  await page.keyboard.press('ArrowRight')
  await page.keyboard.press('ControlOrMeta+v')
  await expect(notices).toHaveCount(3)
  await page.evaluate(() => [...document.querySelectorAll('.word-host .ember-document-editor__surface:not(.ember-page-measure) [data-ember-part]')][0].scrollIntoView({ block: 'center' }))
  await sheets(page).locator('[data-ember-part="demo.notice"]').first().click()
  await page.keyboard.press('Delete')
  await expect(notices).toHaveCount(2)
  expect(errors).toEqual([])
})
