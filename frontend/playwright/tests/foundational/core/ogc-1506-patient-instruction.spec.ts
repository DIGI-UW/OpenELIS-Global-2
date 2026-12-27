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
 * OGC-1506 FR-E2 and FR-D2 (the patient's instruction).
 *
 * An administrator ticks "Patient" on a test's alert rule. The editor then
 * asks for the instruction to the patient and will not save the rule without
 * one. A result that matches the rule waits as a priority result, and
 * validating it sends the patient the instruction, by email and by text,
 * greeted by first name: never the alert, which names the test and result.
 *
 * Rules are never deleted: the rule the spec writes is turned off.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";
const INSTRUCTION =
  "Please stay at home for 7 days and call 1800 200 for advice.";

type Headers = Record<string, string>;
type WorklistRow = { analysisId: string; testName: string };
type SentRow = {
  id: string;
  ruleName: string;
  recipientType: string;
  recipientDisplayName: string;
  recipientEmail: string | null;
  recipientPhone: string | null;
  channels: { channel: string; status: string; errorMessage: string | null }[];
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

async function rulesOf(page: Page, testId: string) {
  return (await (
    await page.request.get(`${TC}/${testId}/alerts`)
  ).json()) as StoredRule[];
}

async function turnRuleOff(
  page: Page,
  headers: Headers,
  testId: string,
  ruleName: string,
) {
  const stored = (await rulesOf(page, testId)).find((r) => r.name === ruleName);
  if (stored) {
    await page.request.put(`${TC}/${testId}/alerts/${stored.id}`, {
      headers,
      data: {
        ...Object.fromEntries(EDITABLE.map((key) => [key, stored[key]])),
        enabled: false,
        version: stored.version,
      },
    });
  }
}

/** The alerts one rule sent for one order. */
async function alertsFor(page: Page, accession: string, ruleName: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=ALERT&labNo=${encodeURIComponent(accession)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { rows: SentRow[] }).rows.filter(
    (row) => row.ruleName === ruleName,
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

test.describe("The patient's instruction on an alert rule (OGC-1506 FR-E2)", () => {
  test("a rule that messages the patient needs an instruction, and the patient is sent it, never the alert", async ({
    page,
  }) => {
    test.setTimeout(420_000);
    const r = Date.now().toString(36);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const catalog = (await (
      await page.request.get(
        `${API}/rest/sample-type-tests?sampleType=${SERUM}`,
      )
    ).json()) as {
      tests?: { id: string; name: string; resultType?: string }[];
    };
    const numeric = (catalog.tests ?? []).filter((t) => t.resultType === "N");
    const chosen = numeric.find((t) => t.name === "GPT/ALAT") ?? numeric[0];
    expect(chosen, "a numeric Serum test").toBeTruthy();
    const testId = chosen!.id;
    const value = "64";
    const ruleName = `PWE2 patient ${r}`;
    const firstName = letters(8);
    const email = `patient.${r}@example.org`;

    try {
      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await page.getByRole("button", { name: "Add Rule" }).click();
      const editor = page
        .getByRole("dialog")
        .filter({ has: page.locator("#recipient-patient") });
      await expect(editor).toBeVisible({ timeout: UI_TIMEOUT });
      await editor.getByLabel("Rule Name").fill(ruleName);
      await editor
        .locator("label")
        .filter({ hasText: "Specific Value" })
        .click();
      await editor.locator("#alert-trigger-value").fill(value);
      await editor.locator("label").filter({ hasText: /^SMS$/ }).click();
      await editor
        .locator("label")
        .filter({ hasText: /^Email$/ })
        .click();
      const instruction = editor.locator("#alert-patient-instruction");
      await expect(instruction).toHaveCount(0);
      await editor.locator('label[for="recipient-patient"]').click();
      await expect(instruction).toBeVisible();

      let posted = 0;
      page.on("request", (req) => {
        if (
          req.method() === "POST" &&
          req.url().includes(`/rest/test-catalog/${testId}/alerts`)
        ) {
          posted += 1;
        }
      });
      const instructionError = editor.getByText(
        "Enter the instruction to the patient, or untick Patient.",
      );
      await editor.getByRole("button", { name: "Save" }).click();
      await expect(instructionError.first()).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      expect(posted, "a rule without an instruction is not sent").toBe(0);

      await editor.locator('label[for="recipient-patient"]').click();
      await expect(instructionError).toHaveCount(0);
      await editor.locator('label[for="recipient-patient"]').click();
      await editor.getByRole("button", { name: "Save" }).click();
      await expect(instructionError.first()).toBeVisible({
        timeout: UI_TIMEOUT,
      });

      await instruction.fill(INSTRUCTION);
      await expect(instructionError).toHaveCount(0);
      const saved = page.waitForResponse(
        (res) =>
          res.url().includes(`/rest/test-catalog/${testId}/alerts`) &&
          res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await editor.getByRole("button", { name: "Save" }).click();
      expect((await saved).status()).toBe(201);
      await expect(editor).toBeHidden({ timeout: UI_TIMEOUT });
      const stored = (await rulesOf(page, testId)).find(
        (rule) => rule.name === ruleName,
      );
      expect(stored?.notifyPatient).toBe(true);
      expect(stored?.patientInstruction).toBe(INSTRUCTION);

      const patient = await seedPatient(page, {
        firstName,
        email,
        primaryPhone: "+256 700 111 333",
      });
      const accession = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
      });
      const rows = (
        (await (
          await page.request.get(
            `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
          )
        ).json()) as { testResult: WorklistRow[] }
      ).testResult;
      expect(rows).toHaveLength(1);

      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      const field = page.getByRole("textbox", {
        name: `Result for ${rows[0].testName}`,
        exact: true,
      });
      await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
      await field.fill(value);
      const entered = page.waitForResponse(
        (res) =>
          res
            .url()
            .includes(
              `/rest/results-entry/analysis/${rows[0].analysisId}/result`,
            ) && res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page
        .getByRole("row")
        .filter({ has: field })
        .first()
        .getByRole("button", { name: "Save", exact: true })
        .click();
      await entered;
      expect(
        await alertsFor(page, accession, ruleName),
        "nothing goes out before validation",
      ).toHaveLength(0);

      await openValidationQueue(page, accession);
      await expect(
        page.getByRole("main").getByText("Priority alert", { exact: true }),
        "a result the patient will be messaged about waits as a priority result",
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await validateAndReleaseFirst(page);

      await expect
        .poll(async () => (await alertsFor(page, accession, ruleName)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(2);
      const sent = await alertsFor(page, accession, ruleName);
      expect(
        sent
          .map(
            (row) =>
              `${row.recipientType}|${row.recipientEmail ?? row.recipientPhone}|${row.channels
                .map(
                  (c) =>
                    `${c.channel}:${c.status === "SKIPPED" ? "SKIPPED" : "out"}`,
                )
                .join(",")}`,
          )
          .sort(),
      ).toEqual(
        [`PATIENT|${email}|EMAIL:out`, "PATIENT|+256700111333|SMS:out"].sort(),
      );

      for (const row of sent) {
        const detail = await detailOf(page, row.id);
        expect(detail.renderedMessage).toContain(INSTRUCTION);
        expect(
          detail.renderedMessage,
          "the patient is not sent the result",
        ).not.toContain(value);
        expect(detail.renderedMessage).not.toContain(rows[0].testName);
        if (row.recipientEmail) {
          expect(detail.renderedSubject).toMatch(/: a message for you$/);
          expect(detail.renderedMessage.startsWith(`Dear ${firstName},`)).toBe(
            true,
          );
        } else {
          expect(detail.renderedMessage).toContain(
            ` to ${firstName}: ${INSTRUCTION}`,
          );
        }
      }

      await page.goto(
        `/SentMessages?product=alert&labNo=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      await expect(
        page.locator('[data-testid^="sent-row-"]').filter({
          hasText: `${patient.lastName}, ${firstName}`,
        }),
      ).toHaveCount(2, { timeout: NAV_TIMEOUT });
    } finally {
      await turnRuleOff(page, headers, testId, ruleName);
    }
  });
});
