import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1743: a value a validator corrects into the critical range with Modify
 * posts the CRITICAL_RESULT entry on the Alerts dashboard and fires the test's
 * in-app critical rule, as the same value saved on Results Entry does. Before,
 * Modify saved the critical value with neither.
 *
 * Normal 5 to 100, critical below 2 or above 150: 50 is entered, then modified
 * to 200 on the Validation page.
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";

interface CriticalTest {
  testId: string;
  name: string;
  ruleName: string;
}

async function createTestWithCriticalRule(page: Page): Promise<CriticalTest> {
  await page.goto("/", { waitUntil: "domcontentloaded" });
  const stamp = Date.now().toString().slice(-8);
  const name = `OGC1743 Crit ${stamp}`;
  const ruleName = `OGC1743 rule ${stamp}`;
  const result = await page.evaluate(
    async ({ catalog, name, ruleName, stamp, sampleTypeId }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": csrf,
      };
      const send = (path: string, method: string, body: unknown) =>
        fetch(`${catalog}${path}`, {
          method,
          credentials: "include",
          headers,
          body: JSON.stringify(body),
        });
      const labUnits = await (
        await fetch(`${catalog}/lab-units`, { credentials: "include", headers })
      ).json();
      const created = await send("/tests", "POST", {
        name,
        reportingName: name,
        code: `T1743${stamp}`,
        labUnitId: Array.isArray(labUnits) && labUnits[0]?.id,
        sampleTypeIds: [sampleTypeId],
        domain: "CLINICAL",
        orderable: true,
      });
      if (!created.ok) {
        return { error: `create ${created.status}: ${await created.text()}` };
      }
      const testId = (await created.json()).testId as string;
      const configured = await send(`/tests/${testId}/sample-results`, "PUT", {
        testId,
        components: [
          {
            code: "PRIMARY",
            label: name,
            displayOrder: 0,
            resultType: "N",
            isPrimary: true,
            showOnReport: true,
            interpretations: [],
            options: [],
          },
        ],
      });
      if (!configured.ok) {
        return { error: `sample-results ${configured.status}` };
      }
      const components = await configured.json();
      const ranges = await send(`/tests/${testId}/ranges`, "PUT", {
        testId,
        ranges: [
          {
            componentId: components.components[0].id,
            gender: null,
            minAge: 0,
            maxAge: null,
            lowNormal: 5,
            highNormal: 100,
            lowCritical: 2,
            highCritical: 150,
            lowValid: 0,
            highValid: 1000,
          },
        ],
      });
      if (!ranges.ok) {
        return { error: `ranges ${ranges.status}: ${await ranges.text()}` };
      }
      const rule = await send(`/${testId}/alerts`, "POST", {
        name: ruleName,
        enabled: true,
        triggerType: "CRITICAL",
        triggerValue: null,
        componentId: null,
        sampleTypeId: null,
        notifySms: false,
        notifyEmail: true,
        notifyOrderingPhysician: false,
        notifyPatient: false,
        notifyReferringFacility: false,
        notifyCustomPhone: null,
        notifyCustomEmail: "qa@example.org",
        notifyRoleId: null,
        acknowledgmentRequired: false,
      });
      if (rule.status !== 201) {
        return { error: `alert rule ${rule.status}: ${await rule.text()}` };
      }
      const activated = await send(`/tests/${testId}/activate`, "POST", {});
      if (!activated.ok) {
        return { error: `activate ${activated.status}` };
      }
      return { testId };
    },
    {
      catalog: CATALOG,
      name,
      ruleName,
      stamp,
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    },
  );
  expect(result.error, "critical test setup must succeed").toBeUndefined();
  return { testId: result.testId as string, name, ruleName };
}

