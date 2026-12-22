import { test, expect } from '@playwright/test'
import { readFile } from 'node:fs/promises'

const surface = page => page.getByRole('textbox', { name: 'Edit document' })
// Scoped to the ribbon: the menu bar and the floating selection toolbar mount the same actions
// under the same data-command, and a bare locator would be ambiguous between all three.
const action = (page, id) => page.locator(`.ember-toolbar--ribbon [data-command="${id}"]`)

async function selectText(page, content) {
  await surface(page).evaluate((host, content) => {
    const walker = document.createTreeWalker(host, NodeFilter.SHOW_TEXT)
    let node
    while ((node = walker.nextNode())) {
      const index = node.textContent.indexOf(content)
      if (index < 0) continue
      host.focus()
      const range = document.createRange()
      range.setStart(node, index)
      range.setEnd(node, index + content.length)
      const selection = window.getSelection()
      selection.removeAllRanges()
      selection.addRange(range)
      document.dispatchEvent(new Event('selectionchange'))
      return
    }
    throw new Error(`Visible text not found: ${content}`)
  }, content)
}

test('all examples render and navigation preserves edits and undo', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.goto('./#blank')
  await surface(page).click()
  await page.keyboard.type('My new idea')
  await expect(surface(page)).toContainText('My new idea')
  await page.getByRole('link', { name: 'Notes & lists' }).click()
  await expect(surface(page).locator('ul ul')).toBeVisible()
  await page.getByRole('link', { name: 'Code & media' }).click()
  await expect(surface(page).locator('pre')).toContainText('println')
  await expect(surface(page).locator('img')).toHaveJSProperty('naturalWidth', 1000)
  await page.getByRole('link', { name: 'Empty document' }).click()
  await expect(surface(page)).toContainText('My new idea')
  await action(page, 'undo').click()
  await expect(surface(page)).not.toContainText('My new idea')
  await action(page, 'redo').click()
  await expect(surface(page)).toContainText('My new idea')
  expect(errors).toEqual([])
})

test('code block dialog chooses, changes and removes the language', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.goto('./#blank')
  await surface(page).click()
  await page.keyboard.type('val answer = 42')

  await action(page, 'code-block').click()
  let dialog = page.getByRole('dialog', { name: 'Insert code block' })
  await dialog.getByLabel('Language').selectOption('scala')
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(dialog).toBeHidden()
  await expect(surface(page).locator('pre')).toHaveClass('language-scala')
  await page.waitForFunction(() => {
    const keywords = CSS.highlights.get('ember-tok-keyword')
    return !!keywords && [...keywords].some(range => range.toString() === 'val')
  })

  await action(page, 'code-block').click()
  dialog = page.getByRole('dialog', { name: 'Edit code block' })
  await expect(dialog.getByLabel('Language')).toHaveValue('scala')
  await dialog.getByLabel('Language').selectOption('javascript')
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(dialog).toBeHidden()
  await expect(surface(page).locator('pre')).toHaveClass('language-javascript')

  await action(page, 'code-block').click()
  dialog = page.getByRole('dialog', { name: 'Edit code block' })
  await dialog.getByRole('button', { name: 'Remove code block' }).click()
  await expect(dialog).toBeHidden()
  await expect(surface(page).locator('pre')).toHaveCount(0)
  await expect(surface(page)).toContainText('val answer = 42')
  expect(errors).toEqual([])
})

test('tables insert, navigate with Tab, change shape and export as GFM', async ({ page }) => {
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  await page.goto('./#notes')
  await expect(surface(page).locator('table th')).toHaveCount(3)

  await page.goto('./#blank')
  await surface(page).click()
  await page.keyboard.type('Plan')
  await action(page, 'table').click()
  await expect(surface(page).locator('table tr')).toHaveCount(3)
  await page.keyboard.type('Task')
  await page.keyboard.press('Tab')
  await page.keyboard.type('Who')

  await action(page, 'row-below').click()
  await expect(surface(page).locator('table tr')).toHaveCount(4)
  await action(page, 'delete-column').click()
  await expect(surface(page).locator('table tr').first().locator('th')).toHaveCount(2)

  await page.getByRole('button', { name: 'Source view' }).click()
  await expect(page.locator('.inspector-code')).toContainText('| Task |')
  await expect(page.locator('.inspector-code')).toContainText('| --- | --- |')

  await action(page, 'delete-table').click()
  await expect(surface(page).locator('table')).toHaveCount(0)
  await expect(surface(page)).toContainText('Plan')
  expect(errors).toEqual([])
})

