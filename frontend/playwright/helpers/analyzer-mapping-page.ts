import { expect, type Page } from "@playwright/test";

/** Saves the mapping edits on the analyzer's mapping page or inside Verify. */
export async function saveMapping(page: Page) {
  await page.getByRole("button", { name: "Save mapping" }).click();
  await page.getByRole("button", { name: "Save changes" }).click();
  await expect(page.getByText("Mappings saved")).toBeVisible();
}

/** Confirms the saved local mapping decisions. */
export async function confirmMapping(page: Page) {
  const confirm = page.getByRole("button", {
    name: "Confirm mapping",
  });
  await expect(confirm).toBeEnabled();
  await confirm.click();
  await expect(page.getByText("Mappings confirmed")).toBeVisible();
}

/** Applies the confirmed mapping to the analyzer, which retries what it holds. */
export async function applyMappings(page: Page) {
  await page
    .getByRole("button", { name: "Apply and retry held results" })
    .click();
  await expect(
    page.getByText(
      "Current mappings applied to this analyzer. Eligible held results were retried.",
    ),
  ).toBeVisible();
}

/**
 * One analyzer code's row on the mapping page. The page opens on the codes
 * that need mapping, so the row is looked for among all of them.
 */
export async function mappingRow(page: Page, code: string) {
  await page.getByRole("tab", { name: /^All \(\d+\)$/ }).click();
  const row = page
    .getByTestId("analyzer-type-mapping-row")
    .filter({ has: page.getByText(code, { exact: true }) });
  await expect(row).toBeVisible();
  return row;
}

/** Marks one analyzer code "Do not receive" on the mapping page. */
export async function doNotReceive(page: Page, code: string) {
  await mappingRow(page, code);
  await page.locator(`label[for="exclude-test-${code}"]`).click();
  await expect(page.locator(`#exclude-test-${code}`)).toBeChecked();
}
