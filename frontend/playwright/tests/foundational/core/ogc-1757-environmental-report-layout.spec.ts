import { randomInt } from "node:crypto";
import { readFile } from "node:fs/promises";
import type { Page, TestInfo } from "@playwright/test";
import { getDocument, OPS } from "pdfjs-dist/legacy/build/pdf.mjs";
import { isSettingOn, setSetting } from "../../../fixtures/esig-admin";
import { API_PREFIX } from "../../../helpers/admin-ui";
import { seedNumericTests } from "../../../helpers/analyzer-catalog-api";
import { psql, SCHEMA } from "../../../helpers/db-container";
import { test, expect } from "../../../helpers/test-base";
import { enterResults } from "../../../helpers/seed-tat-data";
import { serverDateFormatter } from "../../../helpers/seed-vector-data";
import { LONG_TIMEOUT, NAV_TIMEOUT } from "../../../helpers/timeouts";
import {
  openFirstWaiting,
  openValidationQueue,
} from "../../../helpers/validation-queue";

/**
 * OGC-1757: one environmental test results report for every site. An order
 * with released results prints its order information and only the collection
 * conditions that were filled in. The site picks, in Admin > Report
 * Management, whether the results print as a Table (boxed grids, the
 * default) or a List (ruled headings, no boxes); a report reissued as an
 * amendment in the List heads its amendment notice like every other section.
 */

const SAMPLE_TYPE = "Synthetic Drinking Water";
const LAYOUT = "envReportResultsLayout";
/**
 * A report can be reissued only once the order counts as issued: its first
 * print is archived only after a validator signed the release, which the
 * Validation page asks for when e-signatures are on.
 */
const ESIG = "electronicSignatureEnabled";
const USERNAME = process.env.TEST_USER || "admin";
const PASSWORD = process.env.TEST_PASS || "adminADMIN!";
const suffix = () => Math.random().toString(36).slice(2, 7);

type Seeded = { labNo: string; testName: string; run: string };

async function csrf(page: Page) {
  return page.evaluate(() => localStorage.getItem("CSRF") || "");
}

/** Signs the open e-signature dialog as the test user, certifying first when asked. */
async function sign(page: Page) {
  const dialog = page.getByRole("dialog");
  const acknowledgement = dialog.locator(
    'label[for="certification-acknowledgement"]',
  );
  const password = dialog.locator("#signature-password");
  await expect(acknowledgement.or(password)).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
  if (await acknowledgement.isVisible()) {
    await acknowledgement.click();
    await dialog.locator("#certification-password").fill(PASSWORD);
    await dialog.getByRole("button", { name: /certify/i }).click();
    await expect(password).toBeVisible({ timeout: LONG_TIMEOUT });
  }
  const username = dialog.locator("#signature-username");
  if ((await username.isVisible()) && !(await username.inputValue()).trim()) {
    await username.fill(USERNAME);
  }
  await password.fill(PASSWORD);
  await dialog.getByRole("button", { name: /^sign$/i }).click();
  await expect(dialog).toBeHidden({ timeout: LONG_TIMEOUT });
}

/** Validates and releases the order's result on the Validation page, signed. */
async function releaseSigned(page: Page, labNo: string) {
  await openValidationQueue(page, labNo);
  await openFirstWaiting(page);
  const reread = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/AccessionValidation?") &&
      response.request().method() === "GET",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("button", { name: "Validate & release" })
    .first()
    .click();
  await sign(page);
  await reread;
}

/** Enters the order's one result on the Results page and signs the save. */
async function enterResultSigned(page: Page, labNo: string, value: string) {
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const main = page.getByRole("main");
  const field = main.locator('input[id^="unifiedResultValue-"]');
  await expect(field).toHaveCount(1, { timeout: NAV_TIMEOUT });
  await field.fill(value);
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/results-entry/analysis/") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await main
    .getByRole("button", { name: /^save$/i })
    .first()
    .click();
  await sign(page);
  expect((await saved).status(), "the result is saved").toBe(200);
  await expect(field).toHaveCount(0, { timeout: LONG_TIMEOUT });
}

/**
 * Opens the order's Results page in a second tab first, enters the result
 * under signature in the first, then signs and saves a correction from the
 * second tab, which the server refuses as stale.
 */
