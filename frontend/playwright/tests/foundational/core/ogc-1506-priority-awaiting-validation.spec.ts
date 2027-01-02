import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  createLabUnitUser,
  notificationsOf,
  signInAs,
} from "../../../helpers/lab-unit-users";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";
import { shownLabNo } from "../../../helpers/lab-number";
import { enterResult } from "../../../helpers/unified-results-entry";
import { releaseOpen } from "../../../helpers/validation-queue";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1506 FR-E10 (priority results waiting for validation).
 *
 * Messages to people outside the laboratory still go only after validation.
 * When an entered result matches an alert rule that will message someone
 * outside the laboratory, every validator of the result's lab unit gets the
 * in-app alert "Priority result waiting for validation: {test} {labNo}", and
 * the validation page lists the result first with a "Priority alert" tag
 * until it is validated. A correction that stops the result matching the
 * rule takes the tag and the pin away; validating it sends the rule's
 * messages as before.
 *
 * Rules are never deleted, so the rule the spec adds is turned off at the
 * end. The two validators it adds stay, as user accounts are never deleted.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";
const PRIORITY = "47";
const ORDINARY = "12";

type Headers = Record<string, string>;

async function turnRuleOff(
  page: Page,
  headers: Headers,
  testId: string,
  ruleId: string,
) {
  const rules = (await (
    await page.request.get(`${TC}/${testId}/alerts`)
  ).json()) as ({ id: string } & Record<string, unknown>)[];
  const stored = rules.find((r) => r.id === ruleId);
  if (stored) {
    await page.request.put(`${TC}/${testId}/alerts/${ruleId}`, {
      headers,
      data: { ...stored, enabled: false },
    });
  }
}

async function sentAlerts(page: Page, accession: string, ruleName: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=ALERT&labNo=${encodeURIComponent(accession)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return (
    (await response.json()) as { rows: { ruleName: string }[] }
  ).rows.filter((row) => row.ruleName === ruleName);
}

/** The validation queue for a range of lab numbers, as a validator opens it. */
async function openQueue(page: Page, from: string, to: string) {
  await page.goto("/validation?type=order", { waitUntil: "domcontentloaded" });
  const main = page.getByRole("main");
  const search = main.locator("#validationSearch");
  await expect(search).toBeVisible({ timeout: NAV_TIMEOUT });
  await search.fill(`${from}..${to}`);
  const loaded = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/AccessionValidation?") &&
      response.request().method() === "GET",
    { timeout: LONG_TIMEOUT },
  );
  await main.getByTestId("validation-load").click();
  await loaded;
  await expect(main.getByTestId("LabNo").first()).toBeVisible({
    timeout: LONG_TIMEOUT,
  });
}

test.describe("Priority results waiting for validation (OGC-1506 FR-E10)", () => {
  test("a result a rule will send outside the lab alerts its unit's validators and leads the queue with a Priority alert tag until validated", async ({
    page,
    browser,
    baseURL,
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
    const info = await (
      await page.request.get(`${TC}/tests/${testId}/basic-info`)
    ).json();
    const unitId = String(info.labUnitId);
    const units = (await (
      await page.request.get(`${TC}/lab-units`)
    ).json()) as { id: string }[];
    const otherUnitId = units
      .map((u) => String(u.id))
      .find((id) => id !== unitId);
    expect(otherUnitId, "a second lab unit").toBeTruthy();
    const ruleName = `PWE10 priority ${r}`;
    let ruleId = "";
    const contexts: { close: () => Promise<void> }[] = [];

    try {
      const unitValidator = await createLabUnitUser(
        page,
        headers,
        unitId,
        "Validation",
        "pwpriority",
      );
      const otherValidator = await createLabUnitUser(
        page,
        headers,
        otherUnitId!,
        "Validation",
        "pwpriority",
      );
      const created = await page.request.post(`${TC}/${testId}/alerts`, {
        headers,
        data: {
          name: ruleName,
          enabled: true,
          triggerType: "SPECIFIC_VALUE",
          triggerValue: PRIORITY,
          notifySms: false,
          notifyEmail: true,
          notifyOrderingPhysician: false,
          notifyPatient: false,
          notifyReferringFacility: false,
          notifyCustomEmail: `officer.${r}@example.org`,
          acknowledgmentRequired: false,
          distributionListIds: [],
        },
      });
      expect(created.status(), await created.text()).toBe(201);
      ruleId = (await created.json()).id;

      const patient = await seedPatient(page);
      const first = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
      });
      const second = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
      });
      await enterResult(page, first, ORDINARY);
      await enterResult(page, second, PRIORITY);
      const testName = chosen!.name;
      expect(
        await sentAlerts(page, second, ruleName),
        "nothing leaves the lab before validation",
      ).toHaveLength(0);

      const validator = await signInAs(browser, baseURL!, unitValidator);
      contexts.push(validator.context);
      const other = await signInAs(browser, baseURL!, otherValidator);
      contexts.push(other.context);
      const alertFor = (labNo: string) => (messages: string[]) =>
        messages.filter(
          (m) =>
            m.startsWith("Priority result waiting for validation:") &&
            m.includes(testName) &&
            shownLabNo(labNo).test(m),
        );
      await expect
        .poll(
          async () => alertFor(second)(await notificationsOf(validator.page)),
          { timeout: LONG_TIMEOUT },
        )
        .toHaveLength(1);
      expect(
        alertFor(first)(await notificationsOf(validator.page)),
        "a result no rule sends outside raises no priority alert",
      ).toHaveLength(0);
      expect(
        alertFor(second)(await notificationsOf(other.page)),
        "a validator of another lab unit is not alerted",
      ).toHaveLength(0);

      const main = validator.page.getByRole("main");
      const labNos = validator.page.getByTestId("LabNo");
      const tagOf = (labNo: string) =>
        main
          .getByRole("row")
          .filter({ has: labNos.filter({ hasText: shownLabNo(labNo) }) })
          .getByTestId("priority-alert-tag");

      await openQueue(validator.page, first, second);
      await expect(labNos.first()).toContainText(shownLabNo(second));
      await expect(tagOf(second)).toHaveText("Priority alert");
      await expect(tagOf(first)).toHaveCount(0);

      await enterResult(page, second, ORDINARY);
      await openQueue(validator.page, first, second);
      await expect(labNos.first()).toContainText(shownLabNo(first));
      await expect(
        tagOf(second),
        "a corrected result loses the tag",
      ).toHaveCount(0);

      await enterResult(page, second, PRIORITY);
      await openQueue(validator.page, first, second);
      await expect(labNos.first()).toContainText(shownLabNo(second));
      await expect(tagOf(second)).toHaveText("Priority alert");

      await main
        .getByRole("row")
        .filter({ has: labNos.filter({ hasText: shownLabNo(second) }) })
        .getByRole("button", { name: /expand row/i })
        .click();
      await releaseOpen(validator.page);
      await expect(labNos.filter({ hasText: shownLabNo(second) })).toHaveCount(
        0,
        {
          timeout: UI_TIMEOUT,
        },
      );
      await expect(tagOf(first)).toHaveCount(0);
      await expect
        .poll(async () => (await sentAlerts(page, second, ruleName)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(1);
    } finally {
      for (const context of contexts) {
        await context.close();
      }
      if (ruleId) await turnRuleOff(page, headers, testId, ruleId);
    }
  });
});
