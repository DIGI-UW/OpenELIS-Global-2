import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "../../../helpers/test-base";
import { withAuthedPage } from "../../../helpers/api-session";
import {
  worklistFor,
  type Analyzer,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import { activeTestId } from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import { sendGeneXpertFixture } from "../../../helpers/analyzer-native-traffic";
import { showSample } from "../../../helpers/analyzer-review";
import { activateShippedGeneXpert } from "../../../helpers/analyzer-setup-flow";

/**
 * OGC-1791: a GeneXpert result line names its assay (R.3.5); the probe and
 * cycle readings sent with it for the same sample name none. OpenELIS marks
 * those readings when the delivery arrives. The viral load here arrives under
 * a code the analyzer's mapping does not know (as in OGC-1812), so every
 * record is held: the result and its log, which name the assay, read as the
 * sample's results, and the HIV-1 probe readings read as instrument readings.
 * The readings keep that mark once the results that named the assay have left
 * review. Only the viral load assay is on, so setup needs no other assay's
 * answers.
 */

type Row = WorklistRow & {
  rawSubIdentity: string;
  assayName: string | null;
  instrumentReading: boolean;
};

const CODE = "HIV-1_VL 2 2 2";
const READING_HELP =
  "An instrument reading is a probe or cycle value the analyzer sends with an assay's result. It is not the patient's result.";
const RESULTS = ["", "&LOG"];
const READINGS = ["HIV-1", "HIV-1&Ct", "HIV-1&EndPt", "HIV-1&Delta Ct"];

test.describe("An analyzer's probe and cycle readings", () => {
  const run = randomUUID().slice(0, 8);
  const senderId = `GX-1791-${run}`;
  let analyzer: Analyzer;

  test.beforeAll(async ({ browser }) => {
    analyzer = await withAuthedPage(browser, (page) =>
      activateShippedGeneXpert(page, `Readings GeneXpert ${run}`, senderId, {
        assaysOff: ["SARSCOV2", "SARSCOV2_3", "FLUA", "FLUB", "RSV"],
      }),
    );
  });

  const rowFor = (rows: Row[], subIdentity: string) => {
    const row = rows.find((held) => held.rawSubIdentity === subIdentity);
    expect(row, `the held ${CODE} ${subIdentity} record`).toBeDefined();
    return row as Row;
  };

  const expectReadingsMarked = async (
    page: Page,
    accession: string,
    rows: Row[],
  ) => {
    await page.goto(`/analyzers/${analyzer.id}/results`);
    const sample = await showSample(page, accession);
    const held = sample.getByRole("region", { name: /held results?$/ });
    await expect(held.getByText(READING_HELP, { exact: true })).toHaveCount(1);
    for (const subIdentity of READINGS) {
      await expect(
        held.getByTestId(
          `held-analyzer-result-${rowFor(rows, subIdentity).id}`,
        ),
      ).toContainText("Instrument reading");
    }
    return held;
  };

  test("stay marked apart from the sample's results, also once those leave review", async ({
    page,
  }) => {
    const order = await createClinicalOrder(page, {
      testIds: [await activeTestId(page, "HIV-1 Viral Load", "Plasma")],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      order.accession,
      { assay: "hivvl", outcome: "quantified" },
      senderId,
      { HIVVL: CODE },
    );
    await expect
      .poll(async () =>
        (await worklistFor<Row>(page, analyzer.id, order.accession))
          .filter((row) => row.importIssueReason)
          .map((row) => row.rawSubIdentity)
          .sort(),
      )
      .toEqual([...RESULTS, ...READINGS].sort());

    const arrived = await worklistFor<Row>(page, analyzer.id, order.accession);
    for (const subIdentity of RESULTS) {
      const result = rowFor(arrived, subIdentity);
      expect(result.assayName, subIdentity).toBe("Xpert HIV-1 Viral Load XC");
      expect(result.instrumentReading, subIdentity).toBe(false);
    }
    for (const subIdentity of READINGS) {
      expect(rowFor(arrived, subIdentity).instrumentReading, subIdentity).toBe(
        true,
      );
    }

    const held = await expectReadingsMarked(page, order.accession, arrived);
    for (const subIdentity of RESULTS) {
      await expect(
        held.getByTestId(
          `held-analyzer-result-${rowFor(arrived, subIdentity).id}`,
        ),
      ).not.toContainText("Instrument reading");
    }
    const listed = await held
      .getByRole("listitem")
      .evaluateAll((items) => items.map((item) => item.dataset.testid));
    expect(listed.slice(0, RESULTS.length).sort()).toEqual(
      RESULTS.map(
        (subIdentity) =>
          `held-analyzer-result-${rowFor(arrived, subIdentity).id}`,
      ).sort(),
    );

    for (const subIdentity of RESULTS) {
      await held
        .getByTestId(`held-analyzer-result-${rowFor(arrived, subIdentity).id}`)
        .getByRole("button", { name: "Remove from review" })
        .click();
      const dialog = page.getByRole("dialog", {
        name: "Remove result from review?",
      });
      await dialog.getByRole("button", { name: /Remove$/ }).click();
      await expect(dialog).toBeHidden();
    }
    await expect
      .poll(async () =>
        (await worklistFor<Row>(page, analyzer.id, order.accession))
          .map((row) => row.rawSubIdentity)
          .sort(),
      )
      .toEqual([...READINGS].sort());

    await expectReadingsMarked(page, order.accession, arrived);
  });
});