async function enterThenCorrectFromAStalePage(
  page: Page,
  labNo: string,
  value: string,
  correction: string,
) {
  const stale = await page.context().newPage();
  try {
    await stale.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const staleMain = stale.getByRole("main");
    const staleField = staleMain.locator('input[id^="unifiedResultValue-"]');
    await expect(staleField).toHaveCount(1, { timeout: NAV_TIMEOUT });

    await enterResultSigned(page, labNo, value);

    await staleField.fill(correction);
    const refused = stale.waitForResponse(
      (response) =>
        response.url().includes("/rest/results-entry/analysis/") &&
        response.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await staleMain
      .getByRole("button", { name: /^save$/i })
      .first()
      .click();
    await sign(stale);
    expect((await refused).status(), "the stale correction is refused").toBe(
      409,
    );
  } finally {
    await stale.close();
  }
}

/**
 * An environmental order with one sample and one numeric test, released. Its
 * result is entered through the API, or on the Results page under signature,
 * optionally followed by a signed correction refused as stale.
 */
async function seedReleasedOrder(
  page: Page,
  { signedEntry = false, staleCorrection = false } = {},
): Promise<Seeded> {
  await page.goto("/", { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT });
  const run = suffix();
  const [seeded] = await seedNumericTests(
    page,
    run,
    [
      {
        name: `PW1757 pH ${run}`,
        loinc: `${randomInt(1_000_000, 9_000_000)}-${randomInt(0, 9)}`,
      },
    ],
    { testSection: "Biochemistry", sampleType: SAMPLE_TYPE },
  );
  const types = await (
    await page.request.get(`${API_PREFIX}/rest/environmental-sample-types`)
  ).json();
  const sampleType = types.find(
    (type: { value: string }) => type.value === SAMPLE_TYPE,
  );
  expect(sampleType, "the fixture's environmental sample type").toBeTruthy();

  const fmt = await serverDateFormatter(page);
  const todayIso = fmt.todayIso;
  const token = await csrf(page);
  const generated = await page.request.get(
    `${API_PREFIX}/rest/SampleEntryGenerateScanProvider`,
    { headers: { "X-CSRF-Token": token } },
  );
  const labNo = (JSON.parse(await generated.text()).body as string) || "";
  expect(labNo, "a lab number was generated").toBeTruthy();

  const sampleXML =
    `<?xml version="1.0" encoding="utf-8"?><samples requiredBy=''>` +
    `<sample sampleID='1' typeId='${sampleType.id}' sampleItemId='' date='${fmt(todayIso)}' time='07:30' ` +
    `collector='' collectionConditions='' quantity='' uom='' receivedDate='${fmt(todayIso)}' receivedTime='08:10' ` +
    `tests='${seeded.id}' testSectionMap='' testSampleTypeMap='' panels='' rejected='false' rejectReasonId='' ` +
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
          requestDate: fmt(todayIso),
          receivedDateForDisplay: fmt(todayIso),
          receivedTime: "08:10",
          priority: "ROUTINE",
          referringSiteId: "",
          providerId: "",
          programId: "",
          newRequesterName: `PW1757 Water Authority ${run}`,
          modified: true,
          sampleId: "",
          environmentalFields: {
            workflowType: "environmental",
            samplingSiteName: `PW1757 site ${run}`,
            samplingSiteCode: `PW1757-${run}`,
            collectionMethod: "PW1757 grab sample",
            waterTemp: "21.5",
            fieldNotes: `PW1757 tap ran two minutes ${run}`,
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
  if (staleCorrection) {
    await enterThenCorrectFromAStalePage(page, labNo, "7.25", "8.40");
  } else if (signedEntry) {
    await enterResultSigned(page, labNo, "7.25");
  } else {
    await enterResults(page, labNo, "7.25");
  }
  await releaseSigned(page, labNo);
  return { labNo, testName: seeded.name, run };
}

/** The report's text, and how many boxes it strokes (the Table's grids). */
async function readReport(path: string) {
  const document = await getDocument({
    data: new Uint8Array(await readFile(path)),
    useSystemFonts: true,
  }).promise;
  try {
    let text = "";
    let boxes = 0;
    for (let index = 1; index <= document.numPages; index++) {
      const page = await document.getPage(index);
      const content = await page.getTextContent();
      text += ` ${content.items.map((item) => ("str" in item ? item.str : "")).join(" ")}`;
      const { fnArray, argsArray } = await page.getOperatorList();
      fnArray.forEach((fn, at) => {
        if (
          fn === OPS.constructPath &&
          argsArray[at][0].includes(OPS.rectangle) &&
          [OPS.stroke, OPS.closeStroke].includes(fnArray[at + 1])
        ) {
          boxes++;
        }
      });
    }
    return { text: text.replace(/\s+/g, " "), boxes };
  } finally {
    await document.destroy();
  }
}

async function findOrder(page: Page, labNo: string) {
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
  return row;
}

async function saveDownload(
  page: Page,
  click: () => Promise<void>,
  testInfo: TestInfo,
  name: string,
) {
  const downloaded = page.waitForEvent("download", { timeout: LONG_TIMEOUT });
  await click();
  const download = await downloaded;
  const path = testInfo.outputPath(name);
  await download.saveAs(path);
  await testInfo.attach(name, { path, contentType: "application/pdf" });
  return { path, filename: download.suggestedFilename() };
}

async function setLayout(page: Page, layout: "Table" | "List") {
  await page.goto("/MasterListsPage/reportManagement", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const defaults = page.getByTestId("print-defaults");
  const radio = defaults.getByRole("radio", { name: layout, exact: true });
  await expect(radio).toBeAttached({ timeout: NAV_TIMEOUT });
  if (await radio.isChecked()) {
    return;
  }
  await defaults
    .locator(`label[for="${await radio.getAttribute("id")}"]`)
    .click();
  await expect(radio).toBeChecked();
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/PrintedReportsConfiguration?ID=") &&
      response.request().method() === "POST",
  );
  await defaults.getByRole("button", { name: "Save", exact: true }).click();
  await saved;
  await expect(
    defaults.getByText(
      "Print defaults saved. New reports use them from now on.",
    ),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
  await expect(radio).toBeChecked();
  const stored = await page.request.get(
    `${API_PREFIX}/rest/PrintedReportsConfigurationMenu`,
  );
  const rows = (await stored.json()).menuList as {
    name: string;
    value: string;
  }[];
  expect(rows.find((row) => row.name === LAYOUT)?.value.trim()).toBe(layout);
}

/** Prints a released order as a Table, then reissues it as an amendment in the List. */
async function printAndReissue(page: Page, testInfo: TestInfo) {
  const order = await seedReleasedOrder(page);
  try {
    await setLayout(page, "Table");
    let row = await findOrder(page, order.labNo);
    const original = await saveDownload(
      page,
      () => row.getByRole("button", { name: "Generate PDF" }).click(),
      testInfo,
      "table.pdf",
    );
    expect(original.filename).toBe(
      `LH-${order.labNo.replace(/[^a-zA-Z0-9-]/g, "")}.pdf`,
    );
    const table = await readReport(original.path);
    expect(table.text).toContain("Environmental Test Results Report");
    expect(table.text).toContain(`Lab Number: ${order.labNo}`);
    expect(table.text).toContain("Report status: Final");
    expect(table.text).toContain(`Sample Site PW1757 site ${order.run}`);
    expect(table.text).toContain("Collection Method PW1757 grab sample");
    expect(table.text).toMatch(/Date\/Time Received \S+/);
    expect(table.text).toMatch(/Water Temp 21\.5 ?°C/);
    expect(table.text).toContain(
      `Field Notes PW1757 tap ran two minutes ${order.run}`,
    );
    expect(table.text, "an empty condition is left out").not.toMatch(
      /Weather|Ambient Temp|Preservation/,
    );
    expect(table.text).toContain(order.testName);
    expect(table.text).toContain("7.25");
    expect(table.boxes, "the Table draws its grids").toBeGreaterThan(0);

    await setLayout(page, "List");
    row = await findOrder(page, order.labNo);
    await row.getByRole("button", { name: "Reissue with Amendment" }).click();
    const dialog = page.getByRole("dialog");
    const reason = `PW1757 site name corrected ${order.run}`;
    await dialog.getByLabel("Amendment reason").fill(reason);
    const amended = await saveDownload(
      page,
      () =>
        dialog.getByRole("button", { name: "Reissue & Download PDF" }).click(),
      testInfo,
      "list-amended.pdf",
    );
    const list = await readReport(amended.path);
    expect(list.text).toContain("Report status: Amended");
    expect(list.text).toContain("AMENDMENT NOTICE");
    expect(list.text).toContain(`Amendment reason: ${reason}`);
    expect(list.text).toContain("Collection Method PW1757 grab sample");
    expect(list.text).toContain(order.testName);
    expect(list.boxes, "the List draws no boxes").toBe(0);
  } finally {
    await setLayout(page, "Table");
  }
}

test.describe("OGC-1757 environmental test results report", () => {
  test("prints the order as a Table, and reissued in the List heads the amendment like every other section", async ({
    page,
  }, testInfo) => {
    test.setTimeout(300_000);
    const esigWasOn = await isSettingOn(page, ESIG);
    if (!esigWasOn) {
      await setSetting(page, ESIG, true);
    }
    try {
      const esig = await page.request.get(`${API_PREFIX}/rest/esig/enabled`);
      expect(
        (await esig.json()).enabled,
        "the release is signed, so e-signatures are on",
      ).toBe(true);
      await printAndReissue(page, testInfo);
    } finally {
      if (!esigWasOn) {
        await setSetting(page, ESIG, false);
      }
    }
  });

  /**
   * OGC-1754: Results entry signs each result as its author, so the report
   * names that person as the Lab Analyst beside the validator who released it.
   */
  test("names the analyst who entered the result under signature", async ({
    page,
  }) => {
    test.setTimeout(300_000);
    const esigWasOn = await isSettingOn(page, ESIG);
    if (!esigWasOn) {
      await setSetting(page, ESIG, true);
    }
    try {
      const order = await seedReleasedOrder(page, { signedEntry: true });
      const row = await findOrder(page, order.labNo);
      await row
        .getByRole("button", { name: /expand/i })
        .first()
        .click();
      const manager = page.locator(".cds--tile", { hasText: "Lab Manager" });
      await expect(manager).toBeVisible({ timeout: LONG_TIMEOUT });
      const validator = (await manager.locator("p").nth(1).textContent()) ?? "";
      expect(validator.trim(), "the validator is named").not.toMatch(/^–?$/);
      const analyst = page.locator(".cds--tile", { hasText: "Lab Analyst" });
      await expect(
        analyst.locator("p").nth(1),
        "the same user entered the result",
      ).toHaveText(validator.trim());
    } finally {
      if (!esigWasOn) {
        await setSetting(page, ESIG, false);
      }
    }
  });

  test("records only the signature whose save landed, not a stale correction's", async ({
    page,
  }) => {
    test.setTimeout(300_000);
    const esigWasOn = await isSettingOn(page, ESIG);
    if (!esigWasOn) {
      await setSetting(page, ESIG, true);
    }
    try {
      const order = await seedReleasedOrder(page, { staleCorrection: true });
      expect(order.labNo).toMatch(/^[A-Za-z0-9-]+$/);
      const entries = psql(
        `SELECT CASE WHEN r.id IS NULL THEN 'refused' ELSE 'saved' END` +
          ` FROM ${SCHEMA}.electronic_signature e` +
          ` JOIN ${SCHEMA}.analysis a ON a.id = e.record_id` +
          ` JOIN ${SCHEMA}.sample_item si ON si.id = a.sampitem_id` +
          ` JOIN ${SCHEMA}.sample s ON s.id = si.samp_id` +
          ` LEFT JOIN ${SCHEMA}.electronic_signature_result r` +
          ` ON r.electronic_signature_id = e.id AND r.analysis_id = a.id` +
          ` WHERE e.record_type = 'RESULT' AND s.accession_number = '${order.labNo}'` +
          ` ORDER BY e.signed_at, e.id;`,
      ).split("\n");
      expect(
        entries,
        "the entry's signature is recorded by its save; the refused correction records none",
      ).toEqual(["saved"]);

      const row = await findOrder(page, order.labNo);
      await row
        .getByRole("button", { name: /expand/i })
        .first()
        .click();
      const analyst = page.locator(".cds--tile", { hasText: "Lab Analyst" });
      await expect(analyst).toBeVisible({ timeout: LONG_TIMEOUT });
      await expect(analyst.locator("p").nth(1)).not.toHaveText(/^–?$/);
    } finally {
      if (!esigWasOn) {
        await setSetting(page, ESIG, false);
      }
    }
  });
});
