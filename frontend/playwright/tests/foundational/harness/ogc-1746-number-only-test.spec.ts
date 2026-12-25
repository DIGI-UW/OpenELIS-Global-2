import { randomInt, randomUUID } from "node:crypto";
import { expect, test } from "../../../helpers/test-base";
import { worklistFor } from "../../../helpers/analyzer-api";
import {
  activeTestId,
  seedNumericTests,
} from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import {
  applyMappings,
  confirmMapping,
  mappingRow,
  saveMapping,
} from "../../../helpers/analyzer-mapping-page";
import {
  sendGeneXpertFixture,
  type GeneXpertFixture,
} from "../../../helpers/analyzer-native-traffic";
import { API, send } from "../../../helpers/analyzer-profile-api";
import { activateShippedGeneXpert } from "../../../helpers/analyzer-setup-flow";
import { deactivateAnalyzerByName } from "../../../helpers/deactivate-analyzer";

type MappingRow = {
  sourceRowKey: string;
  subIdentity: string;
  mappingState: string;
  testId: string | null;
  componentId: string | null;
  callComponentId: string | null;
  results: Array<{
    rawValue: string;
    mappingState: string;
    resultOptionId: string | null;
  }>;
};

/**
 * OGC-1746: the GeneXpert reports a viral load as a number and a call. A
 * mapping saved while the call could be sent to a number keeps that row, and
 * the row holds only its own results: the rest of the mapping is still saved,
 * confirmed, applied and used.
 */
test("a code whose test takes only a number does not stop the rest of the mapping", async ({
  page,
}, testInfo) => {
  test.setTimeout(180_000);
  const run = randomUUID().slice(0, 8);
  const name = `Number only ${run}`;
  const sender = `GX-1746-${run}`;
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const [numberOnly] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `Viral load ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-1`,
      },
    ],
    { testSection: "Molecular Biology", sampleType: "Plasma" },
  );
  const analyzer = await activateShippedGeneXpert(page, name, sender);

  try {
    const mappingPath = `/analyzer/analyzers/${analyzer.id}/mapping`;
    const stored = (await (
      await page.request.get(`${API}${mappingPath}`)
    ).json()) as { mappingFingerprint: string; tests: MappingRow[] };
    const [place] = (await (
      await page.request.get(
        `${API}/analyzer-types/mapping-catalog/tests/${numberOnly.id}/components`,
      )
    ).json()) as Array<{ id: string }>;
    const moved = (row: MappingRow): MappingRow => {
      if (row.sourceRowKey !== "HIVVL") return row;
      const main = !row.subIdentity;
      return {
        ...row,
        mappingState: main ? "BOUND" : "UNRESOLVED",
        testId: main ? numberOnly.id : null,
        componentId: null,
        callComponentId: main ? place.id : null,
        results: row.results.map((result) => ({
          ...result,
          mappingState: "UNRESOLVED",
          resultOptionId: null,
        })),
      };
    };
    const rows = stored.tests.map(moved);
    await send(page, "put", mappingPath, {
      baseMappingFingerprint: stored.mappingFingerprint,
      tests: rows.map((row) => ({
        sourceRowKey: row.sourceRowKey,
        subIdentity: row.subIdentity,
        mappingState: row.mappingState,
        testId: row.testId,
        componentId: row.componentId,
        callComponentId: row.callComponentId,
      })),
      results: rows.flatMap((row) =>
        row.results.map((result) => ({
          sourceRowKey: row.sourceRowKey,
          subIdentity: row.subIdentity,
          rawValue: result.rawValue,
          mappingState: result.mappingState,
          testResultId: result.resultOptionId,
        })),
      ),
    });

    await page.goto(`/analyzers/${analyzer.id}/mapping`);
    const row = await mappingRow(page, "HIVVL");
    await expect(
      row.getByText(/has no place for the call HIVVL reports/),
    ).toBeVisible();
    await row.scrollIntoViewIfNeeded();
    await page.screenshot({
      path: testInfo.outputPath("no-place-for-the-call.png"),
    });

    await page.locator(`label[for="exclude-test-RSV"]`).click();
    await expect(page.locator("#exclude-test-RSV")).toBeChecked();
    await saveMapping(page);
    await confirmMapping(page);
    await applyMappings(page);

    const receive = async (
      testName: string,
      specimen: string,
      fixture: GeneXpertFixture,
    ) => {
      const order = await createClinicalOrder(page, {
        testIds: [await activeTestId(page, testName, specimen)],
        specimenName: specimen,
      });
      await sendGeneXpertFixture(
        page,
        analyzer.id,
        order.accession,
        fixture,
        sender,
      );
      const held = async () =>
        (await worklistFor(page, analyzer.id, order.accession)).map((staged) =>
          Boolean(staged.importIssueReason),
        );
      await expect.poll(async () => (await held()).length).toBeGreaterThan(0);
      return new Set(await held());
    };
    expect(
      await receive("SARS-CoV-2 PCR", "Nasopharyngeal Swab", {
        assay: "cov-plus",
        outcome: "negative",
      }),
      "the other assay's results are ready for review",
    ).toEqual(new Set([false]));
    expect(
      await receive("HIV-1 Viral Load", "Plasma", {
        assay: "hivvl",
        outcome: "quantified",
      }),
      "the viral load is held, not lost",
    ).toEqual(new Set([true]));
  } finally {
    await deactivateAnalyzerByName(page, name);
  }
});
