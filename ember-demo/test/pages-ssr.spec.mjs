import { test, expect } from '@playwright/test'

test('Pages artifact contains the complete initial view before JavaScript runs', async ({ request }) => {
  const response = await request.get('./')
  expect(response.ok()).toBe(true)
  const html = await response.text()
  expect(html).toContain('data-rendering="ssr"')
  expect(html).toContain('class="demo-app"')
  expect(html).toContain('Room for good ideas.')
  expect(html).toContain('<html lang="en">')
  // The Word editor's page is in the navigation; it mounts in the browser only (D-WL123).
  expect(html).toContain('Word document')
  expect(html).toContain('data-ember-node=')
})

test.describe('without JavaScript', () => {
  test.use({ javaScriptEnabled: false })

  test('keeps the server-rendered article readable', async ({ page }) => {
    await page.goto('./')
    await expect(page.locator('#root')).toHaveAttribute('data-rendering', 'ssr')
    await expect(page.getByRole('heading', { name: 'Room for good ideas.' })).toBeVisible()
    await expect(page.locator('.editor-surface')).toContainText('Good writing needs a clear thought')
  })
})

test('hydrates the existing root and activates the editor afterwards', async ({ page }) => {
  await page.goto('./')
  await expect(page.locator('#root')).toHaveAttribute('data-rendering', 'hydrated')
  await expect(page.getByRole('textbox', { name: 'Edit document' })).toHaveAttribute(
    'contenteditable',
    'true'
  )
  // Scoped to the ribbon: the menu bar mounts the same action under the same data-command.
  await expect(page.locator('.ember-toolbar--ribbon [data-command="bold"]')).toBeEnabled()
})
