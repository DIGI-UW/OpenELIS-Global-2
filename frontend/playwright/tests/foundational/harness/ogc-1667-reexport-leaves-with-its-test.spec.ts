import { randomInt, randomUUID } from "node:crypto";
import type { Page } from "@playwright/test";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { expect, test } from "../../../helpers/test-base";
import {
  worklistFor,
  type Analyzer,
  type WorklistRow,
} from "../../../helpers/analyzer-api";
import {
  activeTestId,
  seedNumericTests,
} from "../../../helpers/analyzer-catalog-api";
import { createClinicalOrder } from "../../../helpers/analyzer-clinical-order";
import {
  geneXpertMockSource,
  sendGeneXpertFixture,
} from "../../../helpers/analyzer-native-traffic";
import {
  activateShippedAnalyzer,
  activateShippedGeneXpert,
} from "../../../helpers/analyzer-setup-flow";
import {
  API,
  numeric,
  publish,
  send,
  type Draft,
} from "../../../helpers/analyzer-profile-api";
import { withAuthedPage } from "../../../helpers/api-session";
import {
  openDetails,
  savedValue,
  showSample,
} from "../../../helpers/analyzer-review";
import { printedReport } from "../../../helpers/patient-report";
import {
  openValidationQueue,
  validateAndReleaseFirst,
} from "../../../helpers/validation-queue";

/**
 * OGC-1667: the instrument sent a result again (a later message, the same
 * reading) before anyone saved it. The page shows the copy read-only beneath
 * the result; saving, ignoring or retesting the result used to leave the copy
 * in review for good. Removing a held result from review takes its copy too.
 * A reading of another value is not a copy: it is marked, neither reading is
 * ticked for the reviewer, and once the first is saved the later one stays
 * in review as a reading of its own, and saving it replaces the first. A
 * not-detected reading carries a call and no viral load: validating its parts
 * releases the test.
 */

const VIRAL_LOAD = "HIV-1 viral load";

/**
 * The parts each GeneXpert fixture message carries. A message's main record is
 * its first row: the number with its call, or the call alone when nothing was
 * detected.
 */
const PARTS_BY_OUTCOME = { quantified: 6, "not-detected": 4 } as const;
type Outcome = keyof typeof PARTS_BY_OUTCOME;

/** Every value stored for the test on the order, its parts included. */
async function savedParts(page: Page, accession: string, testId: string) {
  const response = await page.request.get(
    `${API}/accession-results?accessionNumber=${encodeURIComponent(accession)}`,
  );
  expect(response.ok()).toBeTruthy();
  const data = (await response.json()) as {
    testResult: Array<{
      testId: string;
      resultValue: string;
      resultType: string;
      result?: { id?: string };
      dictionaryResults?: Array<{ id: string; value: string }>;
    }>;
  };
  return data.testResult
    .filter((row) => row.testId === testId && row.result?.id)
    .map((row) =>
      row.resultType === "D"
        ? row.dictionaryResults?.find((entry) => entry.id === row.resultValue)
            ?.value
        : row.resultValue,
    );
}

/** The printed report's text, its lines joined by single spaces. */
async function reportText(pdf: Buffer) {
  const document = await getDocument({
    data: new Uint8Array(pdf),
    useSystemFonts: true,
  }).promise;
  try {
    const pages: string[] = [];
    for (let index = 1; index <= document.numPages; index++) {
      const content = await (await document.getPage(index)).getTextContent();
      pages.push(
        content.items.map((item) => ("str" in item ? item.str : "")).join(" "),
      );
    }
    return pages.join(" ").replace(/\s+/g, " ");
  } finally {
    await document.destroy();
  }
}

type StagedRow = WorklistRow & {
  componentId?: string | null;
  readOnly?: boolean;
};

