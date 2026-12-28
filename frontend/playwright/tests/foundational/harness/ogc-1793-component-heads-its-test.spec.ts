import { randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import { withAuthedPage } from "../../../helpers/api-session";
import {
  worklistFor,
  type Analyzer,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { sendGeneXpertFixture } from "../../../helpers/analyzer-native-traffic";
import { activateShippedGeneXpert } from "../../../helpers/analyzer-setup-flow";
import { showSample } from "../../../helpers/analyzer-review";

/**
 * OGC-1793: a test's row on the review page is headed by the reading the
 * reviewer decides on. When that reading is one of the test's components (a
 * call alone, or the parts left after the main record was held), the row
 * names the component, so a log or a Ct never reads as the test's own result.
 * A row headed by the test's own result names no component.
 */

type StagedRow = WorklistRow & {
  componentId?: string | null;
  componentLabel?: string | null;
};

test.describe("The component that heads a test's row", () => {
  const run = randomUUID().slice(0, 8);
  const senderId = `GX-1793-${run}`;
  let analyzer: Analyzer;

  test.beforeAll(async ({ browser }) => {
    analyzer = await withAuthedPage(browser, (page) =>
      activateShippedGeneXpert(page, `Heads GeneXpert ${run}`, senderId),
    );
  });

  /** The rows each GeneXpert fixture message stages for the test. */
  const ROWS_BY_OUTCOME = { quantified: 6, "not-detected": 4 } as const;

  const staged = async (
    page: Parameters<typeof worklistFor>[0],
    outcome: keyof typeof ROWS_BY_OUTCOME,
  ) => {
    const order = await createClinicalOrder(page, {
      testIds: [await activeTestId(page, "HIV-1 Viral Load", "Plasma")],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      order.accession,
      { assay: "hivvl", outcome },
      senderId,
    );
    let rows: StagedRow[] = [];
    await expect
      .poll(async () => {
        rows = await worklistFor<StagedRow>(page, analyzer.id, order.accession);
        return rows.length;
      })
      .toBe(ROWS_BY_OUTCOME[outcome]);
    await page.goto(`/analyzers/${analyzer.id}/results`);
    const sample = await showSample(page, order.accession);
    return { rows, sample };
  };

  test("a call that heads its test is named on the row", async ({ page }) => {
    const { rows, sample } = await staged(page, "not-detected");
    const call = rows.find((row) => row.componentLabel === "HIV-1 call");
    expect(call, "the not-detected message carries a call").toBeTruthy();

    const row = sample.getByTestId(`result-row-${call!.id}`);
    const heading = row.getByTestId("sampleInfo");
    await expect(heading).toContainText("HIVVL");
    await expect(heading).toContainText("HIV-1 call");
    await expect(row).toContainText("Not detected");
  });

  test("a row headed by the test's own result names no component", async ({
    page,
  }) => {
    const { rows, sample } = await staged(page, "quantified");
    const main = rows.find((row) => !row.componentId);
    expect(
      main,
      "the quantified message carries the test's result",
    ).toBeTruthy();

    const row = sample.getByTestId(`result-row-${main!.id}`);
    const heading = row.getByTestId("sampleInfo");
    await expect(heading).toContainText("HIVVL");
    for (const part of rows.filter((other) => other.componentId)) {
      await expect(heading).not.toContainText(part.componentLabel!);
    }
    await expect(row).toContainText("Log viral load");
  });
});
