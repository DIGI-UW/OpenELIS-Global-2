import { Page, Request } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import {
  SeededPatient,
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
 * OGC-1506 FR-F1: the order asks, for each of its tests, whether the patient
 * agreed to receive messages from the lab, by text and by email. The ticks are
 * kept with the order, shown again when it is reopened or modified, and every
 * tick and untick is listed in the order's audit trail with the user who made
 * it. A patient who ticked nothing gets no notice; a ticked box gets the
 * patient one "results ready" notice once the order's results are released.
 * The ticks belong to the patient they were made for, so a change of patient
 * clears them, and Modify Order lists the tests of an order not yet collected.
 */

const API = "/api/OpenELIS-Global";
const SAVE_ENDPOINT = "/rest/SamplePatientEntry";
const SERUM = "2";

type Choice = { testId: string; sms: boolean; email: boolean };
type AuditItem = {
  item: string;
  identifier: string;
  attribute: string;
  newValue: string;
  user: string;
  className?: string;
};
type SentRow = { recipientType: string; status: string };

/** Records the patient's choices carried by every order save. */
function recordChoicesSent(page: Page, endpoint: string): (Choice[] | null)[] {
  const sent: (Choice[] | null)[] = [];
  page.on("request", (request: Request) => {
    if (request.url().endsWith(endpoint) && request.method() === "POST") {
      const body = request.postDataJSON() as {
        patientMessageChoices?: Choice[];
      };
      sent.push(body.patientMessageChoices ?? null);
    }
  });
  return sent;
}

async function openEnterOrder(page: Page) {
  await page.goto("/order/clinical/enter", { waitUntil: "domcontentloaded" });
  await expect(page.locator("#labNumber")).not.toHaveValue("", {
    timeout: NAV_TIMEOUT,
  });
  return page.locator("#labNumber").inputValue();
}

async function reopenEnterOrder(page: Page, labNumber: string) {
  await page.goto(
    `/order/clinical/enter?order=${encodeURIComponent(labNumber)}`,
    { waitUntil: "domcontentloaded" },
  );
  await expect(page.locator("#labNumber")).toHaveValue(labNumber, {
    timeout: NAV_TIMEOUT,
  });
}

async function enterNewPatient(page: Page, nationalId: string) {
  const section = page.getByTestId("patient-search-section");
  await section.getByRole("button", { name: "New Patient" }).click();
  await section.locator("#nationalId").fill(nationalId);
  await section.locator("#lastName").fill("Okeny");
  await section.locator("#firstName").fill("Adoch");
  await section
    .getByRole("textbox", { name: "Date of Birth" })
    .fill("06/06/1986");
  await section
    .locator("#create_patient_gender label")
    .filter({ hasText: "Female" })
    .click();
}

async function selectPatient(page: Page, patient: SeededPatient) {
  const search = page.getByTestId("order-patient-search");
  await search
    .getByRole("textbox", { name: "Last Name" })
    .fill(patient.lastName);
  await search.getByRole("button", { name: "Search", exact: true }).click();
  const row = search
    .locator('[data-cy^="patient-result-row-"]')
    .filter({ hasText: patient.nationalId });
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  await row.locator("label").first().click();
  await expect(
    page
      .getByTestId("patient-search-section")
      .getByText(`ID: ${patient.nationalId}`),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

/** Picks Serum and its first test; returns the test's name. */
async function chooseSerumWithOneTest(page: Page) {
  const sampleSection = page.getByTestId("order-sample-test-section");
  await chooseCarbonOption(
    sampleSection.getByRole("combobox", { name: /^Sample Type/ }),
    "Serum",
  );
  const firstTest = sampleSection.locator('label[for^="test-0-"]').first();
  await expect(firstTest).toBeVisible({ timeout: LONG_TIMEOUT });
  await firstTest.click();
  return (await firstTest.innerText()).trim();
}

async function saveWith(page: Page, endpoint: string, name: string) {
  const saved = page.waitForResponse(
    (response) =>
      response.url().endsWith(endpoint) &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name, exact: true }).last().click();
  expect((await saved).status()).toBe(200);
}

const box = (page: Page, channel: "SMS" | "email", testName: string) =>
  page
    .getByTestId("patient-messages-section")
    .getByRole("checkbox", { name: `Patient ${channel}, ${testName}` });

/** Clicks the box's label: Carbon hides the input itself. */
async function toggle(
  page: Page,
  channel: "SMS" | "email",
  testName: string,
  checked: boolean,
) {
  const input = box(page, channel, testName);
  const id = await input.getAttribute("id");
  await page.locator(`label[for="${id}"]`).click();
  if (checked) {
    await expect(input).toBeChecked();
  } else {
    await expect(input).not.toBeChecked();
  }
}

/** The order's audit rows of the patient's boxes, as "action channel test". */
async function patientMessageAudit(page: Page, labNo: string) {
  const response = await page.request.get(
    `${API}/rest/AuditTrailReport?accessionNumber=${encodeURIComponent(labNo)}`,
  );
  expect(response.status()).toBe(200);
  const body = (await response.json()) as { log?: AuditItem[] };
  return (body.log ?? [])
    .filter((row) => row.className === "patientMessageAudit")
    .map((row) => `${row.attribute} ${row.newValue} ${row.identifier}`);
}

async function openAuditTrail(page: Page, labNo: string) {
  await page.goto("/qa/qms/audit-trail?type=order", {
    waitUntil: "domcontentloaded",
  });
  await page.getByRole("textbox", { name: "Lab Number" }).fill(labNo);
  const report = page.waitForResponse(
    (response) => response.url().includes("/rest/AuditTrailReport"),
    { timeout: LONG_TIMEOUT },
  );
  await page.getByRole("button", { name: "View Report" }).click();
  await report;
  return page.getByRole("table", { name: "Patient Results" });
}

/** Opens Modify Order on the step that carries the patient's boxes. */
async function openModifyOrder(page: Page, labNo: string) {
  await page.goto(`/ModifyOrder?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
  });
  const next = page.getByRole("button", { name: "Next", exact: true });
  await expect(next).toBeVisible({ timeout: NAV_TIMEOUT });
  await next.click();
  await next.click();
  await expect(page.getByTestId("patient-messages-section")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
}

async function submitModifyOrder(page: Page) {
  await saveWith(page, "/rest/SampleEdit", "Submit");
  await expect(page.getByText("Successfully saved")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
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

async function enterResult(page: Page, labNo: string, value: string) {
  const rows = (
    (await (
      await page.request.get(
        `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(labNo)}`,
      )
    ).json()) as { testResult: { testName: string; analysisId: string }[] }
  ).testResult;
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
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

async function patientNotices(page: Page, labNo: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=NOTICE&labNo=${encodeURIComponent(labNo)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { rows: SentRow[] }).rows.filter(
    (row) => row.recipientType === "PATIENT",
  );
}

test.describe("The patient's message boxes on the order (OGC-1506 FR-F1)", () => {
  test("Enter Order keeps the patient's ticks and the audit trail lists each tick and untick", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const sent = recordChoicesSent(page, SAVE_ENDPOINT);
    const labNo = await openEnterOrder(page);
    await enterNewPatient(page, `QA1506F1${Date.now()}`);
    const testName = await chooseSerumWithOneTest(page);

    await test.step("tick the patient's email and save", async () => {
      await expect(page.getByTestId("patient-messages-section")).toContainText(
        "Patient agreed to receive messages from the lab",
        { timeout: UI_TIMEOUT },
      );
      await expect(box(page, "email", testName)).not.toBeChecked();
      await toggle(page, "email", testName, true);
      await expect(
        page.getByTestId("patient-messages-no-contact"),
      ).toBeVisible();
      await expect(page.getByTestId("patient-messages-summary")).toBeVisible();
      await saveWith(page, SAVE_ENDPOINT, "Save and exit");
      expect(sent.at(-1)).toEqual([
        expect.objectContaining({ sms: false, email: true }),
      ]);
    });

    await test.step("the reopened order shows the tick; move it from email to SMS", async () => {
      await reopenEnterOrder(page, labNo);
      await expect(box(page, "email", testName)).toBeChecked({
        timeout: UI_TIMEOUT,
      });
      await expect(box(page, "SMS", testName)).not.toBeChecked();
      await toggle(page, "SMS", testName, true);
      await toggle(page, "email", testName, false);
      await saveWith(page, SAVE_ENDPOINT, "Save and exit");
    });

    await test.step("the audit trail lists each tick and untick with the user", async () => {
      await expect
        .poll(() => patientMessageAudit(page, labNo), {
          timeout: LONG_TIMEOUT,
        })
        .toEqual([
          `ticked Email ${testName}`,
          `ticked SMS ${testName}`,
          `unticked Email ${testName}`,
        ]);
      const table = await openAuditTrail(page, labNo);
      const untick = table
        .getByRole("row")
        .filter({
          has: page.getByRole("cell", {
            name: "Patient messages",
            exact: true,
          }),
        })
        .filter({
          has: page.getByRole("cell", { name: "unticked", exact: true }),
        });
      await expect(untick).toHaveCount(1, { timeout: NAV_TIMEOUT });
      await expect(untick).toContainText(testName);
      await expect(untick).toContainText("Email");
    });
  });

  test("a change of patient clears the ticks, and Modify Order lists an order not yet collected", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const first = await seedPatient(page);
    const second = await seedPatient(page);
    const sent = recordChoicesSent(page, SAVE_ENDPOINT);
    const labNo = await openEnterOrder(page);
    await selectPatient(page, first);
    const testName = await chooseSerumWithOneTest(page);

    await test.step("a tick for one patient goes when the order changes to another", async () => {
      await toggle(page, "SMS", testName, true);
      await page
        .getByTestId("patient-search-section")
        .locator(".selected-entity-card")
        .getByText("Clear", { exact: true })
        .click();
      await selectPatient(page, second);
      await expect(box(page, "SMS", testName)).not.toBeChecked({
        timeout: UI_TIMEOUT,
      });
      await toggle(page, "email", testName, true);
      await saveWith(page, SAVE_ENDPOINT, "Save and exit");
      expect(sent.at(-1)).toEqual([
        expect.objectContaining({ sms: false, email: true }),
      ]);
    });

    await test.step("Modify Order lists the order's test before collection, with its tick", async () => {
      await openModifyOrder(page, labNo);
      await expect(box(page, "email", testName)).toBeChecked();
      await expect(box(page, "SMS", testName)).not.toBeChecked();
    });
  });

  test("Modify Order shows the patient's boxes for each test and saves an untick", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const patient = await seedPatient(page, {
      email: `ogc1506f1.${Date.now().toString(36)}@example.org`,
    });
    const labNo = await seedOrderForPatient(page, patient, {
      sampleTypeId: SERUM,
    });
    const sent = recordChoicesSent(page, "/rest/SampleEdit");

    let testName = "";
    await test.step("tick the patient's SMS and submit", async () => {
      await openModifyOrder(page, labNo);
      const firstRow = page
        .getByTestId("patient-messages-section")
        .getByRole("row")
        .nth(1);
      testName = (await firstRow.getByRole("cell").first().innerText()).trim();
      await toggle(page, "SMS", testName, true);
      await expect(page.getByTestId("patient-messages-no-contact")).toHaveCount(
        0,
      );
      await submitModifyOrder(page);
      expect(sent.at(-1)).toEqual([
        expect.objectContaining({ sms: true, email: false }),
      ]);
    });

    await test.step("the order opens with the tick; untick it and submit", async () => {
      await openModifyOrder(page, labNo);
      await expect(box(page, "SMS", testName)).toBeChecked();
      await toggle(page, "SMS", testName, false);
      await submitModifyOrder(page);
    });

    await test.step("the audit trail lists the tick and the untick", async () => {
      await expect
        .poll(() => patientMessageAudit(page, labNo), {
          timeout: LONG_TIMEOUT,
        })
        .toEqual([`ticked SMS ${testName}`, `unticked SMS ${testName}`]);
    });
  });

  test("only a patient who agreed gets the results ready notice", async ({
    page,
  }) => {
    test.setTimeout(420_000);
    const patient = await seedPatient(page, {
      email: `ogc1506f1n.${Date.now().toString(36)}@example.org`,
    });
    const agreed = await seedOrderForPatient(page, patient, {
      sampleTypeId: SERUM,
    });
    const declined = await seedOrderForPatient(page, patient, {
      sampleTypeId: SERUM,
    });

    try {
      await emailChannel(page, true);

      await test.step("tick the patient's email on one order and nothing on the other", async () => {
        await openModifyOrder(page, agreed);
        const firstRow = page
          .getByTestId("patient-messages-section")
          .getByRole("row")
          .nth(1);
        const testName = (
          await firstRow.getByRole("cell").first().innerText()
        ).trim();
        await toggle(page, "email", testName, true);
        await submitModifyOrder(page);
        await openModifyOrder(page, declined);
        await submitModifyOrder(page);
      });

      await test.step("enter and release both orders' results", async () => {
        for (const labNo of [agreed, declined]) {
          await enterResult(page, labNo, "4.2");
          await openValidationQueue(page, labNo);
          await validateAndReleaseFirst(page);
        }
      });

      await test.step("the patient who agreed gets one notice, the other none", async () => {
        await expect
          .poll(async () => (await patientNotices(page, agreed)).length, {
            timeout: LONG_TIMEOUT,
          })
          .toBe(1);
        expect(await patientNotices(page, declined)).toHaveLength(0);
      });
    } finally {
      await emailChannel(page, false);
    }
  });
});
