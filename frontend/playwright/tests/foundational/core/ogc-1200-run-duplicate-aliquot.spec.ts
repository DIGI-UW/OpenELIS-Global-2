import { randomInt, randomUUID } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { csrfToken } from "../../../helpers/api-session";
import { API } from "../../../helpers/results-nce-ui";
import { LONG_TIMEOUT } from "../../../helpers/timeouts";
import { printedLabelText } from "../../../helpers/pathology-labels";

/**
 * OGC-1200 slice 11c (FR-I3): a batch run whose test places a duplicate every
 * second sample gives the technician the duplicate's aliquot, numbered from the
 * sample's tube as {labNo}-{n}.{m}, with its own label from the specimen label
 * printing. A volume cannot be taken from a tube with none recorded, the tubed
 * place stays on the run, and the bench sheet prints the aliquot's number.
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

test("a planned duplicate gets its aliquot and its own label", async ({
  page,
}) => {
  test.setTimeout(360_000);
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const run = randomUUID().slice(0, 8);
  const name = `Run aliquot ${run}`;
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

  try {
    await test.step("The test places a duplicate every second sample", async () => {
      await page.goto(
        `/MasterListsPage/TestCatalogEditor/${target.id}/qc-targets`,
        { waitUntil: "domcontentloaded" },
      );
      await page
        .getByTestId("qc-placement-duplicate-every")
        .fill("2", { timeout: LONG_TIMEOUT });
      await page.getByTestId("qc-targets-save").click();
      await expect(page.getByText("QC targets saved.")).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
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
    const parent = orders[1].accession;

    await test.step("The batch opens with a duplicate of the second sample", async () => {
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

      await expect(position(page, 3)).toContainText(`Duplicate of ${parent}`, {
        timeout: LONG_TIMEOUT,
      });
      await expect(page.getByTestId("run-position-aliquot-make-1")).toHaveCount(
        0,
      );
    });

    await test.step("A volume is refused from a tube with none recorded", async () => {
      await page.getByTestId("run-position-aliquot-make-3").click();
      const dialog = page.locator(".cds--modal.is-visible");
      await expect(dialog).toContainText(
        "The duplicate at position 3 gets its own aliquot",
      );
      await dialog.getByLabel("Volume to take (optional)").fill("2");
      await dialog
        .getByRole("button", { name: "Make and print label" })
        .click();
      await expect(
        page.getByTestId("run-position-aliquot-error"),
      ).toContainText(
        "This sample has no volume recorded, so none can be taken. Leave the volume empty.",
        { timeout: LONG_TIMEOUT },
      );
      await expect(page.getByTestId("run-position-aliquot-3")).toHaveCount(0);
    });

    await test.step("The aliquot is made and its own label prints", async () => {
      const dialog = page.locator(".cds--modal.is-visible");
      await dialog.getByLabel("Volume to take (optional)").fill("");
      const label = await printedLabelText(page, "Make and print label");
      expect(label.url).toContain(
        `/LabelMakerServlet?labNo=${encodeURIComponent(`${parent}.1.1`)}&type=specimen&quantity=1`,
      );
      expect(label.text).toContain(`${parent}.1.1`);
      await expect(page.getByTestId("run-position-aliquot-3")).toHaveText(
        `Aliquot ${parent}-1.1`,
      );
      await expect(page.getByTestId("run-position-remove-3")).toHaveCount(0);
      await expect(page.getByTestId("run-position-aliquot-make-3")).toHaveCount(
        0,
      );

      const reprint = page.context().waitForEvent("request", {
        predicate: (r) => r.url().includes("/LabelMakerServlet"),
        timeout: LONG_TIMEOUT,
      });
      const reprinted = page.waitForEvent("popup");
      await page.getByTestId("run-position-aliquot-print-3").click();
      const limitPage = await reprinted;
      await expect(
        limitPage.getByRole("button", { name: "Override" }),
        "a reprint past the label limit offers the override",
      ).toBeVisible({ timeout: LONG_TIMEOUT });
      await limitPage.close();
      expect((await reprint).url()).toBe(label.url);

      const items = await (
        await page.request.get(
          `${API}/rest/sample-management/search?accessionNumber=${parent}&includeTests=true`,
        )
      ).json();
      const aliquot = items.sampleItems.find(
        (item: { externalId: string }) => item.externalId === `${parent}-1.1`,
      );
      expect(aliquot, "the aliquot is a sample item of the order").toBeTruthy();
      expect(aliquot.orderedTests ?? []).toHaveLength(0);
    });

    await test.step("The tubed place stays after a reload, and the bench sheet prints the aliquot", async () => {
      await page.reload({ waitUntil: "domcontentloaded" });
      await expect(page.getByTestId("run-position-aliquot-3")).toHaveText(
        `Aliquot ${parent}-1.1`,
        { timeout: LONG_TIMEOUT },
      );
      await page.goto(`/Workplan/batch/${batchId}/print`, {
        waitUntil: "domcontentloaded",
      });
      await expect(page.getByTestId("bench-row-3")).toContainText(
        `Duplicate of ${parent}, Aliquot ${parent}-1.1`,
        { timeout: LONG_TIMEOUT },
      );
    });
  } finally {
    if (batchId) {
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