test.describe("A re-exported analyser result leaves review with its test", () => {
  const run = randomUUID().slice(0, 8);
  const senderId = `GX-REEXPORT-${run}`;
  let analyzer: Analyzer;
  let testId: string;

  test.beforeAll(async ({ browser }) => {
    analyzer = await withAuthedPage(browser, async (page) => {
      testId = await activeTestId(page, "HIV-1 Viral Load", "Plasma");
      return activateShippedGeneXpert(
        page,
        `Re-export GeneXpert ${run}`,
        senderId,
      );
    });
  });

  const stagedRows = (page: Page, accession: string) =>
    worklistFor<StagedRow>(page, analyzer.id, accession);

  /** Reloads the worklist and waits until the page shows what the server holds. */
  const reloadWorklist = async (page: Page) => {
    const reread = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/AnalyzerResults?") &&
        response.request().method() === "GET",
    );
    await page.reload({ waitUntil: "domcontentloaded" });
    await reread;
    await expect(page.getByTitle("loading")).toHaveCount(0);
  };

  const resultAndItsReExport = async (
    page: Page,
    patient?: { id: string; name: string },
  ) => {
    const order = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    for (const messageTime of ["20261207080000", "20261207090000"]) {
      await sendGeneXpertFixture(
        page,
        analyzer.id,
        order.accession,
        { assay: "hivvl", outcome: "quantified" },
        senderId,
        {},
        patient,
        messageTime,
      );
    }
    await expect
      .poll(
        async () =>
          (await stagedRows(page, order.accession)).filter(
            (row) => !row.componentId,
          ).length,
      )
      .toBe(2);
    const [result, copy] = (await stagedRows(page, order.accession))
      .filter((row) => !row.componentId)
      .sort((a, b) => Number(a.id) - Number(b.id));
    expect(result.readOnly).toBe(false);
    expect(copy.readOnly).toBe(true);
    return { order, result, copy };
  };

  const decide = async (
    page: Page,
    row: StagedRow,
    decision: "isAccepted" | "isRejected" | "isDeleted",
  ) => {
    if (decision !== "isAccepted") {
      await page.locator(`label[for="resultList${row.id}.isAccepted"]`).click();
      await page
        .locator(`label[for="resultList${row.id}.${decision}"]`)
        .click();
      await expect(
        page.locator(`[id="resultList${row.id}.${decision}"]`),
      ).toBeChecked();
    }
    await page.getByRole("button", { name: "Save", exact: true }).click();
  };

  for (const decision of ["isAccepted", "isDeleted", "isRejected"] as const) {
    test(`${decision} on the result takes its re-export out of review`, async ({
      page,
    }) => {
      const { order, result, copy } = await resultAndItsReExport(page);

      await page.goto(`/AnalyzerResults?id=${analyzer.id}`, {
        waitUntil: "domcontentloaded",
      });
      await showSample(page, order.accession);
      await expect(
        page.locator(`[id="resultList${result.id}.isAccepted"]`),
      ).toBeChecked();
      await expect(
        page.locator(`[id="resultList${copy.id}.isAccepted"]`),
      ).toHaveCount(0);

      await decide(page, result, decision);

      await expect(
        page.locator("[data-testid^='sample-tab-']", {
          hasText: order.accession,
        }),
      ).toHaveCount(0);
      await reloadWorklist(page);
      await expect(page.getByText(order.accession)).toHaveCount(0);
      expect(await stagedRows(page, order.accession)).toEqual([]);
      if (decision === "isAccepted") {
        await expect
          .poll(() => savedValue(page, order, testId, VIRAL_LOAD))
          .toBe("1010");
      }
    });
  }

  const byId = (a: StagedRow, b: StagedRow) => Number(a.id) - Number(b.id);

  /**
   * Two readings of the test on one order, the later one staged as a copy
   * waiting on the first. Each reading is its message's main row, the first by
   * id; the later message's rows are its parts' ids.
   */
  const twoReadings = async (
    page: Page,
    firstOutcome: Outcome,
    laterOutcome: Outcome,
  ) => {
    const order = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    const sendReading = async (outcome: Outcome, messageTime: string) =>
      sendGeneXpertFixture(
        page,
        analyzer.id,
        order.accession,
        { assay: "hivvl", outcome },
        senderId,
        {},
        undefined,
        messageTime,
      );
    await sendReading(firstOutcome, "20261207080000");
    await expect
      .poll(async () => (await stagedRows(page, order.accession)).length)
      .toBe(PARTS_BY_OUTCOME[firstOutcome]);
    const firstIds = new Set(
      (await stagedRows(page, order.accession)).map((row) => row.id),
    );
    await sendReading(laterOutcome, "20261207090000");
    await expect
      .poll(async () => (await stagedRows(page, order.accession)).length)
      .toBe(PARTS_BY_OUTCOME[firstOutcome] + PARTS_BY_OUTCOME[laterOutcome]);
    const staged = (await stagedRows(page, order.accession)).sort(byId);
    const laterRows = staged.filter((row) => !firstIds.has(row.id));
    expect(laterRows.map((row) => row.readOnly)).toEqual(
      laterRows.map(() => true),
    );
    return {
      order,
      first: staged.find((row) => firstIds.has(row.id))!,
      later: laterRows[0],
      laterIds: laterRows.map((row) => row.id),
    };
  };

  test("a not-detected reading keeps the decision when a quantified reading follows it", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const { order, first, later, laterIds } = await twoReadings(
      page,
      "not-detected",
      "quantified",
    );

    await page.goto(`/AnalyzerResults?id=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    await showSample(page, order.accession);
    const firstBox = page.locator(`[id="resultList${first.id}.isAccepted"]`);
    await expect(firstBox).not.toBeChecked();
    await expect(
      page
        .getByTestId(`result-row-${later.id}`)
        .getByText("Different value", { exact: true }),
    ).toBeVisible();
    await page.locator(`label[for="resultList${first.id}.isAccepted"]`).click();
    await expect(firstBox).toBeChecked();
    await expect(
      page.locator(`[id="resultList${later.id}.isAccepted"]`),
    ).toHaveCount(0);
    await openDetails(page, first.id);
    await openDetails(page, later.id);
    await expect(page.getByTestId(`result-parts-${first.id}`)).toContainText(
      "Negative",
    );
    await expect(
      page.getByTestId(`result-parts-${first.id}`),
    ).not.toContainText("Positive");
    await expect(page.getByTestId(`result-parts-${later.id}`)).toContainText(
      "Positive",
    );
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(firstBox).toHaveCount(0);
    await expect
      .poll(() => savedParts(page, order.accession, testId))
      .toContain("Not detected");
    expect(
      (await stagedRows(page, order.accession))
        .sort(byId)
        .map((row) => [row.id, row.readOnly]),
    ).toEqual(laterIds.map((id) => [id, false]));

    await page.reload({ waitUntil: "domcontentloaded" });
    await showSample(page, order.accession);
    const laterBox = page.locator(`[id="resultList${later.id}.isAccepted"]`);
    await expect(laterBox).not.toBeChecked();
    await page.locator(`label[for="resultList${later.id}.isAccepted"]`).click();
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(laterBox).toHaveCount(0);
    expect(await stagedRows(page, order.accession)).toEqual([]);
    await expect
      .poll(() => savedValue(page, order, testId, VIRAL_LOAD))
      .toBe("1010");
    expect(await savedParts(page, order.accession, testId)).not.toContain(
      "Not detected",
    );
  });

  test("a different later reading of the test replaces the first one whole", async ({
    page,
  }, testInfo) => {
    test.setTimeout(180_000);
    const { order, first, later, laterIds } = await twoReadings(
      page,
      "quantified",
      "not-detected",
    );

    await page.goto(`/AnalyzerResults?id=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    await showSample(page, order.accession);
    const firstBox = page.locator(`[id="resultList${first.id}.isAccepted"]`);
    await expect(firstBox).not.toBeChecked();
    await expect(
      page
        .getByTestId(`result-row-${later.id}`)
        .getByText("Different value", { exact: true }),
    ).toBeVisible();
    await expect(
      page
        .getByTestId(`result-row-${later.id}`)
        .getByText("Not detected", { exact: true }),
    ).toBeVisible();
    await page.screenshot({
      path: testInfo.outputPath("two-different-values.png"),
      fullPage: true,
    });
    await page.locator(`label[for="resultList${first.id}.isAccepted"]`).click();
    await expect(firstBox).toBeChecked();
    await openDetails(page, first.id);
    await openDetails(page, later.id);
    await expect(page.getByTestId(`result-parts-${later.id}`)).toContainText(
      "Negative",
    );
    await expect(
      page.getByTestId(`result-parts-${first.id}`),
    ).not.toContainText("Negative");
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(firstBox).toHaveCount(0);
    await expect
      .poll(() => savedValue(page, order, testId, VIRAL_LOAD))
      .toBe("1010");
    expect(await savedParts(page, order.accession, testId)).not.toContain(
      "Not detected",
    );
    expect(
      (await stagedRows(page, order.accession))
        .sort(byId)
        .map((row) => [row.id, row.readOnly]),
    ).toEqual(laterIds.map((id) => [id, false]));

    await page.reload({ waitUntil: "domcontentloaded" });
    await showSample(page, order.accession);
    const laterBox = page.locator(`[id="resultList${later.id}.isAccepted"]`);
    await expect(laterBox).not.toBeChecked();
    await page.locator(`label[for="resultList${later.id}.isAccepted"]`).click();
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(laterBox).toHaveCount(0);
    expect(await stagedRows(page, order.accession)).toEqual([]);
    const saved = await savedParts(page, order.accession, testId);
    expect(saved).toContain("Not detected");
    expect(saved).not.toContain("1010");
    expect(saved).not.toContain("3.00");
  });

  test("a not-detected reading is released once its parts are validated", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const order = await createClinicalOrder(page, {
      testIds: [testId],
      specimenName: "Plasma",
    });
    await sendGeneXpertFixture(
      page,
      analyzer.id,
      order.accession,
      { assay: "hivvl", outcome: "not-detected" },
      senderId,
      {},
      undefined,
      "20261207100000",
    );
    await expect
      .poll(async () => (await stagedRows(page, order.accession)).length)
      .toBe(PARTS_BY_OUTCOME["not-detected"]);
    const [reading] = (await stagedRows(page, order.accession)).sort(
      (a, b) => Number(a.id) - Number(b.id),
    );
    await page.goto(`/AnalyzerResults?id=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    await showSample(page, order.accession);
    const box = page.locator(`[id="resultList${reading.id}.isAccepted"]`);
    await expect(box).toBeChecked();
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(box).toHaveCount(0);

    await openValidationQueue(page, order.accession);
    const nothingLeft = page
      .getByRole("main")
      .getByText("There are no records to display");
    for (let part = 0; part < 8 && !(await nothingLeft.isVisible()); part++) {
      await validateAndReleaseFirst(page);
    }
    await expect(nothingLeft).toBeVisible();

    const report = await reportText(await printedReport(page, order.accession));
    expect(report).toContain("Not detected");
    expect(report).not.toContain("In Progress");
  });

  test("removing a held result from review takes its re-export with it", async ({
    page,
  }) => {
    const { order, result, copy } = await resultAndItsReExport(page, {
      id: `OTHER-${run}`,
      name: "Other^Person",
    });
    await page.goto(`/AnalyzerResults?id=${analyzer.id}`, {
      waitUntil: "domcontentloaded",
    });
    await showSample(page, order.accession);
    const box = page.locator(`[id="resultList${result.id}.isAccepted"]`);
    await expect(box).not.toBeChecked();
    await page
      .locator(`label[for="resultList${result.id}.isAccepted"]`)
      .click();
    await page.getByRole("button", { name: "Save", exact: true }).click();

    await expect(
      page.getByText(/explain the patient mismatch in the note/).first(),
    ).toBeVisible();
    await page.reload({ waitUntil: "domcontentloaded" });
    await showSample(page, order.accession);
    await expect(box).toBeAttached();
    await expect(
      page.locator(`[id="resultList${copy.id}.isAccepted"]`),
    ).toHaveCount(0);
    await page
      .getByTestId(`result-row-${result.id}`)
      .getByRole("button", { name: "Remove from review" })
      .click();
    await page
      .getByRole("dialog", { name: "Remove result from review?" })
      .getByRole("button", { name: /Remove$/ })
      .click();

    await expect.poll(() => stagedRows(page, order.accession)).toEqual([]);
    await reloadWorklist(page);
    await expect(page.getByText(order.accession)).toHaveCount(0);
  });

  test("a later reading of a saved test stays in review as a reading of its own", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const name = `Later reading ${run}`;
    const code = "LATERREADING";
    const laterSender = `GX-LATER-${run}`;
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const [target] = await seedNumericTests(
      page,
      run,
      [{ name, loinc: `${randomInt(1_000_000, 9_000_000)}-2` }],
      { testSection: "Molecular Biology", sampleType: "Plasma" },
    );
    const draft: Draft = await send(
      page,
      "post",
      "/analyzer-types/cepheid-genexpert-astm/duplicate",
      { sourceRevision: 1, displayName: name },
    );
    const defaults = draft.profile.configDefaults as {
      extractionOverrides: { resultParts: Record<string, string> };
    };
    defaults.extractionOverrides.resultParts.number = "R.4.1";
    delete defaults.extractionOverrides.resultParts.call;
    await publish(page, draft, [numeric(code, target.loinc)]);
    const reader = await activateShippedAnalyzer(
      page,
      {
        profileId: draft.profile.profileMeta.id,
        revision: 1,
        displayName: name,
        labUnit: "Molecular Biology",
      },
      name,
      { senderId: laterSender },
    );
    const source = await geneXpertMockSource(page.request);
    const order = await createClinicalOrder(page, {
      testIds: [target.id],
      specimenName: "Plasma",
    });
    for (const [value, completedAt] of [
      ["1.1", "20261207080000"],
      ["1.2", "20261207090000"],
      ["1.1", "20261207100000"],
    ]) {
      const received = await page.request.post(
        `${process.env.MOCK_SIMULATOR_URL || "http://localhost:8085"}/simulate/astm/mindray_ba88a`,
        {
          data: {
            destination: source.destination,
            sender_id: laterSender,
            sample_id: order.accession,
            completed_at: completedAt,
            results: [{ test_code: code, type: "TEXT", value, unit: "mmol/L" }],
          },
        },
      );
      expect(received.ok(), await received.text()).toBeTruthy();
    }
    const readings = async () =>
      (await worklistFor<StagedRow>(page, reader.id, order.accession)).sort(
        (a, b) => Number(a.id) - Number(b.id),
      );
    await expect.poll(async () => (await readings()).length).toBe(3);
    const [first, later, again] = await readings();
    expect(first.readOnly).toBe(false);
    expect(later.readOnly).toBe(true);
    expect(again.readOnly).toBe(true);

    await page.goto(`/AnalyzerResults?id=${reader.id}`, {
      waitUntil: "domcontentloaded",
    });
    await showSample(page, order.accession);
    const firstBox = page.locator(`[id="resultList${first.id}.isAccepted"]`);
    await expect(firstBox).toBeAttached();
    await expect(
      page.locator(`[id="resultList${later.id}.isAccepted"]`),
    ).toHaveCount(0);
    await openDetails(page, first.id);
    await page
      .locator(`[id="resultList${first.id}.note"]`)
      .fill("The mock instrument reports another patient; order checked.");
    await page.locator(`label[for="resultList${first.id}.isAccepted"]`).click();
    await expect(firstBox).toBeChecked();
    await page.getByRole("button", { name: "Save", exact: true }).click();

    await expect(firstBox).toHaveCount(0);
    const laterBox = page.locator(`[id="resultList${later.id}.isAccepted"]`);
    await expect(laterBox).not.toBeChecked();
    await expect.poll(() => savedValue(page, order, target.id)).toBe("1.10");
    expect((await readings()).map((row) => [row.id, row.readOnly])).toEqual([
      [later.id, false],
      [again.id, true],
    ]);
    await page.reload({ waitUntil: "domcontentloaded" });
    await showSample(page, order.accession);
    await expect(
      page
        .getByTestId(`result-row-${later.id}`)
        .getByText("1.2", { exact: true }),
    ).toBeVisible();
    await expect(laterBox).not.toBeChecked();
    await expect(
      page.getByText(/already holds a result\. Saving replaces it/).first(),
    ).toBeVisible();

    await openDetails(page, later.id);
    await page
      .locator(`[id="resultList${later.id}.note"]`)
      .fill("The later reading replaces the first.");
    await page.locator(`label[for="resultList${later.id}.isAccepted"]`).click();
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(laterBox).toHaveCount(0);
    await expect.poll(() => savedValue(page, order, target.id)).toBe("1.20");
    expect((await readings()).map((row) => [row.id, row.readOnly])).toEqual([
      [again.id, false],
    ]);
    await page.reload({ waitUntil: "domcontentloaded" });
    await showSample(page, order.accession);
    await expect(
      page
        .getByTestId(`result-row-${again.id}`)
        .getByText("1.1", { exact: true }),
    ).toBeVisible();
  });
});
