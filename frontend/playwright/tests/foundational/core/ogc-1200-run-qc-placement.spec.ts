import { randomInt, randomUUID } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { csrfToken } from "../../../helpers/api-session";
import { API } from "../../../helpers/results-nce-ui";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1200 slice 11 (FR-I1, FR-I2, FR-I4, FR-I7): a quality officer sets where
 * a test's blanks, controls and duplicates go in a batch, with a preview of a
 * 40-sample batch. A batch of that test, which requires a blank, opens as a run laid out by those
 * rules; a blank recorded on the run fills its place; the technician moves,
 * adds and removes QC places; and the bench sheet prints the same order.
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

test("a batch run is laid out by its test's placement rules, and its places can be worked", async ({
  page,
}) => {
  test.setTimeout(360_000);
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const run = randomUUID().slice(0, 8);
  const name = `Run placement ${run}`;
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
  let batchId: number | undefined;
  let archived = false;

  try {
    await test.step("The QC section sets the placement rules and previews a 40-sample batch", async () => {
      await page.goto(
        `/MasterListsPage/TestCatalogEditor/${target.id}/qc-targets`,
        { waitUntil: "domcontentloaded" },
      );
      await page
        .getByTestId("qc-policy-blank-required")
        .selectOption("yes", { timeout: LONG_TIMEOUT });
      await page.getByTestId("qc-placement-blanks-start").fill("1");
      await page
        .locator('label[for="qc-placement-controlsAtStart-NORMAL"]')
        .click();
      await page
        .locator('label[for="qc-placement-controlsAtEnd-NORMAL"]')
        .click();
      await page.getByTestId("qc-placement-duplicate-every").fill("2");
      await expect(page.getByTestId("qc-placement-preview")).toHaveText(
        "A batch of 40 samples comes to 63 positions. Blanks: 1. Controls: 2 (start: Normal; end: Normal). Duplicates: 20.",
      );
      await page.getByTestId("qc-targets-save").click();
      await expect(page.getByText("QC targets saved.")).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await page.reload({ waitUntil: "domcontentloaded" });
      await expect(page.getByTestId("qc-placement-blanks-start")).toHaveValue(
        "1",
        { timeout: LONG_TIMEOUT },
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

    await test.step("A batch of the test opens as a run laid out by the rules", async () => {
      await page.goto(`/Results?accessionNumber=${orders[0].accession}`);
      await pickRow(page, orders[0].accession, name);
      const search = page.getByRole("searchbox");
      for (const order of orders.slice(1)) {
        await search.fill(order.accession);
        await search.press("Enter");
        await pickRow(page, order.accession, name);
      }
      const batched = page.waitForResponse((response) =>
        response.url().endsWith("/rest/batch-workplans/batches/from-worklist"),
      );
      await page.getByTestId("batch-these").click();
      batchId = (await (await batched).json()).id;

      await expect(page.getByTestId("run-positions")).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 1)).toContainText("Blank");
      await expect(position(page, 1)).toContainText("Not recorded (required)");
      await expect(position(page, 2)).toContainText("Normal");
      await expect(position(page, 3)).toContainText("Sample");
      await expect(position(page, 4)).toContainText("Sample");
      await expect(position(page, 5)).toContainText("Duplicate of");
      await expect(position(page, 6)).toContainText("Sample");
      await expect(position(page, 7)).toContainText("Control");
      await expect(position(page, 7)).toContainText("Not recorded");
      await expect(position(page, 7)).not.toContainText("required");
      await expect(position(page, 8)).toHaveCount(0);
      for (const order of orders) {
        await expect(page.getByTestId("run-positions")).toContainText(
          order.accession,
        );
      }
    });

    await test.step("A blank recorded on the run fills its place", async () => {
      await page.getByTestId("run-qc-record-item").click();
      await page.getByLabel("Value read").fill("0.01");
      await page.getByTestId("run-qc-item-save").click();
      await expect(position(page, 1)).not.toContainText("Not recorded", {
        timeout: LONG_TIMEOUT,
      });
      await expect(page.getByTestId("run-position-remove-1")).toHaveCount(0);
    });

    await test.step("The technician moves, adds and removes QC places", async () => {
      await page.getByTestId("run-position-up-7").click();
      await expect(position(page, 6)).toContainText("Control", {
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 7)).toContainText("Sample");

      await page.getByTestId("run-position-add").click();
      await page.getByLabel("Kind").selectOption("CONTROL");
      await page.getByLabel("Level").selectOption("HIGH");
      await page.getByLabel("At position").fill("3");
      await page.getByTestId("run-position-add-save").click();
      await expect(position(page, 3)).toContainText("High", {
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 6)).toContainText("Duplicate of");
      await expect(position(page, 7)).toContainText("Normal");
      await expect(position(page, 8)).toContainText("Sample");

      await page.getByTestId("run-position-remove-6").click();
      const dialog = page.locator(".cds--modal.is-visible");
      await expect(dialog).toContainText(
        "The Duplicate at position 6 is taken out of the run",
      );
      await dialog.getByRole("button", { name: "danger Remove" }).click();
      await expect(position(page, 8)).toHaveCount(0, {
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 6)).toContainText("Normal");

      await page.reload({ waitUntil: "domcontentloaded" });
      await expect(position(page, 3)).toContainText("High", {
        timeout: LONG_TIMEOUT,
      });
      await expect(position(page, 6)).toContainText("Normal");
      await expect(position(page, 7)).toContainText("Sample");
    });

    await test.step("A moved sample reorders the run's rows at once", async () => {
      const firstRow = page.locator('[data-testid^="run-row-A"]').first();
      await expect(firstRow).toContainText(orders[0].accession);
      await page.getByTestId("run-position-down-4").click();
      await expect(position(page, 4)).toContainText(orders[1].accession, {
        timeout: LONG_TIMEOUT,
      });
      await expect(firstRow).toContainText(orders[1].accession, {
        timeout: LONG_TIMEOUT,
      });
    });

    await test.step("The bench sheet prints the run's order with the QC places marked", async () => {
      await page.goto(`/Workplan/batch/${batchId}/print`, {
        waitUntil: "domcontentloaded",
      });
      await expect(page.getByTestId("bench-row-1")).toContainText("Blank", {
        timeout: LONG_TIMEOUT,
      });
      await expect(page.getByTestId("bench-row-3")).toContainText(
        "Control: High",
      );
      await expect(page.getByTestId("bench-row-1")).toHaveClass(
        /batch-workplan-print__qc/,
      );
      await expect(page.getByTestId("bench-row-4")).not.toHaveClass(
        /batch-workplan-print__qc/,
      );
      await expect(page.getByTestId("bench-row-4")).toContainText(
        orders[1].accession,
      );
      await expect(page.getByTestId("bench-qc-none")).toHaveText(
        "No control lot was checked when this batch was released.",
      );
      await expect(
        page.getByRole("button", { name: "Print workplan" }),
      ).toBeEnabled();
    });

    await test.step("An archived batch that was released still prints as released", async () => {
      await page.request.put(
        `${API}/rest/batch-workplans/batches/${batchId}/status`,
        {
          headers: { "X-CSRF-Token": await csrfToken(page) },
          data: { status: "ARCHIVED" },
        },
      );
      archived = true;
      await page.goto(`/Workplan/batch/${batchId}/print`, {
        waitUntil: "domcontentloaded",
      });
      await expect(page.getByTestId("bench-row-1")).toContainText("Blank", {
        timeout: LONG_TIMEOUT,
      });
      await expect(page.getByTestId("bench-row-4")).toContainText(
        orders[1].accession,
      );
      await expect(
        page.getByText(
          "This batch has not been released; generate its workplan first.",
        ),
      ).toHaveCount(0);
    });
  } finally {
    if (batchId && !archived) {
      await page.request.put(
        `${API}/rest/batch-workplans/batches/${batchId}/status`,
        {
          headers: { "X-CSRF-Token": await csrfToken(page) },
          data: { status: "ARCHIVED" },
        },
      );
    }
  }
});
