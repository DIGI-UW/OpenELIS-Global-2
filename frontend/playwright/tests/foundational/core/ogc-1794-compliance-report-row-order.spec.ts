import { randomInt } from "node:crypto";
import { readFile } from "node:fs/promises";
import type { Page } from "@playwright/test";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { test, expect } from "../../../helpers/test-base";
import { enterResults, validateResults } from "../../../helpers/seed-tat-data";
import { serverDateFormatter } from "../../../helpers/seed-vector-data";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1794: the Compliance Report lists an order's results in the lab's test
 * order, not in the order the database returns them, which follows when each
 * result was last saved. Four tests of one lab unit are ordered last first and
 * E. coli is released before the others, as on 260002CR; the Results table and
 * the printed report still read pH, Turbidity, Free residual chlorine, E. coli.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";
const suffix = () => Math.random().toString(36).slice(2, 7);

/** Releases the one result of this test, leaving the order's others waiting. */
async function releaseOnly(page: Page, labNo: string, testName: string) {
  const outcome = await page.evaluate(
    async ({ api, labNo, testName }) => {
      const headers = {
        "Content-Type": "application/json",
        Accept: "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const listed = await fetch(
        `${api}/rest/AccessionValidation?accessionNumber=${labNo}`,
        { credentials: "include", headers },
      );
      const body = await listed.json();
      const items: Array<{ testName?: string; isAccepted?: boolean }> =
        body.resultList || [];
      const chosen = items.filter((item) =>
        String(item.testName || "").startsWith(testName),
      );
      if (chosen.length !== 1) {
        return `${chosen.length} results of ${testName} wait`;
      }
      items.forEach((item) => {
        item.isAccepted = item === chosen[0];
      });
      const saved = await fetch(`${api}/rest/AccessionValidation`, {
        method: "POST",
        credentials: "include",
        headers,
        body: JSON.stringify(body),
      });
      return saved.ok ? "" : `release ${saved.status}`;
    },
    { api: API_PREFIX, labNo, testName },
  );
  expect(outcome, `${testName} is released on its own`).toBe("");
}

/**
 * An environmental order for these tests, in this order, with every result
 * entered; the first test named is released before the others.
 */
async function seedReleasedOrder(
  page: Page,
  testIds: string[],
  releasedFirst: string,
  run: string,
) {
  const types = await (
    await page.request.get(`${API_PREFIX}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === SAMPLE_TYPE,
  );
  expect(sampleType, "the fixture's environmental sample type").toBeTruthy();

  const fmt = await serverDateFormatter(page);
  const today = fmt(fmt.todayIso);
  const token = await page.evaluate(() => localStorage.getItem("CSRF") || "");
  const generated = await page.request.get(
    `${API_PREFIX}/rest/SampleEntryGenerateScanProvider`,
    { headers: { "X-CSRF-Token": token } },
  );
  const labNo = (JSON.parse(await generated.text()).body as string) || "";
  expect(labNo, "a lab number was generated").toMatch(/^[A-Za-z0-9-]+$/);

  const sampleXML =
    `<?xml version="1.0" encoding="utf-8"?><samples requiredBy=''>` +
    `<sample sampleID='1' typeId='${sampleType.id}' sampleItemId='' date='${today}' time='07:30' ` +
    `collector='' collectionConditions='' quantity='' uom='' receivedDate='${today}' receivedTime='08:10' ` +
    `tests='${testIds.join(",")}' testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId='' ` +
    `initialConditionIds='' storageLocationId='' storageLocationType='' storagePositionCoordinate='' ` +
    `gpsLatitude='' gpsLongitude='' gpsAccuracy='' gpsCaptureMethod='' container='' locationDetails='' ` +
    `labPerformedSampling='false' collectionLocationId='' qcType='' qcParentSampleIndex='' qcExpectedValue=''/></samples>`;
  const saved = await page.request.post(
    `${API_PREFIX}/rest/SamplePatientEntry`,
    {
      headers: { "X-CSRF-Token": token },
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
          newRequesterName: `PW1794 Water Authority ${run}`,
          modified: true,
          sampleId: "",
          environmentalFields: {
            workflowType: "environmental",
            samplingSiteName: `PW1794 site ${run}`,
            samplingSiteCode: `PW1794-${run}`,
            collectionMethod: "PW1794 grab sample",
          },
        },
        initialSampleConditionList: [],
        testSectionList: [],
      },
    },
  );
  expect(
    saved.ok(),
    `order saved: ${saved.status()} ${(await saved.text()).slice(0, 250)}`,
  ).toBeTruthy();
  await enterResults(page, labNo, "7.25");
  await releaseOnly(page, labNo, releasedFirst);
  await validateResults(page, labNo);
  return labNo;
}

async function pdfText(path: string) {
  const document = await getDocument({
    data: new Uint8Array(await readFile(path)),
    useSystemFonts: true,
  }).promise;
  try {
    let text = "";
    for (let index = 1; index <= document.numPages; index++) {
      const content = await (await document.getPage(index)).getTextContent();
      text += ` ${content.items.map((item) => ("str" in item ? item.str : "")).join(" ")}`;
    }
    return text.replace(/\s+/g, " ");
  } finally {
    await document.destroy();
  }
}

test.describe("OGC-1794: Compliance Report row order", () => {
  test("lists an order's results in the lab's test order on screen and in the printed report", async ({
    page,
  }, testInfo) => {
    test.setTimeout(300_000);
    await page.goto("/", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const run = suffix();
    const names = [
      `PW1794 pH ${run}`,
      `PW1794 Turbidity ${run}`,
      `PW1794 Free residual chlorine ${run}`,
      `PW1794 E. coli ${run}`,
    ];
    const seeded = await seedNumericTests(
      page,
      run,
      names.map((name, index) => ({
        name,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
        sortOrder: index + 1,
      })),
      { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
    );
    const labNo = await seedReleasedOrder(
      page,
      [...seeded].reverse().map((seededTest) => seededTest.id),
      names[3],
      run,
    );

    await page.goto("/LaporanHasil", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const searched = page.waitForResponse((response) =>
      response.url().includes(`/rest/complianceReport?`),
    );
    const field = page.locator("#filter-lab-number");
    await field.fill(labNo);
    await field.press("Enter");
    await searched;
    const row = page.getByRole("row").filter({ hasText: labNo });
    await expect(row).toBeVisible({ timeout: LONG_TIMEOUT });

    await row
      .getByRole("button", { name: /expand/i })
      .first()
      .click();
    const results = page.getByTestId("laporan-hasil-report-rows");
    await expect(results.locator("tbody tr")).toHaveCount(4, {
      timeout: LONG_TIMEOUT,
    });
    await expect(
      results.locator("tbody tr td:nth-child(2)"),
      "the Results table follows the test order",
    ).toHaveText(names);

    const downloaded = page.waitForEvent("download", { timeout: LONG_TIMEOUT });
    await row.getByRole("button", { name: "Generate PDF" }).click();
    const path = testInfo.outputPath("report.pdf");
    await (await downloaded).saveAs(path);
    const text = await pdfText(path);
    const first = names.map((name) => text.indexOf(name));
    const last = names.map((name) => text.lastIndexOf(name));
    expect(
      first.every((at) => at >= 0),
      "every test is printed",
    ).toBe(true);
    expect(first, "the tests requested are printed in the test order").toEqual(
      [...first].sort((a, b) => a - b),
    );
    expect(last, "the printed results follow the test order").toEqual(
      [...last].sort((a, b) => a - b),
    );
  });
});
