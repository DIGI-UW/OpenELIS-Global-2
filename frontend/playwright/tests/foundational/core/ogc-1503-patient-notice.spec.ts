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
 * OGC-1503: the message a patient gets once an order's results are validated
 * says the results are ready and names the laboratory. It never names the test or
 * carries the result, which anyone reading a shared phone or mailbox would
 * see. Test Notifications sends it by email, and Sent Messages shows the text
 * that went out.
 */

const API = "/api/OpenELIS-Global";
const SERUM = "2";
const UNREACHABLE_HOST = "127.0.0.1";
const UNREACHABLE_PORT = 2525;

interface WorklistRow {
  testId?: string;
  testName?: string;
  analysisId?: string;
  resultType?: string;
}

async function emailChannel(page: Page, active: boolean) {
  const response = await page.request.put(
    `${API}/rest/delivery/channels/email`,
    {
      headers: { "X-CSRF-Token": await csrfToken(page) },
      data: {
        active,
        host: UNREACHABLE_HOST,
        port: UNREACHABLE_PORT,
        security: "STARTTLS",
        senderAddress: "lab@example.org",
      },
    },
  );
  expect(response.status()).toBe(200);
}

async function patientEmailOff(page: Page, testId: string) {
  const form = await (
    await page.request.get(
      `${API}/rest/TestNotificationConfig?testId=${testId}`,
    )
  ).json();
  if (!form?.config?.patientEmail?.active) {
    return;
  }
  form.config.patientEmail.active = false;
  form.editSystemDefaultPayloadTemplate = false;
  const response = await page.request.post(
    `${API}/rest/TestNotificationConfig`,
    { headers: { "X-CSRF-Token": await csrfToken(page) }, data: form },
  );
  expect(response.status()).toBe(200);
}

