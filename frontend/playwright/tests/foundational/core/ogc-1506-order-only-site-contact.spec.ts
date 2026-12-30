import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";
import { chooseCarbonOption } from "../../../helpers/carbon-select";

/**
 * OGC-1506 FR-B8, RD-X4: an address typed for the referring site at order
 * entry is used for that order only. The form says "Used for this order
 * only" and points to Locations & Organizations for the site's own addresses,
 * the site's own record keeps its address for every other order, and the order
 * opened again shows the address typed for it.
 *
 * Before the fix the typed email was written onto the organization itself, so
 * every later order to that site was sent to it.
 */

const SAVE_ENDPOINT = "/rest/SamplePatientEntry";
const SITE = "CAMES MAN";
const API = "/api/OpenELIS-Global/rest";

type Site = { id: string; organizationName: string; email?: string };

async function siteRecord(page: Page): Promise<Site> {
  const found = await page.request.get(
    `${API}/organization/search?search=${encodeURIComponent("CAMES")}`,
  );
  expect(found.status()).toBe(200);
  const body = (await found.json()) as { organizations?: Site[] };
  const site = (body.organizations || []).find(
    (org) => org.organizationName === SITE,
  );
  expect(site, `referring site ${SITE}`).toBeTruthy();
  return site as Site;
}

async function siteEmail(page: Page, id: string) {
  const summary = await page.request.get(`${API}/organization/${id}/summary`);
  expect(summary.status()).toBe(200);
  return ((await summary.json()) as { email?: string }).email || "";
}

async function openEnterOrder(page: Page) {
  await page.goto("/order/clinical/enter", { waitUntil: "domcontentloaded" });
  await expect(page.locator("#labNumber")).not.toHaveValue("", {
    timeout: NAV_TIMEOUT,
  });
  return page.locator("#labNumber").inputValue();
}

async function enterNewPatient(page: Page, nationalId: string) {
  const section = page.getByTestId("patient-search-section");
  await section.getByRole("button", { name: "New Patient" }).click();
  await section.locator("#nationalId").fill(nationalId);
  await section.locator("#lastName").fill("Qasite");
  await section.locator("#firstName").fill("Amani");
  await section
    .getByRole("textbox", { name: "Date of Birth" })
    .fill("12/07/1990");
  await section
    .locator("#create_patient_gender label")
    .filter({ hasText: "Female" })
    .click();
}

const siteCard = (page: Page) =>
  page.locator(".selected-entity-card").filter({ hasText: SITE });

async function chooseSite(page: Page) {
  await page.locator("#siteName").fill("CAMES");
  await page
    .getByRole("row")
    .filter({ hasText: SITE })
    .getByRole("button", { name: "Select" })
    .click();
  await expect(siteCard(page)).toBeVisible({ timeout: UI_TIMEOUT });
}

async function chooseSerumWithOneTest(page: Page) {
  const sampleSection = page.getByTestId("order-sample-test-section");
  await chooseCarbonOption(
    sampleSection.getByRole("combobox", { name: /^Sample Type/ }),
    "Serum",
  );
  const firstTest = sampleSection.locator('label[for^="test-0-"]').first();
  await expect(firstTest).toBeVisible({ timeout: LONG_TIMEOUT });
  await firstTest.click();
}

