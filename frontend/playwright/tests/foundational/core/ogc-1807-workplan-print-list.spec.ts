import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import {
  AMYLASE_TEST,
  API,
  RBC_TEST,
  SERUM,
  WHOLE_BLOOD,
  orderTests,
} from "../../../helpers/results-nce-ui";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1807: manual benches printed their workplan from the legacy pages
 * because Batch Workplan could not print without a reagent lot. Pending Tests
 * now prints a list of the chosen tests, or of every filtered test, with no
 * batch: rows can be taken off before printing, the total counts what goes on
 * the paper, and the page address can preset the list's filters.
 */

const PENDING = `${API}/rest/batch-workplans/pending-tests/page`;

async function pendingRow(page: Page, accession: string) {
  const response = await page.request.get(
    `${PENDING}?page=1&pageSize=20&search=${encodeURIComponent(accession)}`,
  );
  expect(response.status()).toBe(200);
  const body = await response.json();
  expect(body.total, `pending rows for ${accession}`).toBe(1);
  return body.items[0] as {
    analysisId: string;
    testSectionId: string;
    orderDateForDisplay: string;
  };
}

async function openWorkplan(page: Page, address: string) {
  await page.goto(address, { waitUntil: "domcontentloaded" });
  await expect(
    page.getByRole("main").getByRole("heading", { name: "Batch Workplan" }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

async function searchFor(page: Page, accession: string) {
  const searched = page.waitForResponse(
    (response) =>
      response.url().includes("/pending-tests/page") &&
      response.url().includes(`search=${accession}`),
  );
  await page
    .getByRole("main")
    .getByLabel("Search", { exact: true })
    .fill(accession);
  await searched;
}

async function countPrints(page: Page) {
  await page.evaluate(() => {
    const counted = window as unknown as { printed: number };
    counted.printed = 0;
    window.print = () => {
      counted.printed += 1;
    };
  });
}

test.describe("OGC-1807 workplan print list", () => {
  test("a list of chosen or filtered tests prints with no batch", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const chemistry = await orderTests(page, SERUM, [AMYLASE_TEST]);
    const hematology = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    const chemistryRow = await pendingRow(page, chemistry);
    const hematologyRow = await pendingRow(page, hematology);

    await test.step("API: the chosen tests filter keeps only those tests", async () => {
      const response = await page.request.get(
        `${PENDING}?page=1&pageSize=100&analysisId=${chemistryRow.analysisId}&testSectionId=${hematologyRow.testSectionId}`,
      );
      expect(response.status()).toBe(200);
      const body = await response.json();
      expect(
        body.items.map((item: { analysisId: string }) => item.analysisId),
      ).toEqual(
        hematologyRow.testSectionId === chemistryRow.testSectionId
          ? [chemistryRow.analysisId]
          : [],
      );
      const tooMany = Array.from(
        { length: 101 },
        (_, i) => `analysisId=${i + 1}`,
      );
      expect(
        (
          await page.request.get(
            `${PENDING}?page=1&pageSize=20&${tooMany.join("&")}`,
          )
        ).status(),
        "more than 100 chosen tests at once is refused",
      ).toBe(400);
      expect(
        (await page.request.get(`${PENDING}?analysisId=abc`)).status(),
        "a chosen test that is not an id is refused",
      ).toBe(400);
    });

    await test.step("UI: the address presets the lab unit filter", async () => {
      await openWorkplan(
        page,
        `/Workplan?testSectionId=${chemistryRow.testSectionId}`,
      );
      await searchFor(page, chemistry);
      await expect(
        page.getByRole("main").getByLabel(`Select ${chemistry}`),
      ).toBeAttached({ timeout: LONG_TIMEOUT });
      if (hematologyRow.testSectionId !== chemistryRow.testSectionId) {
        await searchFor(page, hematology);
        await expect(page.getByText("No pending tests found")).toBeVisible();
      }
    });

    await test.step("UI: the selected test prints; a removed row leaves the paper", async () => {
      await openWorkplan(page, "/Workplan");
      await searchFor(page, chemistry);
      const checkbox = page.getByRole("main").getByLabel(`Select ${chemistry}`);
      await expect(checkbox).toBeAttached({ timeout: LONG_TIMEOUT });
      await page
        .getByRole("main")
        .locator(`label[for="${await checkbox.getAttribute("id")}"]`)
        .click();
      await page
        .getByRole("main")
        .getByRole("button", { name: "Print list (1 selected)" })
        .click();
      await expect(page).toHaveURL(/\/Workplan\/print/);
      const row = page.getByTestId(
        `workplan-print-row-${chemistryRow.analysisId}`,
      );
      await expect(row).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(page.getByTestId("workplan-print-total")).toHaveText(
        "Total Tests = 1",
      );
      await expect(page.getByTestId("workplan-print-legend")).toContainText(
        "Sample or order is nonconforming",
      );

      await row.locator("label").first().click();
      await expect(row).toHaveClass(/workplan-print__removed/);
      await expect(page.getByTestId("workplan-print-total")).toHaveText(
        "Total Tests = 0",
      );
      const print = page.getByRole("button", { name: "Print workplan" });
      await expect(print).toBeDisabled();

      await row.locator("label").first().click();
      await countPrints(page);
      await print.click();
      expect(
        await page.evaluate(
          () => (window as unknown as { printed: number }).printed,
        ),
      ).toBe(1);
    });

    await test.step("UI: with nothing selected, every filtered test prints", async () => {
      await openWorkplan(page, "/Workplan");
      await searchFor(page, hematology);
      await page
        .getByRole("main")
        .getByRole("button", { name: "Print list (1)" })
        .click();
      await expect(page).toHaveURL(
        new RegExp(`/Workplan/print\\?search=${hematology}`),
      );
      await expect(
        page.getByTestId(`workplan-print-row-${hematologyRow.analysisId}`),
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(page.getByTestId("workplan-print-total")).toHaveText(
        "Total Tests = 1",
      );

      await page.getByRole("button", { name: "Back to Workplan" }).click();
      await expect(page).toHaveURL(
        new RegExp(`/Workplan\\?search=${hematology}`),
      );
    });

    await test.step("UI: Back returns to the same list, order date and sort included", async () => {
      await openWorkplan(page, "/Workplan");
      await searchFor(page, hematology);
      const fromField = page.getByRole("main").getByLabel("Order date from");
      const dated = page.waitForResponse(
        (response) =>
          response.url().includes("/pending-tests/page") &&
          response.url().includes("fromDate="),
      );
      await fromField.fill(hematologyRow.orderDateForDisplay);
      await dated;
      const sorted = page.waitForResponse(
        (response) =>
          response.url().includes("/pending-tests/page") &&
          response.url().includes("sort=testName"),
      );
      await page
        .getByRole("main")
        .getByRole("columnheader", { name: "Test" })
        .getByRole("button")
        .click();
      await sorted;

      await page
        .getByRole("main")
        .getByRole("button", { name: "Print list (1)" })
        .click();
      await expect(page).toHaveURL(/\/Workplan\/print\?.*fromDate=.*sort=/);
      await expect(
        page.getByTestId(`workplan-print-row-${hematologyRow.analysisId}`),
      ).toBeVisible({ timeout: LONG_TIMEOUT });

      const reloaded = page.waitForResponse(
        (response) =>
          response.url().includes("/pending-tests/page") &&
          response.url().includes("fromDate=") &&
          response.url().includes("sort=testName&direction=ASC"),
      );
      await page.getByRole("button", { name: "Back to Workplan" }).click();
      await reloaded;
      await expect(
        page.getByRole("main").getByLabel("Order date from"),
      ).toHaveValue(hematologyRow.orderDateForDisplay);
      await expect(
        page.getByRole("main").getByLabel(`Select ${hematology}`),
      ).toBeAttached({ timeout: LONG_TIMEOUT });
    });
  });
});
