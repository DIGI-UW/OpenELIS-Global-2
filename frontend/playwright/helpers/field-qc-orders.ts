import { randomInt } from "node:crypto";
import { expect, type Page } from "@playwright/test";
import { seedNumericTests } from "./analyzer-catalog-api";
import { csrfToken } from "./api-session";
import { API, signIfAsked } from "./results-nce-ui";
import { seedVectorSite } from "./seed-vector-data";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "./timeouts";

/**
 * Environmental orders that carry a field blank and a field duplicate
 * (OGC-1200), for the specs that follow field QC from result entry to
 * validation.
 */

export const FIELD_QC_SAMPLE_TYPE = "Synthetic Drinking Water";

export type FieldQcRow = {
  analysisId: string;
  qcType?: string | null;
  runId?: number | null;
};

/**
 * A numeric test on the field QC sample type, with the blank ceiling and the
 * duplicate RPD limit saved through the test's QC section.
 */
export async function seedFieldQcTest(
  page: Page,
  run: string,
  name: string,
  limits: { blank: string; duplicate: string },
): Promise<{ id: string }> {
  const [target] = await seedNumericTests(
    page,
    run,
    [{ name, loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}` }],
    { testSection: "Biochemistry", sampleType: FIELD_QC_SAMPLE_TYPE },
  );
  await page.goto(
    `/MasterListsPage/TestCatalogEditor/${target.id}/qc-targets`,
    {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    },
  );
  await page
    .getByTestId("qc-policy-blank-limit")
    .fill(limits.blank, { timeout: NAV_TIMEOUT });
  await page.getByTestId("qc-policy-duplicate-limit").fill(limits.duplicate);
  await page.getByTestId("qc-targets-save").click();
  await expect(page.getByText("QC targets saved.")).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
  return target;
}

/**
 * Saves an environmental order for one test: the client's sample, a field
 * blank and a field duplicate of it, the way the order form posts them.
 */
export async function seedFieldQcOrder(
  page: Page,
  run: string,
  testId: string,
): Promise<string> {
  const site = await seedVectorSite(page, {
    code: `PW1200F-${run}`,
    name: `PW1200F site ${run}`,
  });
  const types = await (
    await page.request.get(`${API}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === FIELD_QC_SAMPLE_TYPE,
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

/** The order's client, blank and duplicate rows on result entry. */
export async function fieldQcRows(page: Page, labNo: string) {
  const logbook = await (
    await page.request.get(
      `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(labNo)}`,
    )
  ).json();
  const rows = (logbook.testResult ?? []) as FieldQcRow[];
  const byKind = (kind: string | null) =>
    rows.find((row) => (row.qcType || null) === kind) as FieldQcRow;
  return {
    parent: byKind(null),
    blank: byKind("BLANK"),
    duplicate: byKind("DUPLICATE"),
  };
}

/** Saves one value in the row of that analysis on the open Results page. */
export async function enterFieldQcResult(
  page: Page,
  analysisId: string,
  value: string,
) {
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