async function saveAndExit(page: Page) {
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes(SAVE_ENDPOINT) &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("button", { name: "Save and exit", exact: true })
    .click();
  await saved;
  await expect(page.locator("tr.order-highlighted")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}

test.describe("OGC-1506 FR-B8: a site address typed at order entry", () => {
  test("is used for that order only and leaves the site's record alone", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const site = await siteRecord(page);
    const sitesOwnEmail = await siteEmail(page, site.id);
    const typed = `order.only.${Date.now()}@example.org`;
    const note = page.getByTestId("site-contact-this-order-only");

    const labNumber = await openEnterOrder(page);
    await enterNewPatient(page, `QA1506B8${Date.now()}`);
    await chooseSite(page);
    await expect(note).toHaveCount(0);

    await siteCard(page).getByText("Edit details", { exact: true }).click();
    const email = page.locator("#siteContactEmail");
    await expect(email).toBeEnabled({ timeout: UI_TIMEOUT });
    await email.fill(typed);
    await expect(note).toHaveText(
      "Used for this order only. Change the facility's addresses in Locations & Organizations.",
    );
    await email.fill("");
    await expect(note).toHaveCount(0);
    await email.fill(typed);
    await expect(note).toBeVisible();

    await chooseSerumWithOneTest(page);
    await saveAndExit(page);

    await expect.poll(() => siteEmail(page, site.id)).toBe(sitesOwnEmail);

    const order = await page.request.get(
      `${API}/order/search?labNumber=${encodeURIComponent(labNumber)}`,
    );
    expect(order.status()).toBe(200);
    const items = (
      (await order.json()) as {
        sampleOrderItems?: {
          referringSiteId?: string;
          referringSiteEmail?: string;
        };
      }
    ).sampleOrderItems;
    expect(String(items?.referringSiteId)).toBe(String(site.id));
    expect(items?.referringSiteEmail).toBe(typed);

    await page.goto(
      `/order/clinical/enter?order=${encodeURIComponent(labNumber)}`,
      { waitUntil: "domcontentloaded" },
    );
    await expect(page.locator("#labNumber")).toHaveValue(labNumber, {
      timeout: NAV_TIMEOUT,
    });
    await expect(siteCard(page)).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(page.locator("#siteContactEmail")).toHaveValue(typed);
    await expect(note).toBeVisible({ timeout: UI_TIMEOUT });
  });

  test("for a site added on the order and edited after its first save stays with the order", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const stamp = Date.now();
    const newSite = `QA1506B8 Site ${stamp}`;
    const firstEmail = `site.${stamp}@example.org`;
    const edited = `edited.${stamp}@example.org`;
    const note = page.getByTestId("site-contact-this-order-only");
    const newSiteCard = page
      .locator(".selected-entity-card")
      .filter({ hasText: newSite });

    const labNumber = await openEnterOrder(page);
    await enterNewPatient(page, `QA1506B8N${stamp}`);
    await page.locator("#siteName").fill(newSite);
    await page.getByText(`+ Add new organization "${newSite}"`).click();
    await page.locator("#siteContactEmail").fill(firstEmail);
    await chooseSerumWithOneTest(page);
    const firstSave = page.waitForResponse(
      (response) =>
        response.url().includes(SAVE_ENDPOINT) &&
        response.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await page
      .getByRole("button", { name: "Save and next", exact: true })
      .click();
    await firstSave;
    await expect(page).toHaveURL(/\/order\/clinical\/collect/, {
      timeout: NAV_TIMEOUT,
    });

    await page.getByRole("button", { name: /^Back/ }).first().click();
    await expect(newSiteCard).toContainText("Selected", {
      timeout: UI_TIMEOUT,
    });
    await expect(note).toHaveCount(0);
    await newSiteCard.getByText("Edit details", { exact: true }).click();
    const email = page.locator("#siteContactEmail");
    await expect(email).toBeEnabled({ timeout: UI_TIMEOUT });
    await email.fill(edited);
    await expect(note).toBeVisible();
    await saveAndExit(page);

    const order = await page.request.get(
      `${API}/order/search?labNumber=${encodeURIComponent(labNumber)}`,
    );
    expect(order.status()).toBe(200);
    const items = (
      (await order.json()) as {
        sampleOrderItems?: {
          referringSiteId?: string;
          referringSiteEmail?: string;
        };
      }
    ).sampleOrderItems;
    expect(items?.referringSiteEmail).toBe(edited);
    await expect
      .poll(() => siteEmail(page, String(items?.referringSiteId)))
      .toBe(firstEmail);
  });
});
