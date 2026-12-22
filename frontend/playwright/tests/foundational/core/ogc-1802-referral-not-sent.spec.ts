import { test, expect, Page } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  API,
  RBC_TEST,
  WHOLE_BLOOD,
  getJson,
  orderTests,
  referViaApi,
} from "../../../helpers/results-nce-ui";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * A referral saved while the FHIR store could not be reached never reaches the
 * reference laboratory. Reference Lab Results lists it as not sent rather than
 * as sent and awaiting acceptance, and Send again sends it once the store
 * answers (OGC-1802).
 *
 * This stack's store is up and cannot be taken down from a spec, so a referral
 * raised here reaches it: that path is driven for real. The outage is played
 * back by answering the page's own requests for one referral; the backend side
 * of an outage is covered by ReferralNotSentIntegrationTest.
 */

const PAGE = "/SampleShipment/reference-lab-results";
const OUTSTANDING = "/rest/reference-lab-results/referrals?view=outstanding";

type ReferralRow = { id: string; labNumber: string; notSent?: boolean };

const referralRow = (page: Page, accession: string) =>
  page
    .getByRole("main")
    .getByRole("row")
    .filter({ hasText: accession })
    .first();

async function openOutstanding(page: Page) {
  const loaded = page.waitForResponse(
    (response) => response.url().includes(OUTSTANDING),
    { timeout: NAV_TIMEOUT },
  );
  await page.goto(`${PAGE}?view=outstanding`, {
    waitUntil: "domcontentloaded",
  });
  await loaded;
}

async function referralIdOf(page: Page, accession: string) {
  const rows = await getJson<ReferralRow[]>(page, OUTSTANDING);
  const row = rows.find((r) => r.labNumber === accession);
  expect(row, `${accession} is outstanding`).toBeTruthy();
  return row!;
}

test.describe("A referral that did not reach the reference laboratory", () => {
  test("a referral the store took is listed as sent and is not sent again", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const accession = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    await referViaApi(page, accession, RBC_TEST);
    const referral = await referralIdOf(page, accession);
    expect(referral.notSent).toBe(false);
    const main = page.getByRole("main");
    const row = referralRow(page, accession);

    await test.step("Outstanding lists it as sent, with no Send again", async () => {
      await openOutstanding(page);
      await expect(row).toContainText("Sent — awaiting acceptance", {
        timeout: UI_TIMEOUT,
      });
      await expect(row).not.toContainText("Not sent");
      await row.getByRole("button", { name: /expand/i }).click();
      await expect(
        main.getByRole("button", { name: "Notify reference lab" }),
      ).toBeVisible();
      await expect(
        main.getByRole("button", { name: "Send again" }),
      ).toHaveCount(0);
    });

    await test.step("sending it again is refused: it is not waiting to be sent", async () => {
      const resend = await page.request.post(
        `${API}/rest/reference-lab-results/referrals/${referral.id}/resend`,
        { headers: { "X-CSRF-Token": await csrfToken(page) } },
      );
      expect(resend.status()).toBe(409);
    });
  });

  test("a referral kept as not sent is listed so and sent again from its row", async ({
    page,
  }) => {
    test.setTimeout(120_000);
    const accession = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    await referViaApi(page, accession, RBC_TEST);
    const referral = await referralIdOf(page, accession);
    let storeAnswers = false;
    await page.route(`**${API}${OUTSTANDING}`, async (route) => {
      const response = await route.fetch();
      const rows = (await response.json()) as ReferralRow[];
      await route.fulfill({
        response,
        json: rows.map((r) =>
          r.id === referral.id ? { ...r, notSent: !storeAnswers } : r,
        ),
      });
    });
    await page.route(
      `**${API}/rest/reference-lab-results/referrals/${referral.id}/resend`,
      async (route) => {
        storeAnswers = true;
        await route.fulfill({ json: { sent: true } });
      },
    );
    const main = page.getByRole("main");
    const row = referralRow(page, accession);

    await test.step("Outstanding lists it as not sent, with a banner", async () => {
      await openOutstanding(page);
      await expect(row).toContainText("Not sent", { timeout: UI_TIMEOUT });
      await expect(row).not.toContainText("Sent — awaiting acceptance");
      await expect(main.getByText("Referrals not sent")).toBeVisible();
    });

    await test.step("Show not sent only keeps it alone and shows the filter as ticked", async () => {
      const notSentOnly = main.getByRole("checkbox", { name: "Not sent only" });
      await expect(notSentOnly).not.toBeChecked();
      await main.getByRole("button", { name: "Show not sent only" }).click();
      await expect(notSentOnly).toBeChecked();
      await expect(row).toBeVisible();
      await expect(
        main
          .getByRole("table")
          .getByRole("row")
          .filter({ hasText: "Sent — awaiting acceptance" }),
      ).toHaveCount(0);
      await main.locator('label[for="not-sent-filter"]').click();
      await expect(notSentOnly).not.toBeChecked();
      await main.locator('label[for="not-sent-filter"]').click();
      await expect(notSentOnly).toBeChecked();
    });

    await test.step("Send again, still filtered, sends it, lists it as sent and lets go of the filter", async () => {
      await row.getByRole("button", { name: /expand/i }).click();
      await expect(
        main.getByText(
          "This referral was saved but did not reach the reference laboratory",
          { exact: false },
        ),
      ).toBeVisible();
      const detailsFitTheTable = await main
        .locator(".reference-lab-results__expand")
        .evaluate((details) => {
          const table = details.closest(".cds--data-table-content");
          return (
            table !== null &&
            details.getBoundingClientRect().right <=
              table.getBoundingClientRect().right + 1
          );
        });
      expect(detailsFitTheTable).toBe(true);
      const relisted = page.waitForResponse(
        (response) => response.url().includes(OUTSTANDING),
        { timeout: NAV_TIMEOUT },
      );
      await main.getByRole("button", { name: "Send again" }).click();
      await relisted;
      await expect(
        page.getByText("Sent to the reference laboratory."),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(row).toContainText("Sent — awaiting acceptance");
      await expect(main.getByText("Referrals not sent")).toHaveCount(0);
      await expect(
        main.getByRole("checkbox", { name: "Not sent only" }),
      ).toHaveCount(0);
      await expect(
        main.getByText("No referrals found for the selected filters."),
      ).toHaveCount(0);
    });
  });
});
