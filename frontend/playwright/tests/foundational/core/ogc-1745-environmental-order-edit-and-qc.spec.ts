import { randomInt } from "node:crypto";
import { readFile } from "node:fs/promises";
import type { Page } from "@playwright/test";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { test, expect } from "../../../helpers/test-base";
import {
  createSampleOrder,
  enterResults,
} from "../../../helpers/seed-tat-data";
import { seedVectorSite } from "../../../helpers/seed-vector-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";
import {
  openValidationQueue,
  validateAndReleaseFirst,
} from "../../../helpers/validation-queue";

/**
 * OGC-1745: a test taken off an order and ordered again is a new test that
 * starts empty, not the cancelled one brought back with its old result. While
 * editing an order or preparing its samples, a sample already saved on it
 * cannot be removed (the server keeps it, so Remove only hid it until the next
 * load, and on Prepare Samples it blanked the page). A QC sample is the
 * laboratory's check on its run: the client's compliance report and the
 * Compliance Dashboard judge only the client's own samples, so a spiked
 * control above the limit does not make the client's water non-compliant.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";
const SAVED_SAMPLE =
  "This sample is saved on the order and cannot be removed here";
const password = process.env.TEST_PASS || "adminADMIN!";
const suffix = () => Math.random().toString(36).slice(2, 7);

type Seeded = {
  run: string;
  labNo: string;
  testName: string;
  otherTestName?: string;
  standardId?: string;
};

async function csrf(page: Page) {
  return page.evaluate(() => localStorage.getItem("CSRF") || "");
}

async function seedTests(page: Page, run: string, labels: string[]) {
  return seedNumericTests(
    page,
    run,
    labels.map((label) => ({
      name: `PW1745 ${label} ${run}`,
      loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
    })),
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );
}

/** A standard whose only limit is the seeded test at 10 or below. */
async function seedStandard(page: Page, run: string, testId: string) {
  const headers = { "X-CSRF-Token": await csrf(page) };
  const created = await page.request.post(
    `${API_PREFIX}/rest/compliance/standards`,
    {
      headers,
      data: {
        name: `PW1745 standard ${run}`,
        issuingBody: "Playwright Ministry",
        regulationNumber: `PW1745-${run}`,
        version: "1",
        countryRegion: "Test",
        status: "ACTIVE",
        effectiveDate: "2026-01-01",
        sampleTypes: [SAMPLE_TYPE],
      },
    },
  );
  expect(created.ok(), "standard created").toBeTruthy();
  const standard = await created.json();
  const group = await page.request.post(
    `${API_PREFIX}/rest/compliance/standards/${standard.id}/parameter-groups`,
    { headers, data: { name: "Metals", sortOrder: 1, isMandatory: true } },
  );
  expect(group.ok(), "parameter group created").toBeTruthy();
  const limit = await page.request.post(
    `${API_PREFIX}/rest/compliance/thresholds`,
    {
      headers,
      data: {
        group: { id: String((await group.json()).id) },
        test: { id: testId },
        parameterCode: `PW1745-${run}`,
        displayName: `PW1745 Lead ${run}`,
        thresholdType: "MAXIMUM",
        maxValue: 10,
        units: "ug/L",
        isMandatory: false,
      },
    },
  );
  expect(limit.ok(), "limit created").toBeTruthy();
  return String(standard.id);
}

/**
 * An environmental order at a sampling site with one sample of the seeded
 * Lead test (and a pH test when asked), and with a Control QC sample of the
 * Lead test when asked.
 */
