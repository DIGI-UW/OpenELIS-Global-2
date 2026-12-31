import { test, expect } from "../../../helpers/test-base";
import {
  enterFieldQcResult,
  fieldQcRows,
  seedFieldQcOrder,
  seedFieldQcTest,
} from "../../../helpers/field-qc-orders";
import { NAV_TIMEOUT, TIMEOUT_SCALE } from "../../../helpers/timeouts";

/**
 * OGC-1200 slice 10b (FR-C13): a field blank and a field duplicate entered
 * with an environmental order show in the QC block of the run their result
 * lands in, labelled with the order they came from. They keep the order's own
 * evaluation and never hold the run. A field duplicate saved before its
 * sample's value is judged again once that value is saved.
 */

test("field blanks and duplicates show in their run's QC block and never hold it", async ({
  page,
}) => {
  test.setTimeout(300_000 * TIMEOUT_SCALE);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = Math.random().toString(36).slice(2, 7);
  const target =
    await test.step("The QC section sets the blank ceiling and RPD limit", () =>
      seedFieldQcTest(page, run, `PW1200F Free chlorine ${run}`, {
        blank: "0.5",
        duplicate: "10",
      }));

  const labNo = await seedFieldQcOrder(page, run, target.id);
  const before = await fieldQcRows(page, labNo);
  expect(before.parent, "the client's sample").toBeTruthy();
  expect(before.blank, "the field blank").toBeTruthy();
  expect(before.duplicate, "the field duplicate").toBeTruthy();

  await test.step("The duplicate is saved before its sample, then the sample and the blank", async () => {
    await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await enterFieldQcResult(page, before.duplicate.analysisId, "130");
    await enterFieldQcResult(page, before.parent.analysisId, "100");
    await enterFieldQcResult(page, before.blank.analysisId, "0.9");
  });

  const after = await fieldQcRows(page, labNo);
  expect(after.blank.runId, "the blank's run").toBeTruthy();
  expect(after.duplicate.runId, "the duplicate's run").toBeTruthy();
  expect(after.parent.runId, "the sample's run").toBeTruthy();

  await test.step("The blank's run lists the failing field blank and is not held", async () => {
    await page.goto(`/Results?run=${after.blank.runId}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByTestId("run-qc")).toContainText(
      `Fail Field blank (from order ${labNo}) · 0.9 · Result = 0.9 (threshold 0.5)`,
      { timeout: NAV_TIMEOUT },
    );
    await expect(page.getByTestId("run-qc-overall")).toHaveText(
      "No control required",
    );
  });

  await test.step("The duplicate's run shows it judged against its sample's value", async () => {
    await page.goto(`/Results?run=${after.duplicate.runId}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByTestId("run-qc")).toContainText(
      `Fail Field duplicate (from order ${labNo}) · 130 · RPD = 26.1% (threshold 10%)`,
      { timeout: NAV_TIMEOUT },
    );
    await expect(page.getByTestId("run-qc-overall")).toHaveText(
      "No control required",
    );
  });

  await test.step("The sample's own run lists no field item", async () => {
    await page.goto(`/Results?run=${after.parent.runId}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(page.getByTestId("run-qc-overall")).toHaveText(
      "No control required",
      { timeout: NAV_TIMEOUT },
    );
    await expect(page.getByTestId("run-qc")).not.toContainText("Field");
  });
});
