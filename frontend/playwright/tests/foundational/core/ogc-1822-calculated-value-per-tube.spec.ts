import { Locator, Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { isSettingOn, setSetting } from "../../../fixtures/esig-admin";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1822: a Calculated Value rule kept one stored calculation per order.
 * With two tubes of one sample type, the second tube's input replaced the
 * first tube's and the value went on whichever tube was found first, so a
 * tube showed the other tube's value and the other tube showed none. Each
 * tube now gets the value calculated from its own input, and correcting
 * one tube's input changes only that tube's value.
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";
const ESIG_SETTING = "electronicSignatureEnabled";

interface NumericTest {
  testId: string;
  componentId: string;
  name: string;
}

interface WorklistRow {
  tube: string;
  analysisId: string;
  testName: string;
  resultValue: string;
}

async function createNumericTest(
  page: Page,
  label: string,
  stamp: string,
): Promise<NumericTest> {
  const name = `OGC1822 ${label} ${stamp}`;
  const result = await page.evaluate(
    async ({ catalog, name, code, sampleTypeId }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const labUnits = await (
        await fetch(`${catalog}/lab-units`, { credentials: "include", headers })
      ).json();
      const created = await fetch(`${catalog}/tests`, {
        method: "POST",
        credentials: "include",
        headers,
        body: JSON.stringify({
          name,
          reportingName: name,
          code,
          labUnitId: Array.isArray(labUnits) && labUnits[0]?.id,
          sampleTypeIds: [sampleTypeId],
          domain: "CLINICAL",
          orderable: true,
        }),
      });
      if (!created.ok) {
        return { error: `create ${created.status}: ${await created.text()}` };
      }
      const testId = (await created.json()).testId as string;
      const configured = await fetch(
        `${catalog}/tests/${testId}/sample-results`,
        {
          method: "PUT",
          credentials: "include",
          headers,
          body: JSON.stringify({
            testId,
            components: [
              {
                code: "PRIMARY",
                label: name,
                displayOrder: 0,
                resultType: "N",
                isPrimary: true,
                showOnReport: true,
                interpretations: [],
                options: [],
              },
            ],
          }),
        },
      );
      if (!configured.ok) {
        return { error: `sample-results ${configured.status}` };
      }
      const componentId = (await configured.json()).components[0].id as string;
      const activated = await fetch(`${catalog}/tests/${testId}/activate`, {
        method: "POST",
        credentials: "include",
        headers,
        body: "{}",
      });
      if (!activated.ok) {
        return { error: `activate ${activated.status}` };
      }
      return { testId, componentId };
    },
    {
      catalog: CATALOG,
      name,
      code: `T1822${label}${stamp}`,
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    },
  );
  expect(result.error, `test ${label} setup must succeed`).toBeUndefined();
  return {
    testId: result.testId as string,
    componentId: result.componentId as string,
    name,
  };
}

/** Saves an active rule writing `writes` as `reads` × 2 and returns its id. */
async function createDoublingRule(
  page: Page,
  name: string,
  writes: NumericTest,
  reads: NumericTest,
): Promise<number> {
  const outcome = await page.evaluate(
    async ({ api, body }) => {
      const res = await fetch(`${api}/rest/test-calculation`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        },
        body: JSON.stringify(body),
      });
      if (!res.ok) {
        return { error: `rule ${res.status}: ${await res.text()}` };
      }
      const rules = await (
        await fetch(`${api}/rest/test-calculations`, { credentials: "include" })
      ).json();
      return {
        id: rules.find((r: { name: string }) => r.name === body.name)?.id,
      };
    },
    {
      api: API,
      body: {
        name,
        testId: Number(writes.testId),
        componentId: writes.componentId,
        sampleId: Number(SERUM_SAMPLE_TYPE_ID),
        active: true,
        toggled: true,
        note: "",
        result: "",
        operations: [
          {
            order: 0,
            type: "TEST_RESULT",
            value: reads.testId,
            sampleId: Number(SERUM_SAMPLE_TYPE_ID),
            componentId: reads.componentId,
          },
          { order: 1, type: "MATH_FUNCTION", value: "*" },
          { order: 2, type: "INTEGER", value: "2" },
        ],
      },
    },
  );
  expect(outcome.error, "the rule must save").toBeUndefined();
  expect(outcome.id, "the saved rule must be listed").toBeTruthy();
  return Number(outcome.id);
}

async function deactivate(page: Page, id: number) {
  await page.evaluate(
    async ({ api, id }) => {
      await fetch(`${api}/rest/deactivate-test-calculation/${id}`, {
        method: "POST",
        credentials: "include",
        headers: { "X-CSRF-Token": localStorage.getItem("CSRF") || "" },
      });
    },
    { api: API, id },
  );
}