async function orderTest(page: Page, testId: string): Promise<string> {
  const now = new Date();
  const pad = (n: number) => String(n).padStart(2, "0");
  return createSampleOrder(page, {
    labNo: "",
    receivedDate: `${now.getUTCFullYear()}-${pad(now.getUTCMonth() + 1)}-${pad(now.getUTCDate())}`,
    receivedTime: `${pad(now.getUTCHours())}:${pad(now.getUTCMinutes())}`,
    sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    testIds: testId,
  });
}

/** Modifies the order's only result to a critical value and acknowledges it. */
async function modifyToCritical(
  page: Page,
  accession: string,
  testName: string,
  value: string,
  reason: string,
) {
  await page.goto(`/validation?labNumber=${accession}`, {
    waitUntil: "domcontentloaded",
  });
  const row = page.getByRole("row").filter({ hasText: testName }).first();
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  await row
    .getByRole("button", { name: /expand/i })
    .first()
    .click();
  await page.getByTestId("review-modify").click();
  await page
    .getByTestId("review-modify-editor")
    .getByRole("textbox")
    .fill(value);
  await page
    .getByRole("textbox", { name: "Reason for modification" })
    .fill(reason);
  const modified = page.waitForResponse(
    (response) =>
      response.url().includes("/modify") &&
      response.request().method() === "POST" &&
      response.status() === 200,
  );
  await page.getByTestId("review-save-modification").click();
  await page
    .locator(".cds--modal.is-visible")
    .getByRole("button", { name: "Acknowledge and save" })
    .click();
  await modified;
  await expect(row).toContainText(value, { timeout: UI_TIMEOUT });
}

/** The order's alerts on the Alerts dashboard. */
async function dashboardAlerts(page: Page, accession: string) {
  await page.goto("/Alerts", { waitUntil: "domcontentloaded" });
  const search = page.getByRole("searchbox", { name: /Search alerts/ });
  await expect(search).toBeVisible({ timeout: NAV_TIMEOUT });
  await search.fill(accession);
  return page.getByRole("main");
}

test.describe("OGC-1743 a critical value saved by Validation's Modify alerts", () => {
  test("Modify into the critical range posts the dashboard alert and the in-app rule alert", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const critical = await createTestWithCriticalRule(page);
    const accession = await orderTest(page, critical.testId);
    expect(accession, "the order must exist").toBeTruthy();
    const alertText = `result 200 is a critical value (order ${accession})`;

    await test.step("Results Entry: enter 50, a normal value", async () => {
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded" },
      );
      const row = page
        .getByRole("main")
        .getByRole("row")
        .filter({ hasText: critical.name })
        .first();
      await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
      await row.locator('input[id^="unifiedResultValue-"]').fill("50");
      await row.getByRole("button", { name: /^save$/i }).click();
      await expect(row.getByRole("button", { name: /^edit$/i })).toBeVisible({
        timeout: UI_TIMEOUT,
      });
    });

    await test.step("Validation: Modify the result to 200 and acknowledge it as critical", async () => {
      await modifyToCritical(
        page,
        accession,
        critical.name,
        "200",
        "Transcription error",
      );
    });

    await test.step("Alerts: the dashboard lists the critical value for this order", async () => {
      const main = await dashboardAlerts(page, accession);
      const alert = main.getByText(alertText).first();
      await expect(alert).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(alert).toContainText(critical.name);
    });

    await test.step("Notifications: the test's critical rule alerted the validator in-app", async () => {
      await page.getByRole("button", { name: "Notifications" }).click();
      await expect(
        page.getByText(critical.ruleName, { exact: false }).first(),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });

    await test.step("A second critical value shows on the alert nobody has acknowledged yet", async () => {
      await modifyToCritical(
        page,
        accession,
        critical.name,
        "180",
        "Second reading",
      );
      const main = await dashboardAlerts(page, accession);
      await expect(
        main
          .getByText(`result 180 is a critical value (order ${accession})`)
          .first(),
        "the open alert names the value the result holds now",
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(main.getByText(alertText)).toHaveCount(0);
    });
  });
});
