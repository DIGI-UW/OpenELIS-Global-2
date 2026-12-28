import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * An order is saved only at the end of Enter Order. Going to the next tab and
 * back to Enter Order emptied the form in every lane, because the way back
 * named no saved order and Enter Order took it for a new one. A link that opens
 * Enter Order must still start a new order, including on the page already
 * showing.
 */

const LANES = [
  {
    lane: "clinical",
    field: "#provisionalDiagnosis",
    next: /^Prepare Samples/,
  },
  { lane: "environmental", field: "#fieldNotes", next: /^Label & Store/ },
  { lane: "vector", field: "#requestorDepartment", next: /^Label & Store/ },
];

const openNewOrder = async (page: Page, lane: string) => {
  await page.goto(`/order/${lane}/enter`, { waitUntil: "domcontentloaded" });
  await expect(page.locator("#labNumber")).not.toHaveValue("", {
    timeout: NAV_TIMEOUT,
  });
  return page.locator("#labNumber").inputValue();
};

const stepButton = (page: Page, name: RegExp) =>
  page.locator(".order-stepper").getByRole("button", { name }).first();

const backToEnterOrder = async (page: Page, lane: string) => {
  const enter = new RegExp(`/order/${lane}/enter`);
  if (!enter.test(page.url())) {
    await stepButton(page, /^Enter Order/).click();
  }
  await expect(page).toHaveURL(enter, { timeout: NAV_TIMEOUT });
};

for (const { lane, field, next } of LANES) {
  test.describe(`OGC-1753 ${lane} order between its tabs`, () => {
    test("keeps an unsaved order through the next tab and back", async ({
      page,
    }) => {
      const labNumber = await openNewOrder(page, lane);
      const typed = `Kept across tabs ${lane}`;
      await page.locator(field).fill(typed);

      await stepButton(page, next).click();
      await expect(stepButton(page, /^Enter Order/)).toContainText(
        "Unsaved changes",
        { timeout: NAV_TIMEOUT },
      );
      await backToEnterOrder(page, lane);

      await expect(page.locator(field)).toHaveValue(typed, {
        timeout: NAV_TIMEOUT,
      });
      await expect(page.locator("#labNumber")).toHaveValue(labNumber);
    });

    test("keeps an unsaved order through the browser's Back button", async ({
      page,
    }) => {
      const labNumber = await openNewOrder(page, lane);
      const typed = `Kept after Back ${lane}`;
      await page.locator(field).fill(typed);

      await stepButton(page, next).click();
      if (!new RegExp(`/order/${lane}/enter`).test(page.url())) {
        await page.goBack();
      }
      await expect(page).toHaveURL(new RegExp(`/order/${lane}/enter`), {
        timeout: NAV_TIMEOUT,
      });

      await expect(page.locator(field)).toHaveValue(typed, {
        timeout: NAV_TIMEOUT,
      });
      await expect(page.locator("#labNumber")).toHaveValue(labNumber);
    });

    test("starts a new order from the side navigation on Enter Order itself", async ({
      page,
    }) => {
      const labNumber = await openNewOrder(page, lane);
      await page.locator(field).fill(`Left behind ${lane}`);

      await page.locator(`nav a[href="/order/${lane}/enter"]`).first().click();

      await expect(page.locator(field)).toHaveValue("", {
        timeout: NAV_TIMEOUT,
      });
      await expect(page.locator("#labNumber")).not.toHaveValue("", {
        timeout: NAV_TIMEOUT,
      });
      await expect(page.locator("#labNumber")).not.toHaveValue(labNumber);
    });
  });
}

const SITE = "CAMES MAN";
const REQUESTER = "Optimus Prime";
const REMEMBERED_KEY = "openelis.order.rememberedRequester";

const selectedCard = (page: Page, name: string) =>
  page.locator(".selected-entity-card").filter({ hasText: name });

