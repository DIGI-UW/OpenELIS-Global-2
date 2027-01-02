import { randomUUID } from "node:crypto";
import type { Locator, Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import {
  seedFieldQcOrder,
  seedFieldQcTest,
} from "../../../helpers/field-qc-orders";
import { shownLabNo } from "../../../helpers/lab-number";
import {
  NAV_TIMEOUT,
  TIMEOUT_SCALE,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * Report NCE sat under Back as the last button of an order step, and Save
 * Draft sat alone under the footer of Enter Order. Report NCE now follows the
 * step's content, above the footer, and opens its form there. Save Draft
 * sits in the footer row with Save.
 */

async function top(locator: Locator): Promise<number> {
  const box = await locator.boundingBox();
  expect(box, "the element is laid out").not.toBeNull();
  return box!.y;
}

async function bottom(locator: Locator): Promise<number> {
  const box = await locator.boundingBox();
  expect(box, "the element is laid out").not.toBeNull();
  return box!.y + box!.height;
}

async function openStep(page: Page, path: string): Promise<Locator> {
  await page.goto(path, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const report = page.getByRole("button", { name: /Report NCE/ });
  await expect(report).toBeVisible({ timeout: NAV_TIMEOUT });
  return report;
}

test("Report NCE sits above an order step's footer and opens its form there", async ({
  page,
}) => {
  test.setTimeout(240_000 * TIMEOUT_SCALE);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = randomUUID().slice(0, 6);
  const target = await seedFieldQcTest(page, run, `PWNCE Chlorine ${run}`, {
    blank: "0.5",
    duplicate: "10",
  });
  const labNo = await seedFieldQcOrder(page, run, target.id);
  const footer = page.locator(".save-navigation-buttons");

  await test.step("Sample Check: Report NCE comes before Back and Submit", async () => {
    const report = await openStep(
      page,
      `/order/environmental/qa?order=${encodeURIComponent(labNo)}`,
    );
    const back = footer.getByRole("button", { name: "Back", exact: true });
    const submit = footer.getByRole("button", { name: "Submit", exact: true });
    await expect(submit).toBeVisible({ timeout: UI_TIMEOUT });
    expect(await bottom(report)).toBeLessThan(await top(back));
    expect(await bottom(report)).toBeLessThan(await top(submit));
    await expect(
      footer.getByRole("button", { name: /Report NCE/ }),
    ).toHaveCount(0);

    await report.click();
    const form = page.locator(".inline-nce-form");
    await expect(form).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(form).toContainText(shownLabNo(labNo));
    expect(await top(form)).toBeGreaterThan(await top(report));
    expect(await bottom(form)).toBeLessThan(await top(footer));

    await report.click();
    await expect(form).toBeHidden({ timeout: UI_TIMEOUT });
  });

  await test.step("Enter Order: Save Draft joins Save in the footer row", async () => {
    const report = await openStep(
      page,
      `/order/environmental/enter?order=${encodeURIComponent(labNo)}`,
    );
    const draft = footer.getByRole("button", {
      name: "Save Draft",
      exact: true,
    });
    const save = footer.getByRole("button", { name: "Save", exact: true });
    await expect(draft).toBeVisible({ timeout: UI_TIMEOUT });
    expect(Math.abs((await top(draft)) - (await top(save)))).toBeLessThan(2);
    expect(await bottom(report)).toBeLessThan(await top(save));
  });
});