async function seedOrder(
  page: Page,
  { withControl, withPh }: { withControl: boolean; withPh: boolean },
): Promise<Seeded> {
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const [seeded, ph] = await seedTests(
    page,
    run,
    withPh ? ["Lead", "pH"] : ["Lead"],
  );
  const standardId = withControl
    ? await seedStandard(page, run, seeded.id)
    : undefined;
  const site = await seedVectorSite(page, {
    code: `PW1745-${run}`,
    name: `PW1745 site ${run}`,
  });
  const types = await (
    await page.request.get(`${API_PREFIX}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === SAMPLE_TYPE,
  );
  expect(sampleType, "the fixture's environmental sample type").toBeTruthy();

  const { currentDate: today } = await (
    await page.request.get(`${API_PREFIX}/rest/SamplePatientEntry`)
  ).json();
  expect(today, "the server's date for the order").toBeTruthy();
  const token = await csrf(page);
  const generated = await page.request.get(
    `${API_PREFIX}/rest/SampleEntryGenerateScanProvider`,
    { headers: { "X-CSRF-Token": token } },
  );
  const labNo = (JSON.parse(await generated.text()).body as string) || "";
  expect(labNo, "a lab number was generated").toBeTruthy();

  const sample = (id: number, tests: string, qc: string) =>
    `<sample sampleID='${id}' typeId='${sampleType.id}' sampleItemId='' date='${today}' time='07:30' ` +
    `collector='' collectionConditions='' quantity='' uom='' receivedDate='${today}' receivedTime='08:10' ` +
    `tests='${tests}' testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId='' ` +
    `initialConditionIds='' storageLocationId='' storageLocationType='' storagePositionCoordinate='' ` +
    `gpsLatitude='' gpsLongitude='' gpsAccuracy='' gpsCaptureMethod='' container='' locationDetails='' ` +
    `labPerformedSampling='false' collectionLocationId='' ${qc}/>`;
  const sampleXML =
    `<?xml version="1.0" encoding="utf-8"?><samples requiredBy=''>` +
    sample(
      1,
      ph ? `${seeded.id},${ph.id}` : seeded.id,
      "qcType='' qcParentSampleIndex='' qcExpectedValue=''",
    ) +
    (withControl
      ? sample(
          2,
          seeded.id,
          "qcType='CONTROL' qcParentSampleIndex='0' qcExpectedValue='50'",
        )
      : "") +
    `</samples>`;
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
          newRequesterName: `PW1745 Water Authority ${run}`,
          modified: true,
          sampleId: "",
          environmentalFields: {
            workflowType: "environmental",
            samplingSiteId: String(site.id),
            samplingSiteName: site.name,
            samplingSiteCode: site.code,
            ...(standardId
              ? { complianceStandards: JSON.stringify([standardId]) }
              : {}),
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
  return {
    run,
    labNo,
    testName: seeded.name,
    otherTestName: ph?.name,
    standardId,
  };
}

/** Opens a saved order on the environmental Enter Order page. */
async function openOrder(page: Page, labNo: string) {
  await page.goto(
    `/order/environmental/enter?order=${encodeURIComponent(labNo)}`,
    { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
  );
  const firstRow = page.locator("tr.env-manifest-row").first();
  await expect(
    firstRow.getByRole("button", { name: /Tests & Panels/ }),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  return firstRow;
}

async function toggleTest(page: Page, testName: string) {
  const firstRow = page.locator("tr.env-manifest-row").first();
  const picker = page.getByRole("checkbox", { name: testName, exact: true });
  if (!(await picker.isVisible())) {
    await firstRow.getByRole("button", { name: /Tests & Panels/ }).click();
  }
  await expect(picker).toBeVisible({ timeout: UI_TIMEOUT });
  await page
    .locator("label")
    .filter({ hasText: new RegExp(`^${testName}$`) })
    .first()
    .click();
}

async function saveOrder(page: Page) {
  await page.getByRole("button", { name: "Save", exact: true }).click();
}

async function expectSaved(page: Page, labNo: string) {
  await expect(
    page
      .locator(".cds--toast-notification, .cds--inline-notification")
      .filter({ hasText: `Order ${labNo} saved` })
      .first(),
  ).toBeVisible({ timeout: LONG_TIMEOUT });
}

const esigEnabled = async (page: Page) => {
  const response = await page.request.get(`${API_PREFIX}/rest/esig/enabled`);
  if (!response.ok()) {
    return true;
  }
  return ((await response.json()) as { enabled?: boolean }).enabled === true;
};

async function signIfAsked(page: Page) {
  if (!(await esigEnabled(page))) {
    return;
  }
  const dialog = page.getByRole("dialog");
  const passwordInput = dialog.locator('input[type="password"]');
  await expect(passwordInput).toBeVisible({ timeout: UI_TIMEOUT });
  const acknowledgement = dialog.locator(
    'label[for="certification-acknowledgement"]',
  );
  if (await acknowledgement.isVisible()) {
    await acknowledgement.click();
    await passwordInput.fill(password);
    await dialog.getByRole("button", { name: /certify|continue/i }).click();
    await expect(passwordInput).toBeVisible({ timeout: UI_TIMEOUT });
  }
  await passwordInput.fill(password);
  await dialog.getByRole("button", { name: /^sign/i }).click();
  await expect(dialog).toBeHidden({ timeout: LONG_TIMEOUT });
}

/** The analyses waiting for a result, the QC ones marked with their type. */
async function waitingAnalyses(page: Page, labNo: string) {
  const logbook = await (
    await page.request.get(
      `${API_PREFIX}/rest/LogbookResults?labNumber=${encodeURIComponent(labNo)}`,
    )
  ).json();
  return (logbook.testResult ?? []) as {
    analysisId: string;
    qcType?: string;
  }[];
}

/**
 * Enters one result on the Results page, in the row of that analysis. A saved
 * row trades its input for the stored value and an Edit button.
 */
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

async function reportText(path: string) {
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

test.describe("OGC-1745 environmental order edits and QC samples", () => {
  test("a test taken off the order and ordered again starts with no result", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const order = await seedOrder(page, { withControl: false, withPh: true });
    await enterResults(page, order.labNo, "7.5");

    await openOrder(page, order.labNo);
    await toggleTest(page, order.testName);
    await saveOrder(page);
    const reason = page
      .getByRole("dialog")
      .filter({ hasText: "Remove a test that has results" });
    await expect(reason).toBeVisible({ timeout: LONG_TIMEOUT });
    await reason
      .locator("#cancel-test-reason")
      .selectOption({ label: "Duplicate order" });
    await reason.getByRole("button", { name: "Remove test" }).click();
    await expectSaved(page, order.labNo);

    await openOrder(page, order.labNo);
    await toggleTest(page, order.testName);
    await saveOrder(page);
    await expectSaved(page, order.labNo);

    await page.goto(
      `/Results?accessionNumber=${encodeURIComponent(order.labNo)}`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    const main = page.getByRole("main");
    const lead = main.getByRole("textbox", {
      name: `Result for ${order.testName}(${SAMPLE_TYPE})`,
    });
    await expect(lead).toHaveCount(1, { timeout: NAV_TIMEOUT });
    await expect(
      lead,
      "the test ordered again is new; the cancelled 7.5 stays with the cancelled test",
    ).toHaveValue("");
    await expect(
      main
        .getByRole("row")
        .filter({ hasText: order.otherTestName as string })
        .filter({ hasText: "7.50" }),
      "the test that stayed on the order keeps its result",
    ).toHaveCount(1);
  });

  test("Prepare Samples on a clinical order keeps a saved sample and removes one added there", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const labNo = await createSampleOrder(page, {});
    expect(labNo, "the clinical order was saved").not.toBe("");
    await page.goto(
      `/order/clinical/collect?labNumber=${encodeURIComponent(labNo)}`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    const removes = page.locator(".remove-link");
    const referOutRow = page
      .getByRole("row")
      .filter({ hasText: `${labNo}-1` })
      .filter({ has: page.getByRole("button", { name: "Refer Out" }) });
    await expect(removes).toHaveCount(1, { timeout: NAV_TIMEOUT });
    await expect(referOutRow).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(removes.first()).toHaveAttribute("aria-disabled", "true");
    await expect(removes.first()).toHaveAttribute("title", SAVED_SAMPLE);
    await removes.first().dispatchEvent("click");
    await expect(removes, "the saved sample stays on the page").toHaveCount(1);
    await expect(referOutRow).toBeVisible();

    await page.getByRole("button", { name: "Add Sample", exact: true }).click();
    await expect(removes).toHaveCount(2, { timeout: UI_TIMEOUT });
    const added = removes.nth(1);
    await expect(added).not.toHaveAttribute("aria-disabled", "true");
    await expect(added).not.toHaveAttribute("title", SAVED_SAMPLE);
    await added.click();
    await expect(removes).toHaveCount(1, { timeout: UI_TIMEOUT });
    await expect(referOutRow, "the page still renders").toBeVisible();
  });

  test("Prepare Samples puts a test on a new sample, and a panel on it with the panel's own tests", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    await page.goto("/", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const types = await (
      await page.request.get(`${API_PREFIX}/rest/user-sample-types`)
    ).json();
    const serum = types.find((type: { id: string }) => type.id === "2");
    expect(serum, "the clinical sample type the order uses").toBeTruthy();
    const catalog = await (
      await page.request.get(
        `${API_PREFIX}/rest/sample-type-tests?sampleType=2`,
      )
    ).json();
    const panel = (
      catalog.panels as { id: string; name: string; testIds: string }[]
    ).find((candidate) => candidate.testIds);
    expect(panel, `a panel with tests on ${serum.value}`).toBeTruthy();
    const memberIds = panel!.testIds.split(",");
    const member = (catalog.tests as { id: string; name: string }[]).find(
      (test) => test.id === memberIds[0],
    );
    const labNo = await createSampleOrder(page, {
      testIds: panel!.testIds,
      panelIds: panel!.id,
    });
    expect(labNo, "the clinical order was saved").not.toBe("");

    await page.goto(
      `/order/clinical/collect?labNumber=${encodeURIComponent(labNo)}`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    const removes = page.locator(".remove-link");
    await expect(removes).toHaveCount(1, { timeout: NAV_TIMEOUT });
    const requested = page.locator(".requested-tests-section tbody tr");
    const panelRow = requested.filter({ hasText: panel!.name }).filter({
      hasText: "Panel",
    });
    const memberRow = requested
      .filter({ hasText: member!.name })
      .filter({ hasNotText: panel!.name })
      .first();
    const dialog = page.getByRole("dialog").filter({
      has: page.getByRole("button", { name: "Assign Tests" }),
    });

    await memberRow.getByText(`+ ${serum.value}`).click();
    await dialog
      .locator("label")
      .filter({ hasText: "Create new sample" })
      .click();
    await dialog.getByRole("button", { name: "Assign Tests" }).click();
    await expect(removes, "a new sample holds the test").toHaveCount(2, {
      timeout: UI_TIMEOUT,
    });

    await panelRow.getByText(`+ ${serum.value}`).click();
    await expect(
      dialog.getByText(`Add to Sample 1 (${serum.value})`),
      "each existing sample is named",
    ).toBeVisible({ timeout: UI_TIMEOUT });
    const memberTests = page.waitForResponse((response) =>
      response.url().includes("/rest/sample-type-tests?sampleType=2"),
    );
    await dialog
      .locator("label")
      .filter({ hasText: `Add to Sample 2 (${serum.value})` })
      .click();
    await dialog.getByRole("button", { name: "Assign Tests" }).click();
    await memberTests;
    await expect(
      panelRow.getByText(`${serum.value} (Sample 2)`),
      "the panel is on the second sample",
    ).toBeVisible({ timeout: UI_TIMEOUT });

    const server = await (
      await page.request.get(`${API_PREFIX}/rest/server-time`)
    ).json();
    const [year, month, day] = server.date.split("-");
    const collectionDate = page.locator("#collectionDate-0");
    const dayFirst =
      (await collectionDate.getAttribute("placeholder")) === "dd/mm/yyyy";
    await collectionDate.fill(
      dayFirst ? `${day}/${month}/${year}` : `${month}/${day}/${year}`,
    );
    await page.keyboard.press("Escape");
    await page.locator("#collectionTime-0").fill("00:05");
    await page.keyboard.press("Tab");
    await expect(
      page.getByRole("button", { name: "Save and next" }),
      "the order's first tube is now complete",
    ).toBeEnabled({ timeout: UI_TIMEOUT });

    const saved = page.waitForRequest(
      (request) =>
        request.method() === "POST" &&
        request.url().includes("/rest/SamplePatientEntry"),
    );
    await page.getByRole("button", { name: "Save and next" }).click();
    const xml = JSON.parse((await saved).postData() || "{}").sampleXML || "";
    const added = [...xml.matchAll(/<sample [^>]*\/>/g)][1]?.[0] || "";
    expect(added, "the new sample orders the panel's own tests").toContain(
      `tests='${panel!.testIds}'`,
    );
    expect(added, "the new sample carries the panel").toContain(
      `panels='${panel!.id}'`,
    );
    expect(added, "the new sample has no unit").toContain("uom=''");
    await expect(page, "the save went through").toHaveURL(
      /\/order\/clinical\/qa/,
      { timeout: LONG_TIMEOUT },
    );
  });

  test("a saved sample cannot be removed, and a QC control is not judged as the client's water", async ({
    page,
  }, testInfo) => {
    test.setTimeout(300_000);
    const order = await seedOrder(page, { withControl: true, withPh: false });
    const standardId = order.standardId as string;

    try {
      await openOrder(page, order.labNo);
      const savedRemoves = page.getByRole("button", {
        name: SAVED_SAMPLE,
        exact: true,
      });
      await expect(savedRemoves).toHaveCount(2, { timeout: UI_TIMEOUT });
      for (const button of await savedRemoves.all()) {
        await expect(button).toBeDisabled();
        await expect(button).toHaveAttribute("title", SAVED_SAMPLE);
      }
      const rows = page.locator("tr.env-manifest-row");
      await page.getByRole("button", { name: "+ Add sample row" }).click();
      await expect(rows).toHaveCount(3, { timeout: UI_TIMEOUT });
      const newRemove = page.getByRole("button", {
        name: "Remove Sample",
        exact: true,
      });
      await expect(newRemove).toBeEnabled();
      await newRemove.click();
      await expect(rows).toHaveCount(2, { timeout: UI_TIMEOUT });

      const waiting = await waitingAnalyses(page, order.labNo);
      const control = waiting.find((item) => item.qcType === "CONTROL");
      const field = waiting.find((item) => !item.qcType);
      expect(control, "the control's test waits for a result").toBeTruthy();
      expect(field, "the client's test waits for a result").toBeTruthy();
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(order.labNo)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      await enterResult(page, field!.analysisId, "0.5");
      await enterResult(page, control!.analysisId, "50");

      await openValidationQueue(page, order.labNo);
      await validateAndReleaseFirst(page);

      await page.goto("/LaporanHasil", {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      const searched = page.waitForResponse((response) =>
        response.url().includes(`/rest/complianceReport?`),
      );
      await page.locator("#filter-lab-number").fill(order.labNo);
      await page.locator("#filter-lab-number").press("Enter");
      await searched;
      const reportRow = page.getByRole("row").filter({ hasText: order.labNo });
      await expect(reportRow).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(reportRow).toContainText("Compliant");
      await expect(reportRow).not.toContainText("Non-Compliant");

      const downloaded = page.waitForEvent("download", {
        timeout: LONG_TIMEOUT,
      });
      await reportRow.getByRole("button", { name: "Generate PDF" }).click();
      const path = testInfo.outputPath("ogc-1745-report.pdf");
      await (await downloaded).saveAs(path);
      await testInfo.attach("ogc-1745-report.pdf", {
        path,
        contentType: "application/pdf",
      });
      const text = await reportText(path);
      expect(text).toContain(
        `Compliant, for the 1 parameter assessed against PW1745 standard ${order.run}`,
      );
      expect(text, "the control is not printed as a client sample").not.toMatch(
        /\b50 ug\/L\b/,
      );

      const day = (offset: number) =>
        new Date(Date.now() + offset * 86_400_000).toISOString().slice(0, 10);
      const exceedances = await (
        await page.request.get(
          `${API_PREFIX}/rest/compliance/dashboard/exceedances?standardId=${standardId}` +
            `&startDate=${day(-2)}&endDate=${day(2)}&page=0&size=50`,
        )
      ).json();
      expect(
        (exceedances.items ?? []).filter(
          (item: { labNumber: string }) => item.labNumber === order.labNo,
        ),
        "the dashboard lists no exceedance for the control",
      ).toEqual([]);
    } finally {
      await page.request.post(
        `${API_PREFIX}/rest/compliance/standards/${standardId}/archive`,
        { headers: { "X-CSRF-Token": await csrf(page) } },
      );
    }
  });
});
