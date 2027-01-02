import { test, expect, Page } from "../../../helpers/test-base";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { serverDateFormatter } from "../../../helpers/seed-vector-data";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1423 — Refer Out from Prepare Samples. A tube is referred from its row
 * (or every in-house tube at once) to a reference laboratory with a reason;
 * the referral is staged on the step and saved with the step's Save; an order
 * whose every tube is referred skips Sample check and shows as Referred Out on
 * the dashboard; the referred test leaves the worklist and shows on the
 * Referred Out results screen.
 */

const API = "/api/OpenELIS-Global";
const REFERENCE_LAB = "CEDRES";
const SEED_TEST_ID = "13";

/**
 * The reference lab is seeded by SQL after the app started, so the cached list
 * of reference labs may not hold it yet. Saving its active flag through the
 * Locations editor reloads that list, as any admin change to it would.
 */
async function offerReferenceLab(page: Page) {
  await page.goto("/", { timeout: NAV_TIMEOUT });
  const found = await page.request.get(
    `${API}/rest/locations/organizations?q=${REFERENCE_LAB}&status=all`,
  );
  expect(found.status()).toBe(200);
  const rows = ((await found.json()).items || []) as {
    id: string;
    name: string;
  }[];
  const lab = rows.find((row) => row.name === REFERENCE_LAB);
  expect(lab, `${REFERENCE_LAB} is seeded`).toBeTruthy();
  const status = await page.evaluate(
    async ({ api, id }) => {
      const response = await fetch(
        `${api}/rest/locations/organizations/active`,
        {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
            "X-CSRF-Token": localStorage.getItem("CSRF") || "",
          },
          body: JSON.stringify({
            ids: [id],
            active: true,
            includeChildren: false,
          }),
        },
      );
      return response.status;
    },
    { api: API, id: lab!.id },
  );
  expect(status).toBe(200);
}

async function openPrepareSamples(page: Page, accessionNumber: string) {
  await page.goto(
    `/order/clinical/collect?labNumber=${encodeURIComponent(accessionNumber)}`,
    { timeout: NAV_TIMEOUT },
  );
  await expect(page.getByText("Refer Out / Subcontract")).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
}

async function pickReferenceLab(page: Page, scope = page.locator("main")) {
  const lab = scope.getByRole("combobox", { name: "Reference lab" });
  await lab.click();
  await page.getByRole("option", { name: REFERENCE_LAB }).click();
  await expect(lab).toHaveValue(REFERENCE_LAB);
}

/**
 * Today by the server's calendar, typed in the order the field asks for: the
 * site's date format decides whether the month or the day comes first.
 */
async function fillCollectionDateTime(page: Page, sampleIndex: number) {
  const [yyyy, mm, dd] = (await serverDateFormatter(page)).todayIso.split("-");
  const date = page.locator(`#collectionDate-${sampleIndex}`);
  const monthFirst = /^mm/i.test(
    (await date.getAttribute("placeholder")) || "",
  );
  await date.fill(monthFirst ? `${mm}/${dd}/${yyyy}` : `${dd}/${mm}/${yyyy}`);
  await page.keyboard.press("Escape");
  await page.locator(`#collectionTime-${sampleIndex}`).fill("10:00");
  await page.keyboard.press("Tab");
}

async function referredOutItems(page: Page, accessionNumber: string) {
  const response = await page.request.get(
    `${API}/rest/ReferredOutTests?searchType=LAB_NUMBER&labNumber=${encodeURIComponent(accessionNumber)}`,
  );
  expect(response.status()).toBe(200);
  return (await response.json()).referralDisplayItems || [];
}

async function dashboardLists(
  page: Page,
  accessionNumber: string,
  status: string,
) {
  const response = await page.request.get(
    `${API}/rest/order/dashboard?search=${encodeURIComponent(accessionNumber)}&status=${status}`,
  );
  expect(response.status()).toBe(200);
  const orders = (await response.json()).orders || [];
  return orders.find((order) => order.labNumber === accessionNumber) || null;
}

/** Whether Batch Workplan's Pending Tests lists the order's seeded test. */
async function worklistLists(page: Page, accessionNumber: string) {
  const response = await page.request.get(
    `${API}/rest/batch-workplans/pending-tests/page?page=1&pageSize=100&testId=${SEED_TEST_ID}&search=${encodeURIComponent(accessionNumber)}`,
  );
  expect(response.status()).toBe(200);
  const body = (await response.json()) as {
    items: { accessionNumber: string }[];
  };
  return body.items.some((item) => item.accessionNumber === accessionNumber);
}

