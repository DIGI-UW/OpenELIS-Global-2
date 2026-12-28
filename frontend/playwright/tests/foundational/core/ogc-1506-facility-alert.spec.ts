import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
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
 * OGC-1506 FR-B1 with L&O FR-N1, FR-N6 (the order's facility).
 *
 * An administrator sets a facility's report email addresses and report number
 * in the Result delivery section of its record, and a report address on one
 * of its wards. A test's alert rule that ticks "Referring Facility" then
 * reaches an order from that ward at every report address of the facility
 * and of the ward, and at the report number by SMS, under the facility's
 * name. The facility's general email, kept for contact, is never used. The
 * result waits as a priority result, since the alert leaves the laboratory.
 *
 * Rules are never deleted: the rule the spec writes is turned off, and the
 * facility it adds is turned off with its ward.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const LOCATIONS = "/MasterListsPage/locations";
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

/**
 * The facility type order entry lists as a referring site, and a service type
 * for the ward.
 */
async function choices(page: Page) {
  const response = await page.request.get(`${API}/rest/locations/lists`);
  expect(response.status()).toBe(200);
  const lists = (await response.json()) as {
    facilityTypes?: { id: string; name: string }[];
    serviceTypes?: { id: string }[];
  };
  const type = (lists.facilityTypes || []).find(
    (t) => t.name.toLowerCase() === "referring clinic",
  );
  expect(type, "the referring clinic facility type").toBeTruthy();
  const service = (lists.serviceTypes || [])[0];
  expect(service, "a service type").toBeTruthy();
  return { typeId: type!.id, serviceType: service!.id };
}

/** A facility and one ward, added the way Locations and Organizations adds them. */
async function addFacilityWithWard(
  page: Page,
  headers: Headers,
  name: string,
  generalEmail: string,
  wardName: string,
) {
  const { typeId, serviceType } = await choices(page);
  const created = await page.request.post(
    `${API}/rest/locations/organizations`,
    {
      headers,
      data: {
        kind: "facility",
        name,
        typeIds: [typeId],
        email: generalEmail,
        identifiers: [],
      },
    },
  );
  expect(created.status(), await created.text()).toBe(201);
  const facilityId = (await created.json()).detail.row.id as string;
  const ward = await page.request.post(
    `${API}/rest/locations/organizations/${facilityId}/wards`,
    { headers, data: { name: wardName, serviceType } },
  );
  expect(ward.status(), await ward.text()).toBe(201);
  return { facilityId, wardId: (await ward.json()).id as string };
}

async function detailOf(page: Page, id: string) {
  const response = await page.request.get(
    `${API}/rest/locations/organizations/${id}`,
  );
  expect(response.status()).toBe(200);
  return (await response.json()) as {
    email?: string;
    reportEmails?: string[];
    reportPhone?: string;
  };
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

test.describe("Alerts to the order's facility (OGC-1506 FR-B1)", () => {
  test("a rule that alerts the referring facility reaches its report addresses and its ward's, never its general email", async ({
    page,
  }) => {
    test.setTimeout(480_000);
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
    const value = "63";
    const ruleName = `PWB1 facility ${r}`;
    const facilityName = `PWB1 Facility ${r}`;
    const wardName = `PWB1 Ward ${r}`;
    const general = `general.${r}@example.org`;
    const results = `results.${r}@example.org`;
    const head = `head.${r}@example.org`;
    const wardAddress = `ward.${r}@example.org`;
    let facilityId = "";

    try {
      const added = await addFacilityWithWard(
        page,
        headers,
        facilityName,
        general,
        wardName,
      );
      facilityId = added.facilityId;
      const { wardId } = added;

      await page.goto(`${LOCATIONS}?id=${facilityId}`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      const form = page.getByTestId(`locations-form-${facilityId}`);
      await expect(form).toBeVisible({ timeout: NAV_TIMEOUT });

      await form
        .getByRole("button", { name: `Edit ${wardName}`, exact: true })
        .click();
      const wardField = form.locator(`#ward-reportEmails-${wardId}`);
      await wardField.fill(wardAddress);
      const wardSaved = page.waitForResponse(
        (res) =>
          res.url().includes(`/wards/${wardId}`) &&
          res.request().method() === "PUT",
        { timeout: LONG_TIMEOUT },
      );
      await wardField
        .locator("xpath=ancestor::tr[1]")
        .getByRole("button", { name: "Save", exact: true })
        .click();
      expect((await wardSaved).status()).toBe(200);
      await expect(
        form.getByTestId(`locations-ward-report-${wardId}`),
      ).toHaveText(wardAddress, { timeout: UI_TIMEOUT });

      const delivery = form.getByTestId("locations-delivery");
      await expect(delivery).toContainText("not to its general email");
      const addressBox = delivery.locator(`#report-email-${facilityId}`);
      await addressBox.fill(results);
      await addressBox.press("Enter");
      await addressBox.fill(head);
      await delivery.getByTestId("locations-report-email-add").click();
      await expect(
        delivery.getByTestId("locations-report-emails"),
      ).toContainText(results);
      await expect(
        delivery.getByTestId("locations-report-emails"),
      ).toContainText(head);
      await delivery
        .locator(`#report-phone-${facilityId}`)
        .fill("+256 700 111 222");
      const facilitySaved = page.waitForResponse(
        (res) =>
          res.url().endsWith(`/rest/locations/organizations/${facilityId}`) &&
          res.request().method() === "PUT",
        { timeout: LONG_TIMEOUT },
      );
      await form.getByTestId("locations-save").click();
      expect((await facilitySaved).status()).toBe(200);
      await expect(
        page.locator(".locationsToast").filter({ hasText: facilityName }),
      ).toContainText("saved.", { timeout: UI_TIMEOUT });
      const stored = await detailOf(page, facilityId);
      expect(stored.reportEmails).toEqual([results, head]);
      expect(stored.reportPhone).toBe("+256 700 111 222");
      expect(stored.email, "the general email is kept apart").toBe(general);

      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await page.getByRole("button", { name: "Add Rule" }).click();
      const editor = page
        .getByRole("dialog")
        .filter({ has: page.locator("#recipient-facility") });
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
      await editor.locator('label[for="recipient-facility"]').click();
      const ruleSaved = page.waitForResponse(
        (res) =>
          res.url().includes(`/rest/test-catalog/${testId}/alerts`) &&
          res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await editor.getByRole("button", { name: "Save" }).click();
      await ruleSaved;
      await expect(editor).toBeHidden({ timeout: UI_TIMEOUT });
      const rule = (await rulesOf(page, testId)).find(
        (stored) => stored.name === ruleName,
      );
      expect(rule?.notifyReferringFacility, "the tick is saved").toBe(true);

      const patient = await seedPatient(page);
      const accession = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
        siteId: facilityId,
        wardId,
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
        "a result the facility will be alerted about waits as a priority result",
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await validateAndReleaseFirst(page);

      await expect
        .poll(async () => (await alertsFor(page, accession, ruleName)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(4);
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
          `FACILITY|${facilityName}|${results}|EMAIL:out`,
          `FACILITY|${facilityName}|${head}|EMAIL:out`,
          `FACILITY|${facilityName}|${wardAddress}|EMAIL:out`,
          `FACILITY|${facilityName}|+256700111222|SMS:out`,
        ].sort(),
      );
      expect(sent.join(" "), "never the general email").not.toContain(general);

      await page.goto(
        `/SentMessages?product=alert&labNo=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      await expect(
        page.locator('[data-testid^="sent-row-"]').filter({
          hasText: facilityName,
        }),
      ).toHaveCount(4, { timeout: NAV_TIMEOUT });
    } finally {
      await turnRuleOff(page, headers, testId, ruleName);
      if (facilityId) {
        await page.request.post(`${API}/rest/locations/organizations/active`, {
          headers,
          data: { ids: [facilityId], active: false, includeChildren: true },
        });
      }
    }
  });
});