const chooseSiteAndRequester = async (page: Page) => {
  await page.locator("#siteName").fill("CAMES");
  await page
    .getByRole("row")
    .filter({ hasText: SITE })
    .getByRole("button", { name: "Select" })
    .click();
  await expect(selectedCard(page, SITE)).toBeVisible({ timeout: UI_TIMEOUT });
  await page.locator("#providerName").fill("Prime");
  await page
    .getByRole("row")
    .filter({ hasText: "Prime, Optimus" })
    .getByRole("button", { name: "Select" })
    .click();
  await expect(selectedCard(page, REQUESTER)).toBeVisible({
    timeout: UI_TIMEOUT,
  });
};

const waitForNextOrder = async (page: Page, labNumber: string) => {
  await expect(page).toHaveURL(/\/order\/clinical\/enter/, {
    timeout: NAV_TIMEOUT,
  });
  await expect(page.locator("#labNumber")).not.toHaveValue("", {
    timeout: NAV_TIMEOUT,
  });
  await expect(page.locator("#labNumber")).not.toHaveValue(labNumber);
  await expect(page.locator("#siteName")).toBeVisible({ timeout: UI_TIMEOUT });
};

test.describe("OGC-1753 a new order from the side navigation", () => {
  test.beforeEach(async ({ page }) => {
    await page.goto("/order/clinical", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );
  });

  test("leaves the open order's site and requester behind on Enter Order itself", async ({
    page,
  }) => {
    const labNumber = await openNewOrder(page, "clinical");
    await chooseSiteAndRequester(page);

    await page.locator('nav a[href="/order/clinical/enter"]').first().click();

    await waitForNextOrder(page, labNumber);
    await expect(selectedCard(page, SITE)).toHaveCount(0);
    await expect(selectedCard(page, REQUESTER)).toHaveCount(0);
    await expect(page.locator("#siteName")).toHaveValue("");
  });

  test("leaves the open order's site and requester behind from the next tab", async ({
    page,
  }) => {
    const labNumber = await openNewOrder(page, "clinical");
    await chooseSiteAndRequester(page);
    await stepButton(page, /^Prepare Samples/).click();
    await expect(page).not.toHaveURL(/\/order\/clinical\/enter/, {
      timeout: NAV_TIMEOUT,
    });

    await page.locator('nav a[href="/order/clinical/enter"]').first().click();

    await waitForNextOrder(page, labNumber);
    await expect(selectedCard(page, SITE)).toHaveCount(0);
    await expect(selectedCard(page, REQUESTER)).toHaveCount(0);
    await expect(page.locator("#siteName")).toHaveValue("");
  });
});