test.describe("Refer Out from Prepare Samples (OGC-1423)", () => {
  test.beforeEach(async ({ page }) => {
    await offerReferenceLab(page);
  });

  test("a tube referred from its row is saved with the step and the fully referred order skips Sample check", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const accessionNumber = await createSampleOrder(page, {});
    expect(accessionNumber, "seeded order").not.toBe("");
    expect(
      await worklistLists(page, accessionNumber),
      "the test is on the worklist before the referral",
    ).toBe(true);

    await openPrepareSamples(page, accessionNumber);
    await test.step("Refer Out stages the referral on the tube", async () => {
      await page
        .locator("main")
        .getByRole("button", { name: "Refer Out", exact: true })
        .first()
        .click();
      await pickReferenceLab(page);
      const reason = page.getByLabel("Reason", { exact: true });
      const reasonOptions = reason.locator("option");
      await expect
        .poll(() => reasonOptions.count(), { timeout: UI_TIMEOUT })
        .toBeGreaterThan(1);
      await reason.selectOption({ index: 1 });
      await page.getByRole("button", { name: "Save Referral" }).click();
      await expect(page.getByTestId("refer-out-pending")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      expect(
        await referredOutItems(page, accessionNumber),
        "nothing is saved before the step's Save",
      ).toHaveLength(0);
    });

    await test.step("Save and next saves the referral and finishes order entry without Sample check", async () => {
      // A referred tube is still a physical tube: its collection date and time
      // are the step's remaining requirement before Save and next.
      await fillCollectionDateTime(page, 0);
      await expect(
        page
          .locator("main")
          .getByRole("button", { name: "Save and next", exact: true }),
      ).toBeEnabled({ timeout: UI_TIMEOUT });
      const saved = page.waitForResponse(
        (r) =>
          /rest\/SamplePatientEntry$/.test(r.url()) &&
          r.request().method() === "POST",
      );
      await page
        .locator("main")
        .getByRole("button", { name: "Save and next", exact: true })
        .click();
      expect((await saved).status()).toBe(200);
      await expect(page).toHaveURL(/done=/, { timeout: NAV_TIMEOUT });
      await expect(page).not.toHaveURL(/\/qa/);

      const items = await referredOutItems(page, accessionNumber);
      expect(items).toHaveLength(1);
      expect(items[0]).toEqual(
        expect.objectContaining({
          accessionNumber,
          referenceLabDisplay: REFERENCE_LAB,
        }),
      );
      const order = await (
        await page.request.get(
          `${API}/rest/order/search?labNumber=${encodeURIComponent(accessionNumber)}`,
        )
      ).json();
      expect(order.fullyReferred).toBe(true);
      expect(order.complete).toBe(true);
      expect(order.samples[0].referralItems[0]).toEqual(
        expect.objectContaining({
          referredInstituteName: REFERENCE_LAB,
          referralStatus: "DRAFT",
        }),
      );
      expect(
        await worklistLists(page, accessionNumber),
        "the referred test left the worklist",
      ).toBe(false);
    });

    await test.step("the dashboard files it under Referred Out and Has referred tests", async () => {
      const referredOut = await dashboardLists(
        page,
        accessionNumber,
        "referred_out",
      );
      expect(referredOut, "listed under Referred Out").not.toBeNull();
      expect(referredOut.referralSummary).toEqual(
        expect.objectContaining({
          referredTests: 1,
          totalTests: 1,
          referredTo: REFERENCE_LAB,
        }),
      );
      expect(
        await dashboardLists(page, accessionNumber, "has_referred"),
        "listed under Has referred tests",
      ).not.toBeNull();
      expect(
        await dashboardLists(page, accessionNumber, "in_progress"),
        "no longer in progress",
      ).toBeNull();
    });

    await test.step("reopening the step shows the saved referral", async () => {
      await openPrepareSamples(page, accessionNumber);
      const row = page.locator("main tr", { hasText: REFERENCE_LAB }).first();
      await expect(row).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(row).toContainText("Draft");
      await expect(page.getByTestId("refer-out-pending")).toHaveCount(0);
    });
  });

  test("Refer out all in-house samples stages every tube at once", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const accessionNumber = await createSampleOrder(page, {});
    expect(accessionNumber, "seeded order").not.toBe("");
    await openPrepareSamples(page, accessionNumber);

    await page.getByTestId("refer-out-all").click();
    const bulkForm = page.getByTestId("refer-out-bulk-form");
    await expect(bulkForm).toBeVisible();
    await pickReferenceLab(page, bulkForm);
    await bulkForm.getByRole("button", { name: "Save Referral" }).click();

    await expect(page.getByTestId("refer-out-pending")).toHaveCount(1, {
      timeout: UI_TIMEOUT,
    });
    await expect(page.getByTestId("refer-out-all")).toBeDisabled();

    const saved = page.waitForResponse(
      (r) =>
        /rest\/SamplePatientEntry$/.test(r.url()) &&
        r.request().method() === "POST",
    );
    await page
      .locator("main")
      .getByRole("button", { name: "Save and exit", exact: true })
      .click();
    expect((await saved).status()).toBe(200);
    await expect
      .poll(
        async () => (await referredOutItems(page, accessionNumber)).length,
        {
          timeout: UI_TIMEOUT,
        },
      )
      .toBe(1);
  });
});
