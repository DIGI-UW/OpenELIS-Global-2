import { randomInt, randomUUID } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { csrfToken } from "../../../helpers/api-session";
import { API } from "../../../helpers/results-nce-ui";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1200 slice 11b (FR-I5, FR-I6): an administrator keeps a named QC layout
 * on Workplan Configuration, the test's default layout is chosen when its rows
 * are batched, the run is laid out by the layout instead of the placement
 * rules, and the samples past the layout's places go to a continuation batch
 * with its own run.
 */

const pickRow = async (page: Page, accession: string, testName: string) => {
  const box = page.getByLabel(
    new RegExp(`^Select ${accession} ${testName}.* for a batch$`),
  );
  await expect(box).toBeAttached({ timeout: LONG_TIMEOUT });
  await page.locator(`label[for="${await box.getAttribute("id")}"]`).click();
  await expect(box).toBeChecked();
};

const position = (page: Page, place: number) =>
  page.getByTestId(`run-position-${place}`);

test("a batch of a test with a QC layout is laid out by it, and the samples past its places continue in another batch", async ({
  page,
}) => {
  test.setTimeout(420_000);
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const run = randomUUID().slice(0, 8);
  const name = `Run layout ${run}`;
  const layoutName = `Layout ${run}`;
  const [target] = await seedNumericTests(
    page,
    run,
    [
      {
        name,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: "Serum" },
  );
  const batchIds: number[] = [];
  let layoutId: number | undefined;

  try {
    await test.step("An administrator adds a layout of five positions with two for samples", async () => {
      await page.goto("/MasterListsPage/WorkPlanConfigurationMenu", {
        waitUntil: "domcontentloaded",
      });
      await page
        .getByRole("button", { name: "Add QC layout" })
        .click({ timeout: LONG_TIMEOUT });
      const modal = page.locator("#qc-layout-modal");
      await modal.getByLabel(/^Name/).fill(layoutName);
      await modal
        .getByLabel(/^Lab unit/)
        .selectOption({ label: "Biochemistry" });
      await modal.getByLabel(/^Positions per run/).fill("5");
      const tests = modal.getByRole("combobox", { name: /Tests/ });
      await tests.click();
      await tests.fill(name);
      await page.getByRole("option", { name }).click({ timeout: LONG_TIMEOUT });
      await modal.getByRole("heading", { name: "QC positions" }).click();
      await modal
        .locator(`label[for="qc-layout-default-${target.id}"]`)
        .click();
      for (let i = 0; i < 3; i++) {
        await modal.getByRole("button", { name: "Add QC position" }).click();
      }
      await modal.locator("#qc-layout-slot-kind-1").selectOption("CONTROL");
      await modal.locator("#qc-layout-slot-level-1").selectOption("NORMAL");
      await modal.locator("#qc-layout-slot-position-2").fill("5");
      await modal.locator("#qc-layout-slot-kind-2").selectOption("CONTROL");
      await modal.locator("#qc-layout-slot-level-2").selectOption("HIGH");
      await expect(modal.getByTestId("qc-layout-sample-places")).toHaveText(
        "Positions for samples: 2",
      );
      const saved = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/qc-layouts") &&
          response.request().method() === "POST",
      );
      await modal.getByRole("button", { name: "Save" }).click();
      layoutId = (await (await saved).json()).id;
      await expect(page.getByTestId("qc-layouts-notice")).toContainText(
        `QC layout ${layoutName} saved.`,
        { timeout: LONG_TIMEOUT },
      );
      const row = page.getByTestId(`qc-layout-row-${layoutId}`);
      await expect(row).toContainText(`${name}Default`);
      await expect(row).toContainText("5 (2 for samples)");
      await expect(row).toContainText(
        "1 Blank, 2 Control Normal, 5 Control High",
      );
    });

    const orders = [];
    for (let i = 0; i < 3; i++) {
      orders.push(
        await createClinicalOrder(page, {
          testIds: [target.id],
          specimenName: "Serum",
        }),
      );
    }

    await test.step("Batching three rows of the test lays the first two out by the default layout", async () => {
      await page.goto(`/Results?accessionNumber=${orders[0].accession}`);
      await pickRow(page, orders[0].accession, name);
      const search = page.getByRole("searchbox");
      for (const order of orders.slice(1)) {
        await search.fill(order.accession);
        await search.press("Enter");
        await pickRow(page, order.accession, name);
      }
      await expect(page.getByLabel("QC layout")).toHaveValue(String(layoutId), {
        timeout: LONG_TIMEOUT,
      });
      await expect(
        page.getByText(
          "A batch laid out by this layout holds 2 samples; the rest go to a further batch.",
        ),
      ).toBeVisible();
      const batched = page.waitForResponse((response) =>
        response.url().endsWith("/rest/batch-workplans/batches/from-worklist"),
      );
      await page.getByTestId("batch-these").click();
      const created = await (await batched).json();
      batchIds.push(created.id, ...created.continuedIn.map((b) => b.id));
      expect(created.qcLayoutName).toBe(layoutName);
      expect(created.continuedIn).toHaveLength(1);
      expect(created.continuedIn[0].name).toBe(`${created.name} (2)`);
      await expect(
        page.getByText(
          `Batch ${created.name} created. Its QC layout holds fewer samples than you chose, so the rest went to ${created.name} (2).`,
        ),
      ).toBeVisible({ timeout: LONG_TIMEOUT });

      await expect(page.getByTestId("run-positions")).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 1)).toContainText("Blank");
      await expect(position(page, 2)).toContainText("Normal");
      await expect(position(page, 3)).toContainText(orders[0].accession);
      await expect(position(page, 4)).toContainText(orders[1].accession);
      await expect(position(page, 5)).toContainText("High");
      await expect(position(page, 6)).toHaveCount(0);
      await expect(page.getByTestId("run-positions")).not.toContainText(
        orders[2].accession,
      );
    });

    await test.step("The continuation batch keeps the layout and its own run", async () => {
      const continued = await page.request.get(
        `${API}/rest/batch-workplans/batches/${batchIds[1]}`,
      );
      expect(continued.ok()).toBeTruthy();
      const body = await continued.json();
      expect(body.qcLayoutId).toBe(layoutId);
      expect(body.status).toBe("ACTIVE");
      expect(body.items.map((item) => item.accessionNumber)).toEqual([
        orders[2].accession,
      ]);
      await page.goto(`/Workplan/batch/${batchIds[1]}/print`, {
        waitUntil: "domcontentloaded",
      });
      await expect(page.getByTestId("bench-row-1")).toContainText("Blank", {
        timeout: LONG_TIMEOUT,
      });
      await expect(page.getByTestId("bench-row-2")).toContainText(
        "Control: Normal",
      );
      await expect(page.getByTestId("bench-row-3")).toContainText(
        orders[2].accession,
      );
      await expect(page.getByTestId("bench-row-4")).toContainText(
        "Control: High",
      );
      await expect(page.getByTestId("bench-row-5")).toHaveCount(0);
    });
  } finally {
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    for (const batchId of batchIds) {
      await page.request.put(
        `${API}/rest/batch-workplans/batches/${batchId}/status`,
        { headers, data: { status: "ARCHIVED" } },
      );
    }
    if (layoutId) {
      await page.request.put(
        `${API}/rest/qc-layouts/${layoutId}/active?active=false`,
        { headers },
      );
    }
  }
});