test("the patient's ready notice names the laboratory, not the test or its result", async ({
  page,
}) => {
  test.setTimeout(300_000);
  const run = Date.now().toString(36);
  const patient = await seedPatient(page, {
    email: `ogc1503.${run}@example.org`,
  });
  const catalog = (await (
    await page.request.get(`${API}/rest/sample-type-tests?sampleType=${SERUM}`)
  ).json()) as { tests?: { id: string; resultType?: string }[] };
  const numeric = (catalog.tests ?? []).find((t) => t.resultType === "N");
  expect(numeric, "a numeric Serum test").toBeTruthy();
  const accession = await seedOrderForPatient(page, patient, {
    sampleTypeId: SERUM,
    testIds: [numeric!.id],
  });
  const worklist = (await (
    await page.request.get(
      `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
    )
  ).json()) as { testResult: WorklistRow[] };
  const row = worklist.testResult.find((r) => r.testId === numeric!.id);
  expect(
    row,
    "the order's one test, so its release completes the order",
  ).toBeTruthy();
  const testId = row!.testId!;
  const testName = row!.testName!;
  const value = "7.3";

  try {
    await test.step("set the Email channel up (on an unreachable host)", async () => {
      await emailChannel(page, true);
    });

    await test.step("Test Notifications: email the patient for this test", async () => {
      await page.goto(
        `/MasterListsPage/testNotificationConfig?testId=${testId}`,
        {
          waitUntil: "domcontentloaded",
          timeout: NAV_TIMEOUT,
        },
      );
      const patientEmail = page.getByRole("checkbox", {
        name: "Patient Email",
        exact: true,
      });
      await expect(patientEmail).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        page.getByTestId("patient-notice-disclosure-warning"),
        "the shipped notice names neither the test nor its result",
      ).toHaveCount(0);
      if (!(await patientEmail.isChecked())) {
        await page.locator('label[for="patientEmail"]').click();
      }
      await expect(patientEmail).toBeChecked();
      const saved = page.waitForResponse(
        (r) =>
          r.url().endsWith("/rest/TestNotificationConfig") &&
          r.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page.getByRole("button", { name: "Save", exact: true }).click();
      await saved;
      await page.reload({
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(
        page.getByRole("checkbox", { name: "Patient Email", exact: true }),
      ).toBeChecked({ timeout: UI_TIMEOUT });
    });

    await test.step(`enter ${value} for ${testName} and validate it`, async () => {
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      const field = page.getByRole("textbox", {
        name: `Result for ${testName}`,
        exact: true,
      });
      await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
      await field.fill(value);
      const entered = page.waitForResponse(
        (r) =>
          r
            .url()
            .includes(
              `/rest/results-entry/analysis/${row!.analysisId}/result`,
            ) && r.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page
        .getByRole("row")
        .filter({ has: field })
        .first()
        .getByRole("button", { name: "Save", exact: true })
        .click();
      await entered;
      await openValidationQueue(page, accession);
      await validateAndReleaseFirst(page);
    });

    await test.step("Sent Messages shows a notice that names the laboratory only", async () => {
      const notices = page.locator('[data-testid^="sent-row-"]');
      await expect(async () => {
        await page.goto(
          `/SentMessages?product=notice&labNo=${encodeURIComponent(accession)}`,
          { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
        );
        await expect(notices).toHaveCount(1, { timeout: UI_TIMEOUT });
      }).toPass({ timeout: LONG_TIMEOUT });
      await expect(notices.first()).toContainText(patient.lastName);
      await notices
        .first()
        .getByRole("button", { name: /expand/i })
        .click();
      const detail = page
        .locator("pre")
        .filter({ hasText: "your results are ready" });
      await expect(detail).toBeVisible({ timeout: UI_TIMEOUT });
      const message = (await detail.innerText()).trim();
      expect(message).toMatch(
        /^\S.*: your results are ready\. Please contact your clinician or the laboratory\.$/,
      );
      expect(message).not.toContain(testName);
      expect(message).not.toContain(value);
      await expect(
        page.getByText(/^\S.*: your results are ready$/),
        "the subject names the laboratory too",
      ).toBeVisible();
    });
  } finally {
    await patientEmailOff(page, testId);
    await emailChannel(page, false);
  }
});

async function storedSettings(page: Page, testId: string) {
  const form = await (
    await page.request.get(
      `${API}/rest/TestNotificationConfig?testId=${testId}`,
    )
  ).json();
  return form?.config;
}

test("the Test Notification list saves twice without a reload and stores only the ticked test", async ({
  page,
}) => {
  test.setTimeout(180_000);
  const menu = (await (
    await page.request.get(`${API}/rest/TestNotificationConfigMenu`)
  ).json()) as { menuList: { id?: number; testId: string }[] };
  const unconfigured = menu.menuList
    .filter((row) => row.id == null)
    .map((row) => row.testId);
  expect(
    unconfigured.length,
    "two tests with no notification settings",
  ).toBeGreaterThanOrEqual(2);
  const [ticked, untouched] = unconfigured;
  const names = (await (
    await page.request.get(`${API}/rest/test-list`)
  ).json()) as { id: string; value: string }[];
  const tickedName = names.find((t) => t.id === ticked)!.value;
  const checkbox = `checkbox-${ticked}-patientSMS`;

  await page.goto("/MasterListsPage/testNotificationConfigMenu", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  await expect(page.locator("main input[type=checkbox]").first()).toBeAttached({
    timeout: NAV_TIMEOUT,
  });
  await page.locator("#testNotificationTestNameSearch").fill(tickedName);
  await expect(page.locator(`label[for="${checkbox}"]`)).toBeVisible({
    timeout: UI_TIMEOUT,
  });

  const saveList = async () => {
    const saved = page.waitForResponse(
      (r) =>
        r.url().endsWith("/rest/TestNotificationConfigMenu") &&
        r.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await page
      .getByRole("main")
      .getByRole("button", { name: "Save", exact: true })
      .first()
      .click();
    await saved;
    const notice = page.locator(".cds--toast-notification").first();
    await expect(notice).toContainText("Successfully saved", {
      timeout: UI_TIMEOUT,
    });
    await expect(notice).toBeHidden({ timeout: LONG_TIMEOUT });
  };

  await test.step("tick Patient SMS for one test and save", async () => {
    await page.locator(`label[for="${checkbox}"]`).click();
    await expect(page.locator(`#${checkbox}`)).toBeChecked();
    await saveList();
  });

  await test.step("untick it and save again without reloading", async () => {
    await page.locator(`label[for="${checkbox}"]`).click();
    await expect(page.locator(`#${checkbox}`)).not.toBeChecked();
    await saveList();
  });

  await test.step("the second save is stored, and the untouched test has no settings row", async () => {
    const tickedConfig = await storedSettings(page, ticked);
    expect(
      tickedConfig.id,
      "the ticked test has its settings row",
    ).toBeTruthy();
    expect(tickedConfig.patientSMS.active).toBe(false);
    expect((await storedSettings(page, untouched)).id).toBeUndefined();
  });

  await test.step("a test with no settings saves its own message before any channel is ticked", async () => {
    const message = `[labName]: please call the laboratory (${Date.now().toString(36)})`;
    await page.goto(
      `/MasterListsPage/testNotificationConfig?testId=${untouched}`,
      { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
    );
    const testDefault = page
      .getByRole("main")
      .getByRole("textbox", { name: "Message" })
      .nth(1);
    await expect(testDefault).toBeEditable({ timeout: NAV_TIMEOUT });
    await testDefault.fill(message);
    const saved = page.waitForResponse(
      (r) =>
        r.url().endsWith("/rest/TestNotificationConfig") &&
        r.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await page
      .getByRole("main")
      .getByRole("button", { name: "Save", exact: true })
      .click();
    await saved;
    await expect(
      page.locator(".cds--toast-notification").first(),
    ).toContainText("Successfully saved", { timeout: UI_TIMEOUT });
    const stored = await storedSettings(page, untouched);
    expect(stored.id, "the test now has its settings row").toBeTruthy();
    expect(stored.defaultPayloadTemplate?.messageTemplate).toBe(message);
  });
});
