import type { Page } from "@playwright/test";
import { signIfAsked } from "./results-nce-ui";
import { expect } from "./test-base";
import { LONG_TIMEOUT, NAV_TIMEOUT, UI_TIMEOUT } from "./timeouts";

const API = "/api/OpenELIS-Global";

type WorklistRow = { analysisId: string; testName: string };

/**
 * Enters the order's one result on the Results page, or corrects it: a saved
 * result is opened for editing first. With e-signatures on, the save waits
 * for the signature, so it is signed when asked.
 */
export async function enterResult(
  page: Page,
  accession: string,
  value: string,
) {
  const rows = (
    (await (
      await page.request.get(
        `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
      )
    ).json()) as { testResult: WorklistRow[] }
  ).testResult;
  expect(rows).toHaveLength(1);
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const field = page.getByRole("textbox", {
    name: `Result for ${rows[0].testName}`,
    exact: true,
  });
  const edit = page
    .getByRole("main")
    .getByRole("button", { name: "Edit", exact: true });
  await expect(field.or(edit)).toBeVisible({ timeout: NAV_TIMEOUT });
  if (!(await field.isVisible())) {
    await edit.click();
  }
  await expect(field).toBeVisible({ timeout: UI_TIMEOUT });
  await field.fill(value);
  const saved = page.waitForResponse(
    (res) =>
      res
        .url()
        .includes(
          `/rest/results-entry/analysis/${rows[0].analysisId}/result`,
        ) && res.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("row")
    .filter({ has: field })
    .first()
    .getByRole("button", { name: "Save", exact: true })
    .click();
  await signIfAsked(page);
  expect((await saved).status()).toBeLessThan(300);
}
