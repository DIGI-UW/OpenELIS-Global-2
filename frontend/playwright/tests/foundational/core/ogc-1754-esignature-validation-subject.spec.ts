import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken, withAuthedPage } from "../../../helpers/api-session";
import { isSettingOn, setSetting } from "../../../fixtures/esig-admin";
import { createEsigSampleOrder } from "../../../helpers/seed-esig-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1754: a result validated and released on its own is signed as a
 * validation of that result, so the Electronic Signature Log names its test
 * and lab number; a Release all clear records every result it releases, so
 * the log counts them. The orders carry White Blood Cells Count (test 13)
 * and Red Blood Cells Count (test 14); the patient is male, so 5.2 is in
 * range for both and each result is clear to release either way.
 */
const ESIG = "/api/OpenELIS-Global/rest/esig";
const USERNAME = process.env.TEST_USER || "admin";
const PASSWORD = process.env.TEST_PASS || "adminADMIN!";
const CERTIFICATION_TEXT =
  "I understand that by providing my login credentials, I am creating a legally " +
  "binding electronic signature that carries the same weight as my handwritten " +
  "signature. I certify that I am the sole owner of these credentials and that " +
  "I will not share them with anyone else.";

async function isCertified(page: Page): Promise<boolean> {
  const response = await page.request.get(`${ESIG}/certified/${USERNAME}`);
  expect(response.status()).toBe(200);
  return Boolean((await response.json()).certified);
}

/**
 * An order whose results are saved and await validation. Results saves one
 * row at a time, and a saved row no longer offers a value field, so each
 * pass fills the first row still open.
 */
async function orderAwaitingValidation(
  page: Page,
  testIds = "13",
): Promise<string> {
  const order = await createEsigSampleOrder(page, testIds);
  expect(order, "the order is created").toBeTruthy();
  const accession = order!.accessionNumber;
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const main = page.getByRole("main");
  const values = main.locator('input[id^="unifiedResultValue-"]');
  const count = testIds.split(",").length;
  await expect(values).toHaveCount(count, { timeout: NAV_TIMEOUT });
  for (let open = count; open > 0; open--) {
    await values.first().fill("5.2");
    const saved = page.waitForResponse(
      (response) =>
        response.url().includes("/rest/results-entry/analysis/") &&
        response.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await main
      .getByRole("button", { name: /^save$/i })
      .first()
      .click();
    expect((await saved).status(), "the result is saved").toBe(200);
    await expect(values).toHaveCount(open - 1, { timeout: UI_TIMEOUT });
  }
  return accession;
}

async function openValidation(page: Page, accession: string) {
  await page.goto(`/validation?labNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  await expect(
    page
      .getByRole("main")
      .getByRole("button", { name: /expand row/i })
      .first(),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

/** Sign the open signature dialog and wait for the release it carries. */
async function signRelease(page: Page, releaseUrl: string) {
  const modal = page.getByRole("dialog", { name: /^Signing as/ });
  await expect(modal).toBeVisible({ timeout: UI_TIMEOUT });
  await modal.getByLabel("Password").fill(PASSWORD);
  const released = page.waitForResponse(
    (response) =>
      response.url().includes(releaseUrl) &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await modal.getByRole("button", { name: /sign/i }).click();
  expect((await released).status(), "the release is accepted").toBe(200);
  await expect(modal).toBeHidden({ timeout: LONG_TIMEOUT });
}

async function subjectInLog(page: Page, accession: string) {
  const loaded = page.waitForRequest(
    (request) =>
      request.url().includes("/rest/esig/log?") &&
      new URL(request.url()).searchParams.get("text") === accession,
  );
  await page.goto("/qa/qms/e-signature-log", { timeout: NAV_TIMEOUT });
  await page.getByRole("searchbox", { name: "Search the log" }).fill(accession);
  await loaded;
  const row = page.getByRole("row").filter({ hasText: accession });
  await expect(row).toHaveCount(1, { timeout: UI_TIMEOUT });
  await expect(row.getByRole("cell").nth(2)).toHaveText("Validated & Released");
  return row.getByRole("cell").nth(3);
}

test.describe.serial("A result validated on its own (OGC-1754)", () => {
  let esigWasOn = true;
  let wasCertified = true;

  test.beforeAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      esigWasOn = await isSettingOn(page, "electronicSignatureEnabled");
    });
  });

  test.afterAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      if (!wasCertified) {
        await page.goto("/", { waitUntil: "domcontentloaded" });
        await page.request.delete(`${ESIG}/admin/certifications/${USERNAME}`, {
          headers: { "X-CSRF-Token": await csrfToken(page) },
        });
      }
      await setSetting(page, "electronicSignatureEnabled", esigWasOn);
    });
  });

  /**
   * Results are entered with signatures off, so the only signature each
   * order carries is the validator's.
   */
  async function signingOn(page: Page) {
    await setSetting(page, "electronicSignatureEnabled", true);
    wasCertified = wasCertified && (await isCertified(page));
    if (!(await isCertified(page))) {
      const certified = await page.request.post(`${ESIG}/certify`, {
        headers: { "X-CSRF-Token": await csrfToken(page) },
        data: {
          username: USERNAME,
          password: PASSWORD,
          certificationText: CERTIFICATION_TEXT,
        },
      });
      expect(certified.status(), "certify").toBe(200);
    }
  }

  test("Validate & release of one result is logged with its test and lab number", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    await setSetting(page, "electronicSignatureEnabled", false);
    const accession = await orderAwaitingValidation(page);
    await signingOn(page);

    await openValidation(page, accession);
    const main = page.getByRole("main");
    await main
      .getByRole("button", { name: /expand row/i })
      .first()
      .click();
    const panel = main.locator('[data-testid^="validation-review-panel-"]');
    await expect(panel).toBeVisible({ timeout: UI_TIMEOUT });
    await panel.getByRole("button", { name: "Validate & release" }).click();
    await signRelease(page, "/release");

    const subject = await subjectInLog(page, accession);
    await expect(subject).toHaveText(
      new RegExp(`^Result validation: .+ on ${accession}$`),
    );
  });

  test("Release all clear is logged with the number of results it released", async ({
    page,
  }) => {
    test.setTimeout(150_000);
    await setSetting(page, "electronicSignatureEnabled", false);
    const accession = await orderAwaitingValidation(page, "13,14");
    await signingOn(page);

    await openValidation(page, accession);
    await page
      .getByRole("main")
      .getByRole("button", { name: "Release all clear (2)" })
      .click();
    const confirm = page.getByRole("dialog", {
      name: "Release all clear results",
    });
    await expect(confirm).toContainText(accession, { timeout: UI_TIMEOUT });
    await confirm
      .getByRole("button", { name: "Release all clear (2)" })
      .click();
    await signRelease(page, "/release-clear");

    const subject = await subjectInLog(page, accession);
    await expect(subject).toHaveText(
      `Validation batch: 2 results on ${accession}`,
    );
  });
});