test('link dialog validates the URL, preserves selection and restores focus', async ({ page }) => {
  await page.goto('./')
  await selectText(page, 'Good writing')
  await action(page, 'link').click()
  const dialog = page.getByRole('dialog', { name: 'Edit link' })
  await dialog.getByLabel('Address', { exact: true }).fill('javascript:alert(1)')
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(dialog).toBeVisible()
  await expect(dialog.getByRole('alert')).not.toBeEmpty()
  await dialog.getByLabel('Address', { exact: true }).fill('https://example.com/editor')
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(dialog).toBeHidden()
  await expect(surface(page).getByRole('link', { name: 'Good writing', exact: true })).toHaveAttribute('href', 'https://example.com/editor')
  await expect(surface(page)).toBeFocused()
  await action(page, 'undo').click()
  await expect(surface(page).getByRole('link', { name: 'Good writing', exact: true })).toHaveCount(0)
})

test('image dialog inserts a sized image and undo removes the whole insertion', async ({ page }) => {
  await page.goto('./#blank')
  await surface(page).click()
  await action(page, 'image').click()
  const dialog = page.getByRole('dialog', { name: 'Insert image' })
  await dialog.getByLabel('Image description').fill('Evening light on the mountain')
  await dialog.getByLabel('Width').fill('320')
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(surface(page).getByRole('img', { name: 'Evening light on the mountain' })).toHaveAttribute('width', '320')
  await action(page, 'undo').click()
  await expect(surface(page).locator('img')).toHaveCount(0)
  await action(page, 'redo').click()
  await expect(surface(page).locator('img')).toHaveAttribute('width', '320')
  await page.getByRole('button', { name: 'Source view' }).click()
  await page.getByRole('button', { name: 'Download Markdown' }).click()
  await expect(page.locator('.demo-notice')).not.toBeEmpty()
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download JSON' }).click()
  const file = await download
  expect(file.suggestedFilename()).toBe('ember-blank.json')
  expect(await readFile(await file.path(), 'utf8')).toContain('Evening light on the mountain')
})

test('formatting, read mode, source and Markdown export agree', async ({ page }) => {
  await page.goto('./')
  await selectText(page, 'Good writing')
  await action(page, 'bold').click()
  await expect(surface(page).locator('strong').filter({ hasText: 'Good writing' })).toBeVisible()
  await page.getByRole('button', { name: 'Source view' }).click()
  await expect(page.locator('.inspector-code')).toContainText('**Good writing**')
  await page.getByRole('button', { name: 'Reading mode', exact: true }).click()
  await expect(surface(page)).toHaveAttribute('contenteditable', 'false')
  await expect(action(page, 'bold')).toBeDisabled()
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download Markdown' }).click()
  const file = await download
  expect(await readFile(await file.path(), 'utf8')).toContain('**Good writing**')
  await page.getByRole('button', { name: 'Edit', exact: true }).click()
  await expect(surface(page)).toHaveAttribute('contenteditable', 'true')
})

test('reset requires the concrete reset dialog and cancellation keeps the text', async ({ page }) => {
  await page.goto('./#blank')
  await surface(page).click()
  await page.keyboard.type('Keep this')
  await page.getByRole('button', { name: 'Reset example', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: 'Reset example?' })
  await dialog.getByRole('button', { name: 'Cancel' }).click()
  await expect(surface(page)).toContainText('Keep this')
  await page.getByRole('button', { name: 'Reset example', exact: true }).click()
  await dialog.getByRole('button', { name: 'Apply' }).click()
  await expect(surface(page)).not.toContainText('Keep this')
})

test('narrow screens retain navigation, toolbar access and theme control', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('./')
  await expect(surface(page)).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
  const theme = await page.locator('html').getAttribute('data-theme')
  await page.getByRole('button', { name: 'Light / Dark' }).click()
  await expect(page.locator('html')).toHaveAttribute('data-theme', theme === 'dark' ? 'light' : 'dark')
  await page.getByRole('link', { name: 'Empty document' }).click()
  await surface(page).click()
  // The ribbon collapses to one open section at a time below 640px; only "History" starts open.
  await expect(page.getByRole('button', { name: 'History' })).toHaveAttribute('aria-expanded', 'true')
  await expect(page.getByRole('button', { name: 'Insert' })).toHaveAttribute('aria-expanded', 'false')
  await page.getByRole('button', { name: 'Insert' }).click()
  await expect(page.getByRole('button', { name: 'History' })).toHaveAttribute('aria-expanded', 'false')
  await expect(page.getByRole('button', { name: 'Insert' })).toHaveAttribute('aria-expanded', 'true')
  await action(page, 'image').click()
  await expect(page.getByRole('dialog', { name: 'Insert image' })).toBeVisible()
  const bounds = await page.locator('.ui-window').boundingBox()
  expect(bounds.x).toBeGreaterThanOrEqual(0)
  expect(bounds.x + bounds.width).toBeLessThanOrEqual(390)
})