test.describe("OGC-1753 Back and Forward around a saved order", () => {
  test("Forward to a new order's page after Back to a saved one names the saved order shown", async ({
    page,
  }) => {
    const saved = "DEV01260000000017531";
    await page.route("**/rest/order/search?labNumber=*", (route) =>
      route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          id: "17531",
          labNumber: saved,
          samples: [],
          sampleOrderItems: {
            labNo: saved,
            environmentalFields: { workflowType: "environmental" },
          },
        }),
      }),
    );
    await page.route(`**/rest/order/${saved}/attachments`, (route) =>
      route.fulfill({
        status: 200,
        contentType: "application/json",
        body: "[]",
      }),
    );

    await page.goto(`/order/environmental/enter?labNumber=${saved}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.locator(".order-saved-next-action")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });

    await page
      .locator('nav a[href="/order/environmental/enter"]')
      .first()
      .click();
    await expect(page.locator(".order-saved-next-action")).toBeHidden({
      timeout: NAV_TIMEOUT,
    });

    await page.goBack();
    await expect(page.locator(".order-saved-next-action")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });

    await page.goForward();
    await expect(page).toHaveURL(
      new RegExp(`/order/environmental/enter\\?order=${saved}$`),
      { timeout: NAV_TIMEOUT },
    );
    await expect(page.locator(".order-saved-next-action")).toBeVisible();
  });
});

/**
 * The environmental and vector requester is the Requestor contact, which
 * "Remember this site and requester" left out: the next order kept the site
 * and lost the requestor.
 */
test.describe("OGC-1753 Remember on an environmental order", () => {
  test("carries the site and the requestor into the next environmental and vector order", async ({
    page,
  }) => {
    const lastName = `Remembered${Date.now()}`;
    await page.goto("/order/environmental", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );
    const labNumber = await openNewOrder(page, "environmental");
    await page.locator("#siteName").fill("CAMES");
    await page
      .getByRole("row")
      .filter({ hasText: SITE })
      .getByRole("button", { name: "Select" })
      .click();
    await expect(selectedCard(page, SITE)).toBeVisible({ timeout: UI_TIMEOUT });
    await page.locator("#requestorFirstName").fill("Amina");
    await page.locator("#requestorLastName").fill(lastName);
    await page.locator('label[for="rememberSiteAndRequester"]').click();
    await expect(page.locator("#rememberSiteAndRequester")).toBeChecked();

    await page
      .locator('nav a[href="/order/environmental/enter"]')
      .first()
      .click();

    await expect(page.locator("#labNumber")).not.toHaveValue(labNumber, {
      timeout: NAV_TIMEOUT,
    });
    await expect(selectedCard(page, SITE)).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(page.locator("#requestorFirstName")).toHaveValue("Amina");
    await expect(page.locator("#requestorLastName")).toHaveValue(lastName);
    await expect(page.locator("#rememberSiteAndRequester")).toBeChecked();

    const vectorMenu = page.locator("#menu_vector_workflow");
    if ((await vectorMenu.getAttribute("aria-expanded")) !== "true") {
      await vectorMenu.click();
    }
    await page.locator('nav a[href="/order/vector/enter"]').first().click();

    await expect(page).toHaveURL(/\/order\/vector\/enter/, {
      timeout: NAV_TIMEOUT,
    });
    await expect(page.locator("#requestorLastName")).toHaveValue(lastName, {
      timeout: UI_TIMEOUT,
    });
  });
});

/**
 * A saved vector order took the remembered site and requestor when it was
 * opened, and Save renamed its requestor to the remembered one.
 */
test.describe("OGC-1753 a saved vector order and the remembered requester", () => {
  test("shows the order's own requestor and leaves the remembered site off", async ({
    page,
  }) => {
    const saved = "DEV01260000000017532";
    await page.route("**/rest/order/search?labNumber=*", (route) =>
      route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          id: "17532",
          labNumber: saved,
          samples: [],
          sampleOrderItems: {
            labNo: saved,
            requestorPersonId: "929",
            requestorFirstName: "Tomas",
            requestorLastName: "Walkvector",
            environmentalFields: { workflowType: "vector" },
          },
        }),
      }),
    );
    await page.route(`**/rest/order/${saved}/attachments`, (route) =>
      route.fulfill({
        status: 200,
        contentType: "application/json",
        body: "[]",
      }),
    );
    await page.goto("/order/vector", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      ([key, value]) => window.localStorage.setItem(key, value),
      [
        REMEMBERED_KEY,
        JSON.stringify({
          referringSiteId: "9000100",
          referringSiteName: SITE,
          requestorPersonId: "928",
          requestorFirstName: "Rina",
          requestorLastName: "Walkroundfour",
        }),
      ],
    );

    await page.goto(`/order/vector/enter?order=${saved}`, {
      waitUntil: "domcontentloaded",
    });
    await expect(page.locator(".order-saved-next-action")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });

    await expect(page.locator("#requestorFirstName")).toHaveValue("Tomas", {
      timeout: UI_TIMEOUT,
    });
    await expect(page.locator("#requestorLastName")).toHaveValue("Walkvector");
    await expect(page.locator("#rememberSiteAndRequester")).not.toBeChecked();
    await expect(selectedCard(page, SITE)).toHaveCount(0);

    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );
  });
});
