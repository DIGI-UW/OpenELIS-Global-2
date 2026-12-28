import { test, expect, Page } from "../../../helpers/test-base";
import {
  API,
  RBC_TEST,
  WHOLE_BLOOD,
  firstRealOption,
  orderTests,
  serverTodayFor,
  signIfAsked,
} from "../../../helpers/results-nce-ui";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

const WBC_TEST = "13";

/** A referred tube still needs its collection date and time to be saved. */
async function fillCollectionDateTime(page: Page) {
  const date = page.locator("#collectionDate-0");
  await date.fill(await serverTodayFor(date));
  await page.keyboard.press("Escape");
  await page.locator("#collectionTime-0").fill("10:00");
  await page.keyboard.press("Tab");
}

async function referralStatuses(page: Page, accession: string) {
  const response = await page.request.get(
    `${API}/rest/order/search?labNumber=${encodeURIComponent(accession)}`,
  );
  expect(response.status()).toBe(200);
  const order = await response.json();
  return (order.samples?.[0]?.referralItems || []).map(
    (item: { referralStatus: string }) => item.referralStatus,
  );
}

/**
 * A test referred from its Results row is saved with the referral, is marked
 * referred out on the row without a reload (so it is not offered for a second
 * referral), and waits under Reference Lab Results as sent.
 * Saving it sends the referral to the reference laboratory through the FHIR
 * store; a store that cannot be reached failed the whole save with a 500
 * (OGC-1750). That outage is covered by ResultEntryRestControllerTest, since
 * this stack's store cannot be taken down from a spec.
 */
test.describe("Referring a test from Results", () => {
  test("the referral is saved, shown on the row and outstanding", async ({
    page,
  }) => {
    test.setTimeout(150_000);
    const accession = await orderTests(page, WHOLE_BLOOD, [RBC_TEST]);
    const main = page.getByRole("main");
    const row = main.getByRole("row").filter({ hasText: accession });
    let referenceLab = "";

    await test.step("refer the test from its Results row", async () => {
      await page.goto(`/Results?accessionNumber=${accession}`, {
        waitUntil: "domcontentloaded",
      });
      await expect(row.first()).toContainText("Red Blood Cells Count (RBC)", {
        timeout: NAV_TIMEOUT,
      });
      await row.first().getByRole("button", { name: "Expand row" }).click();
      await main.getByRole("button", { name: "Refer this test" }).click();
      const lab = main.getByRole("combobox", { name: "Reference laboratory" });
      const reason = main.getByRole("combobox", { name: "Referral reason" });
      const firstLab = await firstRealOption(lab);
      referenceLab = firstLab.label;
      await lab.selectOption(firstLab.value);
      await reason.selectOption((await firstRealOption(reason)).value);
      const saved = page.waitForResponse(
        (response) =>
          /\/rest\/results-entry\/analysis\/\d+\/result$/.test(
            response.url(),
          ) && response.request().method() === "POST",
        { timeout: NAV_TIMEOUT },
      );
      await main
        .getByTestId(/^panel-\d+-primary$/)
        .getByRole("button", { name: "Save", exact: true })
        .click();
      await signIfAsked(page);
      await saved;
      await expect(row.first()).toContainText("Referred out", {
        timeout: UI_TIMEOUT,
      });
      await expect(
        main.getByRole("button", { name: "Refer this test" }),
      ).toHaveCount(0);
    });

    await test.step("Reference Lab Results lists it as sent", async () => {
      await page.goto(
        "/SampleShipment/reference-lab-results?view=outstanding",
        {
          waitUntil: "domcontentloaded",
        },
      );
      const outstanding = main.getByRole("row").filter({ hasText: accession });
      await expect(outstanding).toBeVisible({ timeout: NAV_TIMEOUT });
      await expect(outstanding).toContainText("Red Blood Cells Count (RBC)");
      await expect(outstanding).toContainText(referenceLab);
      await expect(outstanding).toContainText("Sent — awaiting acceptance");
    });
  });

  /**
   * A tube referred with two tests holds a referral for each. Dispatching the
   * tube sends both; only the first was sent, and the other stayed a draft the
   * row no longer offered to dispatch.
   */
  test("a tube referred with two tests is dispatched whole", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const accession = await orderTests(page, WHOLE_BLOOD, [RBC_TEST, WBC_TEST]);
    const main = page.getByRole("main");
    const tube = main
      .getByRole("row")
      .filter({ hasText: `${accession}-1` })
      .filter({
        has: page.getByRole("button", { name: /^(Refer Out|Options)$/ }),
      });
    const openPrepareSamples = async () => {
      await page.goto(
        `/order/clinical/collect?labNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded" },
      );
      await expect(page.getByText("Refer Out / Subcontract")).toBeVisible({
        timeout: NAV_TIMEOUT,
      });
    };

    await test.step("refer the tube out and save the step", async () => {
      await openPrepareSamples();
      await tube
        .getByRole("button", { name: "Refer Out", exact: true })
        .click();
      await main.getByRole("combobox", { name: "Reference lab" }).click();
      await page.getByRole("listbox").getByRole("option").first().click();
      const reason = page.getByLabel("Reason", { exact: true });
      await expect
        .poll(() => reason.locator("option").count(), { timeout: UI_TIMEOUT })
        .toBeGreaterThan(1);
      await reason.selectOption({ index: 1 });
      await page.getByRole("button", { name: "Save Referral" }).click();
      await expect(page.getByTestId("refer-out-pending")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await fillCollectionDateTime(page);
      const saved = page.waitForResponse(
        (r) =>
          /rest\/SamplePatientEntry$/.test(r.url()) &&
          r.request().method() === "POST",
        { timeout: NAV_TIMEOUT },
      );
      await main
        .getByRole("button", { name: "Save and next", exact: true })
        .click();
      await saved;
      await expect(page).toHaveURL(/done=/, { timeout: NAV_TIMEOUT });
      expect(await referralStatuses(page, accession)).toEqual([
        "DRAFT",
        "DRAFT",
      ]);
    });

    await test.step("Dispatch sends both referrals", async () => {
      await openPrepareSamples();
      await expect(tube).toContainText("Draft", { timeout: UI_TIMEOUT });
      await tube.getByRole("button", { name: "Options" }).click();
      await page.getByRole("menuitem", { name: "Dispatch" }).click();
      await expect(tube).toContainText("Requested", { timeout: NAV_TIMEOUT });
      expect(await referralStatuses(page, accession)).toEqual([
        "REQUESTED",
        "REQUESTED",
      ]);
    });
  });
});
