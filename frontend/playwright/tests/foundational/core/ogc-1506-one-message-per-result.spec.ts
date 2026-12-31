import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  letters,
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
 * OGC-1506 FR-F6: one message per result.
 *
 * When an alert rule's instruction to the patient fires on a result the order
 * asked to send, the instruction goes inside the result message: the patient
 * gets one email carrying the result and the instruction, listed in Sent
 * Messages as a result message under the rule's name, never a second message
 * from the rule. The rule still sends its instruction on a channel the order
 * did not tick, and still alerts its other recipients. A result the rule does
 * not match goes out as the plain result message.
 *
 * Rules are never deleted: the rule the spec writes is turned off.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";
const TOTAL_CHOLESTEROL = "7";
const MATCHING = "1.7";
const INSTRUCTION =
  "Please stay at home for 7 days and call 1800 200 for advice.";

type Headers = Record<string, string>;
type SentRow = {
  id: string;
  product: string;
  eventCode: string;
  ruleName: string | null;
  recipientType: string;
  recipientEmail: string | null;
  recipientPhone: string | null;
  channels: { channel: string; status: string }[];
};
type StoredRule = Record<string, unknown> & {
  id: string;
  name: string;
  version: string;
};

const EDITABLE = [
  "name",
  "enabled",
  "triggerType",
  "triggerValue",
  "componentId",
  "sampleTypeId",
  "notifySms",
  "notifyEmail",
  "notifyOrderingPhysician",
  "notifyPatient",
  "notifyReferringFacility",
  "notifyCustomPhone",
  "notifyCustomEmail",
  "notifyRoleId",
  "acknowledgmentRequired",
  "distributionListIds",
  "patientInstruction",
];

/**
 * A rule on Total Cholesterol that fires on the matching value, alerts the
 * officer by email and sends the patient the instruction by text and email.
 */
async function writeRule(page: Page, headers: Headers, name: string) {
  const response = await page.request.post(
    `${TC}/${TOTAL_CHOLESTEROL}/alerts`,
    {
      headers,
      data: {
        name,
        enabled: true,
        triggerType: "SPECIFIC_VALUE",
        triggerValue: MATCHING,
        componentId: null,
        sampleTypeId: null,
        notifySms: true,
        notifyEmail: true,
        notifyOrderingPhysician: false,
        notifyPatient: true,
        notifyReferringFacility: false,
        notifyCustomPhone: null,
        notifyCustomEmail: "officer.f6@example.org",
        notifyRoleId: null,
        acknowledgmentRequired: false,
        distributionListIds: [],
        patientInstruction: INSTRUCTION,
      },
    },
  );
  expect(response.status()).toBe(201);
}

async function turnRuleOff(page: Page, headers: Headers, name: string) {
  const stored = (
    (await (
      await page.request.get(`${TC}/${TOTAL_CHOLESTEROL}/alerts`)
    ).json()) as StoredRule[]
  ).find((rule) => rule.name === name);
  if (stored) {
    await page.request.put(`${TC}/${TOTAL_CHOLESTEROL}/alerts/${stored.id}`, {
      headers,
      data: {
        ...Object.fromEntries(EDITABLE.map((key) => [key, stored[key]])),
        enabled: false,
        version: stored.version,
      },
    });
  }
}

