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
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1807: the legacy workplan pages are retired. Their addresses open Batch
 * Workplan (#3491) with the page's own filter as Pending Tests' preset, the
 * Workplan menu holds Batch Workplan alone, and the EQA badge the legacy rows
 * carried shows on Pending Tests and on the printed list.
 */

const LEGACY_ADDRESSES = [
  "/WorkPlanByTest?type=test",
  "/WorkPlanByPanel?type=panel",
  "/WorkPlanByTestSection?type=",
  "/WorkPlanByPriority?type=priority",
];

const PENDING = `${API}/rest/batch-workplans/pending-tests/page`;

type PendingRow = {
  analysisId: string;
  accessionNumber: string;
  eqaSample: boolean;
  eqaPriority: string | null;
};

async function pendingRow(page: Page, accession: string): Promise<PendingRow> {
  const response = await page.request.get(
    `${PENDING}?page=1&pageSize=20&search=${encodeURIComponent(accession)}`,
  );
  expect(response.status()).toBe(200);
  const body = await response.json();
  expect(body.total, `pending rows for ${accession}`).toBe(1);
  return body.items[0] as PendingRow;
}

/** Enrolls the laboratory in a new EQA scheme, as My EQA Programs does. */
async function enrollInScheme(page: Page, programName: string) {
  const enrolled = await page.evaluate(async (name) => {
    const res = await fetch("/api/OpenELIS-Global/rest/eqa/my-programs", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      },
      credentials: "include",
      body: JSON.stringify({ programName: name, provider: "PW" }),
    });
    return { status: res.status, body: await res.text() };
  }, programName);
  expect(enrolled.status, enrolled.body).toBe(201);
  return String(JSON.parse(enrolled.body).id);
}

async function expectBatchWorkplan(page: Page) {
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

test.describe("OGC-1807 legacy workplan pages retired", () => {
  for (const address of LEGACY_ADDRESSES) {
    test(`${address} opens Batch Workplan`, async ({ page }) => {
      await page.goto(address, { waitUntil: "domcontentloaded" });
      await expect(page).toHaveURL(/\/Workplan$/, { timeout: NAV_TIMEOUT });
      await expectBatchWorkplan(page);
    });
  }

  test("a bookmark with the page's filter lands on Pending Tests with that filter set", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const amylase = await orderTests(page, SERUM, [AMYLASE_TEST]);
    const rbc = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);

    await page.goto(`/WorkPlanByTest?testId=${AMYLASE_TEST}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page).toHaveURL(
      new RegExp(`/Workplan\\?testId=${AMYLASE_TEST}$`),
      { timeout: NAV_TIMEOUT },
    );
    await expectBatchWorkplan(page);
    await searchFor(page, amylase);
    await expect(
      page.getByRole("main").getByLabel(`Select ${amylase}`),
    ).toBeAttached({ timeout: LONG_TIMEOUT });
    await searchFor(page, rbc);
    await expect(page.getByText("No pending tests found")).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
  });

  test("the Workplan menu holds Batch Workplan alone", async ({ page }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const response = await page.request.get(`${API}/rest/menu`);
    expect(response.status()).toBe(200);
    type Node = {
      menu: { elementId: string; isActive: boolean };
      childMenus: Node[];
    };
    const find = (nodes: Node[], id: string): Node | undefined =>
      nodes
        .map((node) =>
          node.menu.elementId === id ? node : find(node.childMenus, id),
        )
        .find(Boolean);
    const workplan = find((await response.json()) as Node[], "menu_workplan");
    expect(workplan, "the Workplan menu").toBeTruthy();
    expect(
      workplan!.childMenus
        .filter((child) => child.menu.isActive)
        .map((child) => child.menu.elementId),
    ).toEqual(["menu_workplan_batch"]);

    await page.locator("#menu_workplan").click();
    await expect(page.locator("#menu_workplan_batch_nav")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    await expect(page.locator("#menu_workplan_test_nav")).toHaveCount(0);
    await page.locator("#menu_workplan_batch_nav").click();
    await expect(page).toHaveURL(/\/Workplan$/, { timeout: NAV_TIMEOUT });
    await expectBatchWorkplan(page);
  });

  test("an EQA order carries its badge on Pending Tests and on the printed list", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const enrollmentId = await enrollInScheme(
      page,
      `PW1807 scheme ${Date.now()}`,
    );
    const eqa = await createSampleOrder(page, {
      labNo: "",
      receivedDate: "",
      receivedTime: "",
      sampleTypeId: SERUM,
      testIds: AMYLASE_TEST,
      eqaPriority: "URGENT",
      eqaProgramId: enrollmentId,
    });
    expect(eqa, "the EQA order's lab number").not.toBe("");
    const plain = await orderTests(page, SERUM, [AMYLASE_TEST]);
    const eqaRow = await pendingRow(page, eqa);
    expect(eqaRow.eqaSample).toBe(true);
    expect(eqaRow.eqaPriority).toBe("URGENT");
    expect((await pendingRow(page, plain)).eqaSample).toBe(false);

    await page.goto("/Workplan", { waitUntil: "domcontentloaded" });
    await expectBatchWorkplan(page);
    const main = page.getByRole("main");

    const rowOf = (accession: string) =>
      main
        .getByRole("row")
        .filter({ has: page.getByLabel(`Select ${accession}`) });

    await searchFor(page, plain);
    await expect(rowOf(plain)).toContainText(plain, { timeout: LONG_TIMEOUT });
    await expect(rowOf(plain).getByText("EQA", { exact: true })).toHaveCount(0);

    await searchFor(page, eqa);
    await expect(rowOf(eqa)).toContainText(eqa, { timeout: LONG_TIMEOUT });
    await expect(rowOf(eqa).getByText("EQA", { exact: true })).toBeVisible();
    const eqaBox = main.getByLabel(`Select ${eqa}`);

    await main
      .locator(`label[for="${await eqaBox.getAttribute("id")}"]`)
      .click();
    await main.getByRole("button", { name: "Print list (1 selected)" }).click();
    await expect(page).toHaveURL(/\/Workplan\/print/, {
      timeout: NAV_TIMEOUT,
    });
    const printed = page.getByTestId(`workplan-print-row-${eqaRow.analysisId}`);
    await expect(printed).toContainText(eqa, { timeout: LONG_TIMEOUT });
    await expect(printed.getByText("EQA", { exact: true })).toBeVisible();
  });
});
