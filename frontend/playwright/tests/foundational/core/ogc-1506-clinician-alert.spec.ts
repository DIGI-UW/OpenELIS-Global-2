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
 * OGC-1506 FR-E2, FR-B6, FR-A9 and FR-E10 (the ordering clinician).
 *
 * An administrator ticks "Ordering Provider" on a test's alert rule. A result
 * that matches the rule is then a priority result while it waits for
 * validation, and validating it alerts the order's provider at the email on
 * the provider's record, under the provider's name. A channel the rule ticks
 * on which the provider has no address gets a Skipped row that says why, in
 * place of nothing at all. The editor says under "Referring Facility" that
 * the facility is reached at the report addresses set in Locations and
 * Organizations (FR-B1, see ogc-1506-facility-alert.spec.ts).
 *
 * Rules are never deleted: the rule the spec writes is turned off, and the
 * provider it adds is turned off in Provider Management.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";

type Headers = Record<string, string>;
type WorklistRow = { analysisId: string; testName: string };
type SentRow = {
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

type Provider = {
  fhirUuid: string;
  person: { lastName: string; firstName: string; email: string };
};

/** A provider added the way Provider Management adds one. */
async function addProvider(
  page: Page,
  headers: Headers,
  person: Provider["person"],
) {
  const saved = await page.request.post(
    `${API}/rest/Provider/FhirUuid?fhirUuid=`,
    { headers, data: { person: { ...person, workPhone: "" }, active: true } },
  );
  expect(saved.status(), await saved.text()).toBe(200);
  return (await saved.json()) as Provider;
}

async function turnProviderOff(
  page: Page,
  headers: Headers,
  provider: Provider,
) {
  await page.request.post(
    `${API}/rest/Provider/FhirUuid?fhirUuid=${provider.fhirUuid}`,
    {
      headers,
      data: {
        fhirUuid: provider.fhirUuid,
        person: { ...provider.person, workPhone: "" },
        active: false,
      },
    },
  );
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

test.describe("Alerts to the ordering clinician (OGC-1506 FR-E2, FR-B6)", () => {
  test("a rule that alerts the ordering provider reaches the order's clinician, and says which channel had no address", async ({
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
    const value = "58";
    const ruleName = `PWE2 clinician ${r}`;
    const clinician = {
      lastName: `Clinician${letters(6)}`,
      firstName: "Daniel",
      email: `dr.${r}@example.org`,
    };
    const shownAs = `${clinician.lastName}, ${clinician.firstName}`;
    let provider: Provider | null = null;

    try {
      provider = await addProvider(page, headers, clinician);

      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await page.getByRole("button", { name: "Add Rule" }).click();
      const editor = page
        .getByRole("dialog")
        .filter({ has: page.locator("#recipient-physician") });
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
      await editor.locator('label[for="recipient-physician"]').click();
      await expect(
        editor.locator(".cds--checkbox-wrapper").filter({
          has: page.locator("#recipient-facility"),
        }),
      ).toContainText("report addresses set in Locations and Organizations");
      const saved = page.waitForResponse(
        (res) =>
          res.url().includes(`/rest/test-catalog/${testId}/alerts`) &&
          res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await editor.getByRole("button", { name: "Save" }).click();
      await saved;
      await expect(editor).toBeHidden({ timeout: UI_TIMEOUT });
      const stored = (await rulesOf(page, testId)).find(
        (rule) => rule.name === ruleName,
      );
      expect(stored?.notifyOrderingPhysician, "the tick is saved").toBe(true);

      const patient = await seedPatient(page);
      const accession = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
        provider: shownAs,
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
        "a result the clinician will be alerted about waits as a priority result",
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await validateAndReleaseFirst(page);

      await expect
        .poll(async () => (await alertsFor(page, accession, ruleName)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(2);
      const sent = (await alertsFor(page, accession, ruleName))
        .map(
          (row) =>
            `${row.recipientType}|${row.recipientDisplayName}|${row.recipientEmail ?? row.recipientPhone ?? ""}|${row.channels
              .map(
                (c) =>
                  `${c.channel}:${c.status === "SKIPPED" ? `SKIPPED ${c.errorMessage}` : "out"}`,
              )
              .join(",")}`,
        )
        .sort();
      expect(sent).toEqual(
        [
          `ORDERING_PROVIDER|${shownAs}|${clinician.email}|EMAIL:out`,
          `ORDERING_PROVIDER|${shownAs}||SMS:SKIPPED No SMS address`,
        ].sort(),
      );

      await page.goto(
        `/SentMessages?product=alert&labNo=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      const sentRows = page
        .locator('[data-testid^="sent-row-"]')
        .filter({ hasText: shownAs });
      await expect(sentRows).toHaveCount(2, { timeout: NAV_TIMEOUT });
      await expect(
        sentRows.filter({ hasText: "Skipped" }).filter({
          hasText: "No SMS address",
        }),
      ).toHaveCount(1);
    } finally {
      await turnRuleOff(page, headers, testId, ruleName);
      if (provider) await turnProviderOff(page, headers, provider);
    }
  });
});