async function emailChannel(page: Page, headers: Headers, active: boolean) {
  const response = await page.request.put(
    `${API}/rest/delivery/channels/email`,
    {
      headers,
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

async function onRequest(page: Page, headers: Headers) {
  const response = await page.request.put(
    `${TC}/${TOTAL_CHOLESTEROL}/patient-messages`,
    { headers, data: { patientMessages: "ON_REQUEST" } },
  );
  expect(response.status()).toBe(200);
}

/** Every message of the order to its patient, of the product given. */
async function patientRows(page: Page, labNo: string, product: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=${product}&labNo=${encodeURIComponent(labNo)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { rows: SentRow[] }).rows.filter(
    (row) => row.recipientType === "PATIENT",
  );
}

async function detailOf(page: Page, id: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages/${id}`,
  );
  expect(response.status()).toBe(200);
  return (await response.json()) as {
    renderedSubject: string;
    renderedMessage: string;
  };
}

/**
 * A patient with an email and a phone, an order for Total Cholesterol, and
 * the patient's email box ticked with "Include the result" on Modify Order.
 * Returns the order's lab number and the test's name on the order.
 */
async function orderAskingForTheResultByEmail(page: Page, r: string) {
  const patient = await seedPatient(page, {
    firstName: letters(8),
    email: `patient.f6.${r}@example.org`,
    primaryPhone: "+256 700 111 666",
  });
  const labNo = await seedOrderForPatient(page, patient, {
    sampleTypeId: SERUM,
    testIds: [TOTAL_CHOLESTEROL],
  });
  await page.goto(`/ModifyOrder?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
  });
  const next = page.getByRole("button", { name: "Next", exact: true });
  await expect(next).toBeVisible({ timeout: NAV_TIMEOUT });
  await next.click();
  await next.click();
  const section = page.getByTestId("patient-messages-section");
  await expect(section).toBeVisible({ timeout: NAV_TIMEOUT });
  const row = section.getByRole("row").filter({
    has: page.getByTestId(`patient-messages-setting-${TOTAL_CHOLESTEROL}`),
  });
  const testName = (await row.getByRole("cell").first().innerText()).trim();
  for (const name of [
    `Patient email, ${testName}`,
    `Include the result, ${testName}`,
  ]) {
    const input = section.getByRole("checkbox", { name, exact: true });
    await page
      .locator(`label[for="${await input.getAttribute("id")}"]`)
      .click();
    await expect(input).toBeChecked();
  }
  await expect(
    section.getByRole("checkbox", {
      name: `Patient SMS, ${testName}`,
      exact: true,
    }),
  ).not.toBeChecked();
  const saved = page.waitForResponse(
    (response) =>
      response.url().endsWith("/rest/SampleEdit") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("button", { name: "Submit", exact: true })
    .last()
    .click();
  expect((await saved).status()).toBe(200);
  return { labNo, testName };
}

async function enterAndRelease(page: Page, labNo: string, value: string) {
  const rows = (
    (await (
      await page.request.get(
        `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(labNo)}`,
      )
    ).json()) as { testResult: { testName: string; analysisId: string }[] }
  ).testResult;
  expect(rows).toHaveLength(1);
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(labNo)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const field = page.getByRole("textbox", {
    name: `Result for ${rows[0].testName}`,
    exact: true,
  });
  await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
  await field.fill(value);
  const entered = page.waitForResponse(
    (r) =>
      r
        .url()
        .includes(
          `/rest/results-entry/analysis/${rows[0].analysisId}/result`,
        ) && r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("row")
    .filter({ has: field })
    .first()
    .getByRole("button", { name: "Save", exact: true })
    .click();
  expect((await entered).status()).toBeLessThan(300);
  await openValidationQueue(page, labNo);
  await validateAndReleaseFirst(page);
}

test.describe("One message per result (OGC-1506 FR-F6)", () => {
  test.describe.configure({ mode: "serial" });

  test("a matching result sends the patient one email carrying the result and the rule's instruction", async ({
    page,
  }) => {
    test.setTimeout(420_000);
    const r = Date.now().toString(36);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const ruleName = `PWF6 one message ${r}`;

    try {
      await onRequest(page, headers);
      await emailChannel(page, headers, true);
      await writeRule(page, headers, ruleName);
      const { labNo, testName } = await orderAskingForTheResultByEmail(page, r);

      await enterAndRelease(page, labNo, MATCHING);

      await test.step("the patient's one email is the result message carrying the instruction", async () => {
        await expect
          .poll(
            async () =>
              (await patientRows(page, labNo, "NOTICE")).map(
                (row) => `${row.eventCode}|${row.ruleName}`,
              ),
            { timeout: LONG_TIMEOUT },
          )
          .toEqual([`RESULT_MESSAGE|${ruleName}`]);
        const [row] = await patientRows(page, labNo, "NOTICE");
        expect(row.channels.map((c) => c.channel)).toEqual(["EMAIL"]);
        const detail = await detailOf(page, row.id);
        expect(detail.renderedSubject).toMatch(
          new RegExp(`: your ${testName} result$`),
        );
        expect(detail.renderedMessage).toContain(
          `Your ${testName} result from`,
        );
        expect(detail.renderedMessage).toMatch(/ is 1\.70?\b/);
        const paragraphs = detail.renderedMessage.split("\n\n");
        const resultParagraph = paragraphs.findIndex((p) =>
          p.startsWith(`Your ${testName} result from`),
        );
        expect(resultParagraph).toBeGreaterThanOrEqual(0);
        expect(paragraphs.indexOf(INSTRUCTION)).toBeGreaterThan(
          resultParagraph,
        );
      });

      await test.step("the rule texts its instruction, alerts the officer, and sends the patient no second email", async () => {
        await expect
          .poll(
            async () =>
              (await patientRows(page, labNo, "ALERT"))
                .filter((row) => row.ruleName === ruleName)
                .map((row) => row.channels.map((c) => c.channel).join(","))
                .sort(),
            { timeout: LONG_TIMEOUT },
          )
          .toEqual(["SMS"]);
        const alerts = (
          (await (
            await page.request.get(
              `${API}/rest/delivery/messages?product=ALERT&labNo=${encodeURIComponent(labNo)}&page=1&pageSize=20`,
            )
          ).json()) as { rows: SentRow[] }
        ).rows.filter((row) => row.ruleName === ruleName);
        expect(
          alerts.map((row) => row.recipientEmail).filter(Boolean),
          "no email alert to the patient, only the officer's",
        ).toEqual(["officer.f6@example.org"]);
      });

      await test.step("Sent Messages lists the result message under the rule's name", async () => {
        await page.goto(
          `/SentMessages?labNo=${encodeURIComponent(labNo)}&product=notice`,
          { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
        );
        const resultRow = page
          .getByRole("main")
          .getByRole("row")
          .filter({ hasText: "Result message" });
        await expect(resultRow).toHaveCount(1, { timeout: LONG_TIMEOUT });
        await expect(resultRow).toContainText(ruleName);
        await resultRow.getByRole("button", { name: /expand/i }).click();
        await expect(
          page.getByRole("main").getByText(INSTRUCTION, { exact: false }),
        ).toBeVisible({ timeout: UI_TIMEOUT });
      });
    } finally {
      await turnRuleOff(page, headers, ruleName);
      await emailChannel(page, headers, false);
    }
  });

  test("a result the rule does not match goes out as the plain result message", async ({
    page,
  }) => {
    test.setTimeout(420_000);
    const r = Date.now().toString(36);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const ruleName = `PWF6 other value ${r}`;

    try {
      await onRequest(page, headers);
      await emailChannel(page, headers, true);
      await writeRule(page, headers, ruleName);
      const { labNo, testName } = await orderAskingForTheResultByEmail(page, r);

      await enterAndRelease(page, labNo, "1.3");

      await expect
        .poll(
          async () =>
            (await patientRows(page, labNo, "NOTICE")).map(
              (row) => `${row.eventCode}|${row.ruleName ?? ""}`,
            ),
          { timeout: LONG_TIMEOUT },
        )
        .toEqual(["RESULT_MESSAGE|"]);
      const [row] = await patientRows(page, labNo, "NOTICE");
      const detail = await detailOf(page, row.id);
      expect(detail.renderedMessage).not.toContain(INSTRUCTION);
      expect(detail.renderedMessage).toContain(`Your ${testName} result from`);
      expect(
        (await patientRows(page, labNo, "ALERT")).filter(
          (alert) => alert.ruleName === ruleName,
        ),
      ).toEqual([]);
    } finally {
      await turnRuleOff(page, headers, ruleName);
      await emailChannel(page, headers, false);
    }
  });
});