/** The order's rows as the Results page loads them, with each row's tube. */
async function worklist(page: Page, accession: string): Promise<WorklistRow[]> {
  return page.evaluate(
    async ({ api, accession }) => {
      const params = new URLSearchParams({
        labNumber: accession,
        doRange: "false",
        finished: "true",
      });
      const res = await fetch(`${api}/rest/LogbookResults?${params}`, {
        credentials: "include",
      });
      const body = await res.json();
      return (body.testResult || []).map(
        (r: Record<string, string | number | null>) => ({
          tube: String(r.sampleItemExternalId),
          analysisId: String(r.analysisId),
          testName: String(r.testName),
          resultValue: r.resultValue == null ? "" : String(r.resultValue),
        }),
      );
    },
    { api: API, accession },
  );
}

function onTube(
  rows: WorklistRow[],
  accession: string,
  tube: number,
  t: NumericTest,
): WorklistRow {
  const row = rows.find(
    (r) => r.tube === `${accession}-${tube}` && r.testName.startsWith(t.name),
  );
  expect(row, `${t.name} is ordered on tube ${tube}`).toBeTruthy();
  return row as WorklistRow;
}

test.describe("OGC-1822 calculated value per tube", () => {
  let esigWasOn = false;
  let ruleId: number | undefined;

  test.beforeEach(async ({ page }) => {
    esigWasOn = await isSettingOn(page, ESIG_SETTING);
    if (esigWasOn) {
      await setSetting(page, ESIG_SETTING, false);
    }
  });

  test.afterEach(async ({ page }) => {
    if (ruleId !== undefined) {
      await deactivate(page, ruleId);
    }
    if (esigWasOn) {
      await setSetting(page, ESIG_SETTING, true);
    }
  });

  test("each tube of a sample type gets the value calculated from its own input", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    await page.goto("/", { waitUntil: "domcontentloaded" });
    const stamp = Date.now().toString().slice(-8);
    const source = await createNumericTest(page, "Src", stamp);
    const derived = await createNumericTest(page, "Calc", stamp);
    ruleId = await createDoublingRule(
      page,
      `OGC1822 calc from src ${stamp}`,
      derived,
      source,
    );

    const accession = await createSampleOrder(page, {
      labNo: "",
      receivedDate: "",
      receivedTime: "",
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
      testIds: `${source.testId},${derived.testId}`,
      tubes: 2,
    });
    expect(accession, "the order must exist").toBeTruthy();
    const ordered = await worklist(page, accession);
    const sourceOn = [1, 2].map((tube) =>
      onTube(ordered, accession, tube, source),
    );
    [1, 2].forEach((tube) => onTube(ordered, accession, tube, derived));

    const rowsFor = (t: NumericTest) =>
      page.getByRole("main").getByRole("row").filter({ hasText: t.name });
    const openResults = async () => {
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded" },
      );
      await expect(rowsFor(source)).toHaveCount(2, { timeout: NAV_TIMEOUT });
    };
    const saveRow = async (row: Locator, analysisId: string, value: string) => {
      const input = row.locator(`#unifiedResultValue-${analysisId}-primary`);
      await expect(input, "the row is the tube's own analysis").toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await input.fill(value);
      const saved = page.waitForResponse(
        (r) =>
          r
            .url()
            .includes(`/rest/results-entry/analysis/${analysisId}/result`) &&
          r.request().method() === "POST",
      );
      await row.getByRole("button", { name: /^save$/i }).click();
      await saved;
      await expect(row.getByRole("button", { name: /^edit$/i })).toBeVisible({
        timeout: UI_TIMEOUT,
      });
    };
    const expectShown = async (first: string, second: string) => {
      await openResults();
      const resultHeader = page
        .getByRole("main")
        .getByRole("columnheader")
        .filter({ hasText: /^Result$/ });
      const resultColumn = await resultHeader.evaluate(
        (th) => (th as HTMLTableCellElement).cellIndex,
      );
      await expect(
        rowsFor(derived).nth(0).getByRole("cell").nth(resultColumn),
      ).toHaveText(new RegExp(`^\\s*${first}\\s*$`));
      await expect(
        rowsFor(derived).nth(1).getByRole("cell").nth(resultColumn),
      ).toHaveText(new RegExp(`^\\s*${second}\\s*$`));
      const stored = await worklist(page, accession);
      expect(onTube(stored, accession, 1, derived).resultValue).toBe(first);
      expect(onTube(stored, accession, 2, derived).resultValue).toBe(second);
    };

    await test.step("Results: each tube's input gives that tube its own value", async () => {
      await openResults();
      await saveRow(rowsFor(source).nth(0), sourceOn[0].analysisId, "21");
      await saveRow(rowsFor(source).nth(1), sourceOn[1].analysisId, "30");
      await expectShown("42", "60");
    });

    await test.step("Results: correcting tube 1 changes only tube 1's value", async () => {
      const row = rowsFor(source).nth(0);
      await row.getByRole("button", { name: /^edit$/i }).click();
      await saveRow(row, sourceOn[0].analysisId, "25");
      await expectShown("50", "60");
    });
  });
});
