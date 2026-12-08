import { test, expect, Page, Route } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1389 — one failed or slow request on the sample step no longer replaces
 * the order screen. A failed sample-type test list (server error, expired
 * session answered with the login page, dropped connection) keeps what was
 * entered and offers Retry. The step is shared by Modify Order; the retired
 * Add Order screen and its referral lists are gone (OGC-1239), and the order
 * flow's own test loading is covered by ogc-1449-enter-order-tests-loading.
 */

const API = "/api/OpenELIS-Global";
const TESTS_FOR_TYPE = /\/rest\/sample-type-tests\?sampleType=/;

async function firstSampleType(page: Page) {
  const types = await (
    await page.request.get(`${API}/rest/user-sample-types`)
  ).json();
  for (const type of types) {
    const catalog = await (
      await page.request.get(
        `${API}/rest/sample-type-tests?sampleType=${type.id}`,
      )
    ).json();
    const orderable = (catalog.tests || []).find((t) => t.name);
    if (orderable) {
      return { id: String(type.id), name: type.value as string, orderable };
    }
  }
  throw new Error("No sample type with a test");
}

/**
 * Opens Modify Order on a stubbed order and adds a sample, which shows the
 * sample step the order forms share. The retired Add Order screen showed the
 * same step (OGC-1239).
 */
async function openModifyOrderSample(page: Page) {
  const labNumber = "DEV01260000000013890";
  await page.route("**/rest/order/search?labNumber=*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ labNumber, sampleOrderItems: {} }),
    }),
  );
  await page.route("**/rest/SampleEdit?*", (route) =>
    route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        accessionNumber: labNumber,
        sampleOrderItems: {
          labNo: labNumber,
          referringSiteName: "Site",
          referringSiteId: "1",
          providerLastName: "Doe",
          providerFirstName: "Jane",
        },
        existingTests: [],
        possibleTests: [],
      }),
    }),
  );
  await page.goto(`/ModifyOrder?accessionNumber=${labNumber}`, {
    timeout: NAV_TIMEOUT,
  });
  await page
    .getByRole("button", { name: /^Add Sample/ })
    .first()
    .click();
  await expect(page.locator("#sampleId_0")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}

const failures: Record<string, (route: Route) => Promise<void>> = {
  "a server error": (route) =>
    route.fulfill({
      status: 500,
      contentType: "application/json",
      body: '{"error":"boom"}',
    }),
  "an expired session answered with the login page": (route) =>
    route.fulfill({
      status: 200,
      contentType: "text/html",
      body: "<html><body>Login</body></html>",
    }),
  "a dropped connection": (route) => route.abort(),
};

test.describe("Sample step failed requests (OGC-1389)", () => {
  for (const [kind, fail] of Object.entries(failures)) {
    test(`${kind} on the test list keeps the sample and offers Retry`, async ({
      page,
    }) => {
      const sampleType = await firstSampleType(page);
      await openModifyOrderSample(page);

      await page.route(TESTS_FOR_TYPE, fail);
      await page.locator("#sampleId_0").selectOption(sampleType.id);

      await expect(
        page.getByText(`Tests for ${sampleType.name} could not be loaded.`),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        page.getByText("Modify order could not be loaded"),
      ).toHaveCount(0);
      await expect(page.locator("#sampleId_0")).toHaveValue(sampleType.id);

      await page.unroute(TESTS_FOR_TYPE);
      await page.getByRole("button", { name: "Retry" }).click();
      await expect(
        page.locator(`label[for="test_0_${sampleType.orderable.id}"]`),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });
  }
});
