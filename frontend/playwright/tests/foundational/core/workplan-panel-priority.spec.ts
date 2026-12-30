import { readFile } from "node:fs/promises";
import { test, expect, Page } from "../../../helpers/test-base";
import {
  AMYLASE_TEST,
  RBC_TEST,
  SERUM,
  WHOLE_BLOOD,
  getJson,
  openServerPageHolding,
  orderTests,
} from "../../../helpers/results-nce-ui";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";
import { chooseCarbonOption } from "../../../helpers/carbon-select";

/**
 * A work plan lists the tests still to be run for the panel or the order
 * priority chosen, and offers Print Workplan once it has rows; printing
 * produces the plan as a PDF. Each case orders its own accessions and looks
 * for them by lab number.
 */

const planned = (page: Page, accession: string) =>
  page
    .getByRole("main")
    .locator('[data-cy="workplanResultsTable"]')
    .getByRole("row")
    .filter({ hasText: accession });

/**
 * A panel is searched for by name in the plan's Panel Type picker; a priority,
 * a fixed list, is chosen from the plan's plain select, found by id. Choosing
 * an entry loads that plan; the page holding `accession` is then opened.
 */
async function choosePlan(
  page: Page,
  query: string,
  plan: { value: string; panelName?: string },
  accession: string,
) {
  const loaded = page.waitForResponse(
    (response) =>
      response.request().method() === "GET" &&
      response.url().includes(`/rest/${query}=${plan.value}`) &&
      !response.url().includes("&page="),
    { timeout: LONG_TIMEOUT },
  );
  const main = page.getByRole("main");
  if (plan.panelName) {
    await chooseCarbonOption(
      main.getByRole("combobox", { name: "Panel Type" }),
      plan.panelName,
    );
  } else {
    await main.locator("#select-1").selectOption(plan.value);
  }
  await openServerPageHolding(page, await loaded, accession);
}

async function openPlan(page: Page, path: string, title: string) {
  await page.goto(path, { waitUntil: "domcontentloaded" });
  await expect(
    page.getByRole("main").getByRole("heading", { name: title }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

/** The list shows Print Workplan above and below its rows. */
async function expectPrintOffered(page: Page) {
  const print = page
    .getByRole("main")
    .getByRole("button", { name: "Print Workplan" });
  await expect(print).toHaveCount(2);
  await expect(print.first()).toBeVisible();
  await expect(print.last()).toBeVisible();
}

/**
 * Print Workplan renders the plan as a PDF. The headless browser saves the PDF
 * as a download instead of displaying it in the new tab.
 */
async function expectPrintDownloadsPdf(page: Page) {
  const received = page.waitForEvent("download", { timeout: LONG_TIMEOUT });
  await page
    .getByRole("main")
    .getByRole("button", { name: "Print Workplan" })
    .first()
    .click();
  const file = await received;
  expect(await file.failure()).toBeNull();
  const pdf = await readFile(await file.path());
  expect(pdf.subarray(0, 5).toString()).toBe("%PDF-");
}

async function panelOf(page: Page, testId: string) {
  const { memberships } = await getJson<{
    memberships: { panelId: string; panelName: string }[];
  }>(page, `/rest/test-catalog/tests/${testId}/panels`);
  expect(memberships.length, `test ${testId} is in a panel`).toBeGreaterThan(0);
  return memberships[0];
}

// Superseded by Batch Workplan at /Workplan (#3491); covered by component tests on Workplan.jsx.
test.describe.skip("Workplan by panel and by priority (legacy UI)", () => {
  test("choosing a panel lists that panel's pending tests and offers printing", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const hematologyPanel = await panelOf(page, RBC_TEST);
    const otherPanel = await panelOf(page, AMYLASE_TEST);
    expect(otherPanel.panelId).not.toBe(hematologyPanel.panelId);
    const inPanel = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    const outOfPanel = await orderTests(page, SERUM, [AMYLASE_TEST]);
    const query = "WorkPlanByPanel?panel_id";

    await test.step(`${hematologyPanel.panelName} lists the RBC order only`, async () => {
      await openPlan(page, "/WorkplanByPanel", "Workplan By Panel");
      await choosePlan(
        page,
        query,
        {
          value: hematologyPanel.panelId,
          panelName: hematologyPanel.panelName,
        },
        inPanel,
      );
      await expect(planned(page, inPanel)).toContainText(
        "Red Blood Cells Count (RBC)",
        { timeout: UI_TIMEOUT },
      );
      await expect(planned(page, outOfPanel)).toHaveCount(0);
      await expectPrintOffered(page);
      await expectPrintDownloadsPdf(page);
    });

    await test.step(`${otherPanel.panelName} lists the Amylase order only`, async () => {
      await choosePlan(
        page,
        query,
        { value: otherPanel.panelId, panelName: otherPanel.panelName },
        outOfPanel,
      );
      await expect(planned(page, outOfPanel)).toContainText("Amylase", {
        timeout: UI_TIMEOUT,
      });
      await expect(planned(page, inPanel)).toHaveCount(0);
    });
  });

  test("choosing a priority lists the orders of that priority and offers printing", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const statOrder = await orderTests(page, WHOLE_BLOOD, [RBC_TEST], "stat");
    const routineOrder = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    const query = "WorkPlanByPriority?priority";

    await test.step("STAT lists the STAT order only", async () => {
      await openPlan(page, "/WorkplanByPriority", "Workplan By Priority");
      await expect(
        page
          .getByRole("main")
          .locator("#select-1")
          .locator('option[value="STAT"]'),
      ).toBeAttached({ timeout: NAV_TIMEOUT });
      await choosePlan(page, query, { value: "STAT" }, statOrder);
      await expect(planned(page, statOrder)).toContainText(
        "Red Blood Cells Count (RBC)",
        { timeout: UI_TIMEOUT },
      );
      await expect(planned(page, routineOrder)).toHaveCount(0);
      await expectPrintOffered(page);
    });

    await test.step("Routine lists the routine order only", async () => {
      await choosePlan(page, query, { value: "ROUTINE" }, routineOrder);
      await expect(planned(page, routineOrder)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await expect(planned(page, statOrder)).toHaveCount(0);
    });
  });
});
