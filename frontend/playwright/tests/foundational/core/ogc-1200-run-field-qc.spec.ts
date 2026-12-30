import { randomInt } from "node:crypto";
import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { csrfToken } from "../../../helpers/api-session";
import { API, signIfAsked } from "../../../helpers/results-nce-ui";
import { seedVectorSite } from "../../../helpers/seed-vector-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  TIMEOUT_SCALE,
} from "../../../helpers/timeouts";

/**
 * OGC-1200 slice 10b (FR-C13): a field blank and a field duplicate entered
 * with an environmental order show in the QC block of the run their result
 * lands in, labelled with the order they came from. They keep the order's own
 * evaluation and never hold the run. A field duplicate saved before its
 * sample's value is judged again once that value is saved.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";

type LogbookRow = {
  analysisId: string;
  qcType?: string | null;
  runId?: number | null;
};

async function seedOrder(page: Page, run: string, testId: string) {
  const site = await seedVectorSite(page, {
    code: `PW1200F-${run}`,
    name: `PW1200F site ${run}`,
  });
  const types = await (
    await page.request.get(`${API}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === SAMPLE_TYPE,
  );
  expect(sampleType, "the fixture's environmental sample type").toBeTruthy();
  const { currentDate: today } = await (
    await page.request.get(`${API}/rest/SamplePatientEntry`)
  ).json();
  const headers = { "X-CSRF-Token": await csrfToken(page) };
  const labNo = JSON.parse(
    await (
      await page.request.get(`${API}/rest/SampleEntryGenerateScanProvider`, {
        headers,
      })
    ).text(),
  ).body as string;
  expect(labNo, "a lab number was generated").toBeTruthy();

  const sample = (id: number, qc: string) =>
    `<sample sampleID='${id}' typeId='${sampleType.id}' sampleItemId='' date='${today}' time='07:30' ` +
    `collector='' collectionConditions='' quantity='' uom='' receivedDate='${today}' receivedTime='08:10' ` +
    `tests='${testId}' testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId='' ` +
    `initialConditionIds='' storageLocationId='' storageLocationType='' storagePositionCoordinate='' ` +
    `gpsLatitude='' gpsLongitude='' gpsAccuracy='' gpsCaptureMethod='' container='' locationDetails='' ` +
    `labPerformedSampling='false' collectionLocationId='' ${qc}/>`;
  const sampleXML =
    `<?xml version="1.0" encoding="utf-8"?><samples requiredBy=''>` +
    sample(1, "qcType='' qcParentSampleIndex='' qcExpectedValue=''") +
    sample(2, "qcType='BLANK' qcParentSampleIndex='0' qcExpectedValue=''") +
    sample(3, "qcType='DUPLICATE' qcParentSampleIndex='0' qcExpectedValue=''") +
    `</samples>`;
  const saved = await page.request.post(`${API}/rest/SamplePatientEntry`, {
    headers,
    data: {
      orderEntryOnly: true,
      useReferral: false,
      rememberSiteAndRequester: false,
      referralItems: [],
      sampleTypes: null,
      patientUpdateStatus: "NO_ACTION",
      sampleXML,
      patientProperties: { patientPK: "", patientUpdateStatus: "NO_ACTION" },
      sampleOrderItems: {
        labNo,
        requestDate: today,
        receivedDateForDisplay: today,
        receivedTime: "08:10",
        priority: "ROUTINE",
        referringSiteId: "",
        providerId: "",
        programId: "",
        newRequesterName: `PW1200F Water Authority ${run}`,
        modified: true,
        sampleId: "",
        environmentalFields: {
          workflowType: "environmental",
          samplingSiteId: String(site.id),
          samplingSiteName: site.name,
          samplingSiteCode: site.code,
        },
      },
      initialSampleConditionList: [],
      testSectionList: [],
    },
  });
  expect(
    saved.ok(),
    `order saved: ${saved.status()} ${(await saved.text()).slice(0, 250)}`,
  ).toBeTruthy();
  return labNo;
}

async function logbookRows(page: Page, labNo: string) {
  const logbook = await (
    await page.request.get(
      `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(labNo)}`,
    )
  ).json();
  const rows = (logbook.testResult ?? []) as LogbookRow[];
  const byKind = (kind: string | null) =>
    rows.find((row) => (row.qcType || null) === kind) as LogbookRow;
  return {
    parent: byKind(null),
    blank: byKind("BLANK"),
    duplicate: byKind("DUPLICATE"),
  };
}

/** Saves one value in the row of that analysis on the Results page. */
async function enterResult(page: Page, analysisId: string, value: string) {
  const main = page.getByRole("main");
  const inputId = `#unifiedResultValue-${analysisId}-primary`;
  const input = main.locator(inputId);
  await expect(input).toBeVisible({ timeout: NAV_TIMEOUT });
  const edits = main.getByRole("button", { name: /^edit$/i });
  const saved = await edits.count();
  await input.fill(value);
  await main
    .getByRole("row")
    .filter({ has: page.locator(inputId) })
    .getByRole("button", { name: /^save$/i })
    .click({ timeout: LONG_TIMEOUT });
  await signIfAsked(page);
  await expect(edits).toHaveCount(saved + 1, { timeout: LONG_TIMEOUT });
  await expect(input).toBeHidden();
}

test("field blanks and duplicates show in their run's QC block and never hold it", async ({
  page,
}) => {
  test.setTimeout(300_000 * TIMEOUT_SCALE);
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = Math.random().toString(36).slice(2, 7);
  const [target] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `PW1200F Free chlorine ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );

  await test.step("The QC section sets the blank ceiling and RPD limit", async () => {
    await page.goto(
      `/MasterListsPage/TestCatalogEditor/${target.id}/qc-targets`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    await page
      .getByTestId("qc-policy-blank-limit")
      .fill("0.5", { timeout: NAV_TIMEOUT });
    await page.getByTestId("qc-policy-duplicate-limit").fill("10");
    await page.getByTestId("qc-targets-save").click();
    await expect(page.getByText("QC targets saved.")).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
  });

  const labNo = await seedOrder(page, run, target.id);
  const before = await logbookRows(page, labNo);
  expect(before.parent, "the client's sample").toBeTruthy();
  expect(before.blank, "the field blank").toBeTruthy();
  expect(before.duplicate, "the field duplicate").toBeTruthy();

  await test.step("The duplicate is saved before its sample, then the sample and the blank", async () => {
    await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await enterResult(page, before.duplicate.analysisId, "130");
    await enterResult(page, before.parent.analysisId, "100");
    await enterResult(page, before.blank.analysisId, "0.9");
  });

  const after = await logbookRows(page, labNo);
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
