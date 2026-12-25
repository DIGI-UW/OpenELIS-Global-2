import { test, expect, type Page } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";
import {
  openValidationQueue,
  validateAndReleaseFirst,
} from "../../../helpers/validation-queue";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1506: a patient and an ordering provider whose tests use the
 * laboratory-wide notice get one "results ready" message each per order, once
 * every test on the order is released, however many of its tests asked for it.
 * A patient with no email on file gets a Skipped row in Sent Messages that says
 * why. An order whose last open test is canceled in Modify Order gets its
 * notice too, and one whose open test is retested from the Results page waits
 * for the repeat.
 */

const API = "/api/OpenELIS-Global";
const SERUM = "2";

interface WorklistRow {
  testId?: string;
  testName?: string;
  analysisId?: string;
}

interface SentRow {
  recipientType: string;
  status: string;
  channels: { errorMessage?: string }[];
}

async function emailChannel(page: Page, active: boolean) {
  const response = await page.request.put(
    `${API}/rest/delivery/channels/email`,
    {
      headers: { "X-CSRF-Token": await csrfToken(page) },
      data: {
        active,
        host: "127.0.0.1",
        port: 2525,
        security: "STARTTLS",
        senderAddress: "lab@example.org",
      },
    },
  );
  expect(response.status()).toBe(200);
}

async function notificationForm(page: Page, testId: string) {
  return (
    await page.request.get(
      `${API}/rest/TestNotificationConfig?testId=${testId}`,
    )
  ).json();
}

/**
 * No message of its own, so its patient and provider email are the
 * laboratory-wide notice, and neither is ticked yet.
 */
async function usesLabWideNotice(page: Page, testId: string) {
  const config = (await notificationForm(page, testId))?.config;
  return (
    !config?.defaultPayloadTemplate?.messageTemplate &&
    !config?.patientEmail?.payloadTemplate?.messageTemplate &&
    !config?.providerEmail?.payloadTemplate?.messageTemplate &&
    !config?.patientEmail?.active &&
    !config?.providerEmail?.active
  );
}

async function emailOff(page: Page, testId: string) {
  const form = await notificationForm(page, testId);
  if (
    !form?.config?.patientEmail?.active &&
    !form?.config?.providerEmail?.active
  ) {
    return;
  }
  form.config.patientEmail.active = false;
  form.config.providerEmail.active = false;
  form.editSystemDefaultPayloadTemplate = false;
  const response = await page.request.post(
    `${API}/rest/TestNotificationConfig`,
    { headers: { "X-CSRF-Token": await csrfToken(page) }, data: form },
  );
  expect(response.status()).toBe(200);
}

/**
 * Ticks "Patient Email" and "Provider Email" on the test's Test Notifications
 * page and saves.
 */
async function emailThePatientAndProviderFor(page: Page, testId: string) {
  await page.goto(`/MasterListsPage/testNotificationConfig?testId=${testId}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const patientEmail = page.getByRole("checkbox", {
    name: "Patient Email",
    exact: true,
  });
  await expect(patientEmail).toBeVisible({ timeout: UI_TIMEOUT });
  await page.locator('label[for="patientEmail"]').click();
  await expect(patientEmail).toBeChecked();
  await page.locator('label[for="providerEmail"]').click();
  await expect(
    page.getByRole("checkbox", { name: "Provider Email", exact: true }),
  ).toBeChecked();
  const saved = page.waitForResponse(
    (r) =>
      r.url().endsWith("/rest/TestNotificationConfig") &&
      r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "Save", exact: true }).click();
  expect((await saved).status()).toBe(200);
}

async function worklist(page: Page, accession: string) {
  return (
    (await (
      await page.request.get(
        `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
      )
    ).json()) as { testResult: WorklistRow[] }
  ).testResult;
}

