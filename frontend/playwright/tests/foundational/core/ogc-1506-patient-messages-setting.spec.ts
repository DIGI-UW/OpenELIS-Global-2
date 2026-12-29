import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1506 FR-F4 (a test's Patient messages setting).
 *
 * An administrator opens a test's Alerts in the Test Catalog, sees the test's
 * Patient messages setting ("Result when the order asks for it" for a test
 * that was never given one), and changes it. Each change is saved at once,
 * and survives a reload.
 *
 * The spec puts the test's setting back as it found it.
 */

const API = "/api/OpenELIS-Global";
const SERUM = "2";

async function storedSetting(page: Page, testId: string) {
  const response = await page.request.get(
    `${API}/rest/test-catalog/${testId}/patient-messages`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { patientMessages: string })
    .patientMessages;
}

test.describe("A test's Patient messages setting (OGC-1506 FR-F4)", () => {
  test("the setting is shown in the test's Alerts, saved when changed and kept after a reload", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const catalog = (await (
      await page.request.get(
        `${API}/rest/sample-type-tests?sampleType=${SERUM}`,
      )
    ).json()) as { tests?: { id: string; name: string }[] };
    const chosen =
      (catalog.tests ?? []).find((t) => t.name === "GPT/ALAT") ??
      (catalog.tests ?? [])[0];
    expect(chosen, "a Serum test").toBeTruthy();
    const testId = chosen!.id;
    const original = await storedSetting(page, testId);

    const setting = page.locator("#test-patient-messages");
    const choose = async (value: string, label: string) => {
      const saved = page.waitForResponse(
        (res) =>
          res.url().includes(`/rest/test-catalog/${testId}/patient-messages`) &&
          res.request().method() === "PUT",
        { timeout: LONG_TIMEOUT },
      );
      await setting.selectOption({ label });
      expect((await saved).status()).toBe(200);
      await expect(
        page.getByText("Patient messages setting saved."),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      expect(await storedSetting(page, testId)).toBe(value);
      await page.reload({
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(setting).toHaveValue(value, { timeout: UI_TIMEOUT });
    };

    try {
      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(setting).toHaveValue(original, { timeout: UI_TIMEOUT });
      await expect(
        page.getByText(
          "Controls whether messages to patients about this test may include the result.",
        ),
      ).toBeVisible();
      await expect(setting.locator("option")).toHaveText([
        "Ready notice only",
        "Result when the order asks for it",
        "Result by default",
      ]);

      await choose("BY_DEFAULT", "Result by default");
      await choose("NOTICE_ONLY", "Ready notice only");
      await choose("ON_REQUEST", "Result when the order asks for it");
    } finally {
      await page.request.put(
        `${API}/rest/test-catalog/${testId}/patient-messages`,
        { headers, data: { patientMessages: original } },
      );
    }
  });
});
