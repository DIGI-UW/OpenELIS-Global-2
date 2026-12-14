import type { Locator, Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import {
  assignReagent,
  createBatch,
  retire,
  seedReagentAndControl,
  type Seed,
} from "../../../helpers/batch-workplan";
import {
  AMYLASE_TEST,
  SERUM,
  orderTests,
  signIfAsked,
} from "../../../helpers/results-nce-ui";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1735: Validation's QC section names the reagent lot of the run a result
 * came from, the lot the run holds when the validator opens the row. It said
 * "No reagent lot is recorded on this run." for every run, while the run view
 * of the same run showed the lot.
 */

async function openSection(section: Locator) {
  const header = section.locator(".unifiedRefSectionHeader");
  if ((await header.getAttribute("aria-expanded")) !== "true") {
    await header.click();
  }
  await expect(header).toHaveAttribute("aria-expanded", "true");
}

async function validationQcSection(page: Page, accession: string) {
  await page.goto("/validation?type=order", { waitUntil: "domcontentloaded" });
  const main = page.getByRole("main");
  await main.locator("#validationSearch").fill(accession);
  const loaded = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/AccessionValidation") &&
      response.request().method() === "GET",
  );
  await main.getByTestId("validation-load").click();
  await loaded;
  const row = main.getByRole("row").filter({ hasText: "Amylase" });
  await expect(row).toHaveCount(1, { timeout: LONG_TIMEOUT });
  await row.getByRole("button", { name: "Expand Row" }).click();
  const section = main.getByTestId("ref-section-qc");
  await openSection(section);
  return section;
}

test.describe("OGC-1735 Validation names the run's reagent lot", () => {
  let seed: Seed;

  test.beforeEach(async ({ page }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    seed = await seedReagentAndControl(page);
  });

  test.afterEach(async ({ page }) => {
    if (seed) {
      await retire(page, seed);
    }
  });

  test("a result from a batch run reads the lot the run holds", async ({
    page,
  }) => {
    test.setTimeout(360_000);
    const accession = await orderTests(page, SERUM, [AMYLASE_TEST]);
    const { batchId, tile } = await createBatch(
      page,
      seed,
      accession,
      `PW1735 batch ${seed.run}`,
    );
    await assignReagent(page, batchId, seed, 1);
    await tile.getByRole("button", { name: "Run QC" }).click();
    const form = tile.getByTestId(`batch-${batchId}-qc-form`);
    await form.getByLabel("Value").fill("80.4");
    await form.locator(`label[for="batch-${batchId}-qc-pass"]`).click();
    await form.getByRole("button", { name: "Save QC result" }).click();
    await expect(tile.getByTestId(`batch-${batchId}-qc-tag`)).toHaveText(
      "QC pass",
      { timeout: LONG_TIMEOUT },
    );
    await tile.getByRole("button", { name: "Generate workplan" }).click();
    const runLink = tile.getByTestId(`batch-${batchId}-run`);
    await expect(runLink).toBeVisible({ timeout: LONG_TIMEOUT });
    const runLabel = ((await runLink.textContent()) || "").replace("Open ", "");
    expect(runLabel).toMatch(/^RUN-\d+$/);
    const runPage = `/Results?run=${runLabel.replace("RUN-", "")}`;

    await test.step("The run's lot is changed from the batch's to the other lot", async () => {
      await page.goto(runPage);
      const runLot = page.getByTestId("run-setting-run.label.reagentLot");
      await expect(runLot).toHaveText(seed.lotNumbers[1], {
        timeout: LONG_TIMEOUT,
      });
      const picker = page.getByTestId("run-lot-picker");
      const option = picker
        .locator("option")
        .filter({ hasText: seed.lotNumbers[0] });
      await expect(option).toHaveCount(1, { timeout: LONG_TIMEOUT });
      await picker
        .getByLabel("Reagent lot for this run")
        .selectOption((await option.getAttribute("value")) || "");
      await picker.getByTestId("run-lot-save").click();
      await expect(runLot).toHaveText(seed.lotNumbers[0], {
        timeout: LONG_TIMEOUT,
      });
    });

    await test.step("The value is accepted from the run", async () => {
      const rows = page
        .getByTestId("run-rows")
        .locator('> tbody > tr[data-testid^="run-row-"]');
      await rows
        .first()
        .getByRole("button", { name: /expand row/i })
        .click();
      const entry = page.locator('[data-testid^="run-row-entry-"]');
      await entry.locator('input[id^="unifiedResultValue-"]').fill("81");
      await entry
        .getByRole("button", { name: /^accept$/i })
        .first()
        .click();
      await signIfAsked(page);
      await expect(rows).toHaveCount(0, { timeout: LONG_TIMEOUT });
    });

    await test.step("Validation's QC section names the run and its lot", async () => {
      const section = await validationQcSection(page, accession);
      await expect(section.getByTestId("run-qc-provenance-run")).toHaveText(
        runLabel,
      );
      await expect(section.getByTestId("run-qc-provenance-lot")).toHaveText(
        `Reagent lot ${seed.lotNumbers[0]}.`,
      );
      await expect(section).not.toContainText(
        "No reagent lot is recorded on this run.",
      );
    });
  });
});