/** Enters a value for each test of the order on the Results page. */
async function enterResults(page: Page, accession: string, value: string) {
  const rows = await worklist(page, accession);
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  for (const row of rows) {
    const field = page.getByRole("textbox", {
      name: `Result for ${row.testName}`,
      exact: true,
    });
    await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
    await field.fill(value);
    const entered = page.waitForResponse(
      (r) =>
        r
          .url()
          .includes(`/rest/results-entry/analysis/${row.analysisId}/result`) &&
        r.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await page
      .getByRole("row")
      .filter({ has: field })
      .first()
      .getByRole("button", { name: "Save", exact: true })
      .click();
    expect((await entered).status()).toBeLessThan(300);
  }
}

/** Enters and saves a value for one test on the Results page. */
async function enterResultFor(
  page: Page,
  accession: string,
  row: WorklistRow,
  value: string,
) {
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const field = page.getByRole("textbox", {
    name: `Result for ${row.testName}`,
    exact: true,
  });
  await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
  await field.fill(value);
  const entered = page.waitForResponse(
    (r) =>
      r
        .url()
        .includes(`/rest/results-entry/analysis/${row.analysisId}/result`) &&
      r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("row")
    .filter({ has: field })
    .first()
    .getByRole("button", { name: "Save", exact: true })
    .click();
  expect((await entered).status()).toBeLessThan(300);
}

/** Enters a value for the order's first test only, and returns the worklist. */
async function enterFirstResult(page: Page, accession: string, value: string) {
  const rows = await worklist(page, accession);
  await enterResultFor(page, accession, rows[0], value);
  return rows;
}

/**
 * Reports a nonconformity on one result with the Retest disposition, and
 * returns the repeat's analysis id once the page shows it as not started.
 */
async function retestFromResults(
  page: Page,
  accession: string,
  row: WorklistRow,
) {
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const field = page.getByRole("textbox", {
    name: `Result for ${row.testName}`,
    exact: true,
  });
  await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
  await page
    .getByRole("row")
    .filter({ has: field })
    .first()
    .getByRole("button", { name: /Expand row/i })
    .click();
  await page.getByTestId(`nce-toggle-${row.analysisId}-primary`).click();
  await page.getByTestId("disposition-RETEST").click();
  const nce = page.getByTestId(`nce-${row.analysisId}-primary`);
  await nce.getByRole("button", { name: "Open" }).click();
  await page
    .getByRole("listbox", { name: "Reporting Unit" })
    .getByRole("option")
    .first()
    .click();
  await expect(
    nce.getByRole("combobox", { name: "Reporting Unit" }),
  ).not.toHaveValue("");
  const category = nce.getByRole("combobox", { name: "Category" });
  await category.focus();
  await category.selectOption({ index: 1 });
  await expect(category).not.toHaveValue("");
  await nce.getByText("Minor", { exact: true }).click();
  await expect(nce.getByRole("radio", { name: /^Minor/ })).toBeChecked();
  const description = nce.getByRole("textbox", { name: "Description" });
  await description.fill("Implausible value; repeat on the same tube.");
  await expect(description).toHaveValue(
    "Implausible value; repeat on the same tube.",
  );
  const retested = page.waitForResponse(
    (r) =>
      r.url().includes("/rest/sample-management/retest-test") &&
      r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  const reloaded = page.waitForResponse(
    (r) =>
      r.url().includes("/rest/LogbookResults") &&
      r.request().method() === "GET",
    { timeout: LONG_TIMEOUT },
  );
  await nce.getByRole("button", { name: /Create NCE/ }).click();
  const repeatId = ((await (await retested).json()) as { analysisId: string })
    .analysisId;
  await expect(page.getByText("Retest ordered.")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
  await reloaded;
  await expect(
    page.getByRole("textbox", {
      name: `Result for ${row.testName}`,
      exact: true,
    }),
  ).toBeVisible({ timeout: UI_TIMEOUT });
  return repeatId;
}

/** Ticks "Cancel Test" for one test in Modify Order and submits the order. */
async function cancelInModifyOrder(
  page: Page,
  accession: string,
  testName: string,
) {
  await page.goto("/SampleEdit", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const labNumber = page.getByRole("textbox", { name: /^Enter Lab Number/ });
  await expect(labNumber).toBeVisible({ timeout: NAV_TIMEOUT });
  await labNumber.fill(accession);
  await page.getByRole("button", { name: "Submit", exact: true }).click();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  const row = page
    .getByRole("table", { name: "Current Tests" })
    .getByRole("row")
    .filter({ hasText: testName });
  await expect(row).toHaveCount(1, { timeout: NAV_TIMEOUT });
  await row.locator("label.cds--checkbox-label").last().click();
  await expect(row.getByRole("checkbox").last()).toBeChecked();
  await page.getByRole("button", { name: "Next", exact: true }).click();
  const saved = page.waitForResponse(
    (r) =>
      r.url().endsWith("/rest/SampleEdit") && r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "Submit", exact: true }).click();
  expect((await saved).status()).toBe(200);
}

async function noticesFor(
  page: Page,
  accession: string,
  recipientType = "PATIENT",
) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=NOTICE&labNo=${encodeURIComponent(accession)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { rows: SentRow[] }).rows.filter(
    (row) => row.recipientType === recipientType,
  );
}

async function openSentNotices(page: Page, accession: string) {
  await page.goto(
    `/SentMessages?product=notice&labNo=${encodeURIComponent(accession)}`,
    { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
  );
  return page.locator('[data-testid^="sent-row-"]');
}

test("an order gets one ready notice, after its last test is released", async ({
  page,
}) => {
  test.setTimeout(420_000);
  const run = Date.now().toString(36);
  const catalog = (await (
    await page.request.get(`${API}/rest/sample-type-tests?sampleType=${SERUM}`)
  ).json()) as { tests?: { id: string; resultType?: string }[] };
  const chosen: string[] = [];
  for (const candidate of (catalog.tests ?? []).filter(
    (t) => t.resultType === "N",
  )) {
    if (await usesLabWideNotice(page, candidate.id)) {
      chosen.push(candidate.id);
    }
    if (chosen.length === 2) {
      break;
    }
  }
  expect(
    chosen,
    "two numeric Serum tests on the laboratory-wide notice",
  ).toHaveLength(2);

  const patient = await seedPatient(page, {
    email: `ogc1506.${run}@example.org`,
  });
  const accession = await seedOrderForPatient(page, patient, {
    sampleTypeId: SERUM,
    testIds: chosen,
  });
  const unreachable = await seedPatient(page);
  const noEmailOrder = await seedOrderForPatient(page, unreachable, {
    sampleTypeId: SERUM,
    testIds: [chosen[0]],
  });
  const cancelOrder = await seedOrderForPatient(page, patient, {
    sampleTypeId: SERUM,
    testIds: chosen,
  });
  const retestOrder = await seedOrderForPatient(page, patient, {
    sampleTypeId: SERUM,
    testIds: chosen,
  });

  try {
    await test.step("set the Email channel up and email the patient and provider for both tests", async () => {
      await emailChannel(page, true);
      for (const testId of chosen) {
        await emailThePatientAndProviderFor(page, testId);
      }
    });

    await test.step("enter both results and release the first one", async () => {
      await enterResults(page, accession, "4.2");
      await openValidationQueue(page, accession);
      await validateAndReleaseFirst(page);
    });

    await test.step("release the second one", async () => {
      await openValidationQueue(page, accession);
      await validateAndReleaseFirst(page);
    });

    await test.step("Sent Messages shows one ready notice each for the patient and the provider", async () => {
      await expect
        .poll(async () => (await noticesFor(page, accession)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(1);
      await expect
        .poll(
          async () =>
            (await noticesFor(page, accession, "ORDERING_PROVIDER")).length,
          { timeout: LONG_TIMEOUT },
        )
        .toBe(1);
      const rows = await openSentNotices(page, accession);
      await expect(rows).toHaveCount(2, { timeout: UI_TIMEOUT });
      const patientRow = rows.filter({ hasText: patient.lastName });
      await expect(patientRow).toHaveCount(1);
      await patientRow.getByRole("button", { name: /expand/i }).click();
      await expect(
        page.locator("pre").filter({
          hasText:
            /: your results are ready\. Please contact your clinician or the laboratory\.$/,
        }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });

    await test.step("a patient with no email gets a Skipped row that says why", async () => {
      await enterResults(page, noEmailOrder, "4.4");
      await openValidationQueue(page, noEmailOrder);
      await validateAndReleaseFirst(page);
      await expect
        .poll(async () => (await noticesFor(page, noEmailOrder)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(1);
      const rows = await openSentNotices(page, noEmailOrder);
      const patientRow = rows.filter({ hasText: unreachable.lastName });
      await expect(patientRow).toHaveCount(1, { timeout: UI_TIMEOUT });
      await expect(patientRow).toContainText("Skipped");
      await expect(patientRow).toContainText("No Email address");
    });

    await test.step("the first order still has its one notice per recipient", async () => {
      expect(await noticesFor(page, accession)).toHaveLength(1);
      expect(
        await noticesFor(page, accession, "ORDERING_PROVIDER"),
      ).toHaveLength(1);
    });

    await test.step("an order whose last open test is canceled in Modify Order gets its notice", async () => {
      const rows = await enterFirstResult(page, cancelOrder, "4.6");
      await openValidationQueue(page, cancelOrder);
      await validateAndReleaseFirst(page);
      expect(
        await noticesFor(page, cancelOrder),
        "the second test is still open",
      ).toHaveLength(0);

      await cancelInModifyOrder(
        page,
        cancelOrder,
        (rows[1].testName ?? "").replace(/\s*\([^)]*\)$/, ""),
      );

      await expect
        .poll(async () => (await noticesFor(page, cancelOrder)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(1);
    });

    await test.step("an order whose open test is retested from the Results page waits for the repeat", async () => {
      const rows = await enterFirstResult(page, retestOrder, "4.8");
      await openValidationQueue(page, retestOrder);
      await validateAndReleaseFirst(page);

      const repeatId = await retestFromResults(page, retestOrder, rows[1]);
      await enterResultFor(
        page,
        retestOrder,
        { ...rows[1], analysisId: repeatId },
        "4.9",
      );
      expect(
        await noticesFor(page, retestOrder),
        "the repeat is entered but not released",
      ).toHaveLength(0);

      await openValidationQueue(page, retestOrder);
      await validateAndReleaseFirst(page);
      await expect
        .poll(async () => (await noticesFor(page, retestOrder)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(1);
    });
  } finally {
    for (const testId of chosen) {
      await emailOff(page, testId);
    }
    await emailChannel(page, false);
  }
});
