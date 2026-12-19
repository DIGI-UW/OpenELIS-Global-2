import { test, expect, type Page } from "../../../helpers/test-base";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";
import { chooseCarbonOption } from "../../../helpers/carbon-select";
import {
  letters,
  seedPatient,
  type SeededPatient,
} from "../../../helpers/seed-patient-order";
import {
  acceptanceMode,
  prepareAndRelease,
} from "../../../helpers/prepare-and-release";

/**
 * Clinical order entry beyond the happy path covered elsewhere: the program
 * picked on Enter Order, saved with the order and shown on the results
 * worklist, and "Remember this site and requester" carrying both into the next
 * order.
 *
 * Moved from the retired Add Order screen (/SamplePatientEntry) by OGC-1239.
 * Its per-test referral is made at Prepare Samples now, which
 * ogc-1423-refer-out-prepare-samples.spec.ts covers.
 */

const API = "/api/OpenELIS-Global/rest";
const SERUM = "Serum";
const TEST_NAME = "Creatinine";
const SITE = "CAMES MAN";
const REQUESTER = "Prime, Optimus";
const REMEMBERED_KEY = "openelis.order.rememberedRequester";

const highlightedRow = (page: Page) => page.locator("tr.order-highlighted");

async function openNewOrder(page: Page): Promise<string> {
  await page.goto("/order/clinical/enter", { waitUntil: "domcontentloaded" });
  await expect(page.locator("#labNumber")).not.toHaveValue("", {
    timeout: NAV_TIMEOUT,
  });
  return page.locator("#labNumber").inputValue();
}

async function selectPatient(page: Page, patient: SeededPatient) {
  const search = page.getByTestId("order-patient-search");
  await search
    .getByRole("textbox", { name: "Last Name" })
    .fill(patient.lastName);
  await search.getByRole("button", { name: "Search", exact: true }).click();
  const row = search
    .locator('[data-cy^="patient-result-row-"]')
    .filter({ hasText: patient.nationalId });
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  await row.locator("label").first().click();
  await expect(
    page
      .getByTestId("patient-search-section")
      .getByText(`ID: ${patient.nationalId}`),
  ).toBeVisible({ timeout: NAV_TIMEOUT });
}

async function chooseSerumTest(page: Page) {
  const sampleSection = page.getByTestId("order-sample-test-section");
  await chooseCarbonOption(
    sampleSection.getByRole("combobox", { name: /^Sample Type/ }),
    SERUM,
  );
  const testLabel = sampleSection
    .locator('label[for^="test-0-"]')
    .filter({ hasText: new RegExp(`^${TEST_NAME}$`) });
  await expect(testLabel).toBeVisible({ timeout: LONG_TIMEOUT });
  await testLabel.click();
  await expect(
    sampleSection.getByRole("checkbox", { name: TEST_NAME, exact: true }),
  ).toBeChecked();
}

const selectedCard = (page: Page, name: string) =>
  page.locator(".selected-entity-card").filter({ hasText: name });

async function chooseSite(page: Page) {
  await page.locator("#siteName").fill("CAMES");
  await page
    .getByRole("row")
    .filter({ hasText: SITE })
    .getByRole("button", { name: "Select" })
    .click();
  await expect(selectedCard(page, SITE)).toBeVisible({ timeout: UI_TIMEOUT });
}

async function chooseSiteAndRequester(page: Page) {
  await chooseSite(page);
  await page.locator("#providerName").fill("Prime");
  await page
    .getByRole("row")
    .filter({ hasText: REQUESTER })
    .getByRole("button", { name: "Select" })
    .click();
  await expect(selectedCard(page, "Optimus Prime")).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}

async function storedProviderOf(page: Page, labNumber: string) {
  const order = await (
    await page.request.get(
      `${API}/order/search?labNumber=${encodeURIComponent(labNumber)}`,
    )
  ).json();
  return String(order.sampleOrderItems?.providerPersonId ?? "");
}

async function saveAndExit(page: Page, labNumber: string) {
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/SamplePatientEntry") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await page
    .getByRole("button", { name: "Save and exit", exact: true })
    .click();
  expect((await saved).status()).toBe(200);
  await expect(highlightedRow(page)).toContainText(labNumber, {
    timeout: LONG_TIMEOUT,
  });
}

async function releaseForTesting(page: Page, mode: string) {
  await highlightedRow(page).getByRole("button", { name: "Continue" }).click();
  await prepareAndRelease(page, mode);
}

test.describe("Clinical order entry: program and remembered site and requester", () => {
  test("the program picked on Enter Order is saved with the order and shown on the results worklist", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const mode = await acceptanceMode(page);
    test.skip(
      mode === "MANDATORY",
      "a mandatory acceptance checklist needs answers this walk does not give",
    );
    const patient = await seedPatient(page);
    let labNumber = "";

    await test.step("pick Cytology and enter the order", async () => {
      labNumber = await openNewOrder(page);
      await selectPatient(page, patient);
      const program = page.locator("#program");
      await program.evaluate((input) =>
        input.scrollIntoView({ block: "center" }),
      );
      await chooseCarbonOption(program, "Cytology");
      await expect(page.getByLabel("Source of Smear")).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await chooseSerumTest(page);
      await chooseSiteAndRequester(page);
      await saveAndExit(page, labNumber);
    });

    await test.step("prepare the sample and release it for testing", async () => {
      await releaseForTesting(page, mode);
    });

    await test.step("the order's test carries the program on the worklist", async () => {
      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(labNumber)}`,
        { waitUntil: "domcontentloaded" },
      );
      const row = page
        .getByRole("row")
        .filter({ hasText: labNumber })
        .filter({ hasText: `${TEST_NAME}(${SERUM})` });
      await expect(row).toHaveCount(1, { timeout: NAV_TIMEOUT });
      await row
        .getByRole("button", { name: /Expand/ })
        .first()
        .click();
      await expect(
        page.getByRole("button", { name: /Program info\s+Cytology/ }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
    });
  });

  test("Remember this site and requester carries both into the next order", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const first = await seedPatient(page);
    const second = await seedPatient(page);
    await page.goto("/order/clinical", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );

    await test.step("save an order remembering its site and requester", async () => {
      const labNumber = await openNewOrder(page);
      await expect(page.locator("#rememberSiteAndRequester")).not.toBeChecked();
      await selectPatient(page, first);
      await chooseSerumTest(page);
      await chooseSiteAndRequester(page);
      await page.locator('label[for="rememberSiteAndRequester"]').click();
      await expect(page.locator("#rememberSiteAndRequester")).toBeChecked();
      await saveAndExit(page, labNumber);
    });

    let nextLabNumber = "";
    await test.step("New Order starts from the same site and requester, untouched", async () => {
      await page
        .getByRole("button", { name: "New Order", exact: true })
        .click();
      await expect(page).toHaveURL(/\/order\/clinical\/enter/, {
        timeout: NAV_TIMEOUT,
      });
      await expect(page.locator("#labNumber")).not.toHaveValue("", {
        timeout: NAV_TIMEOUT,
      });
      nextLabNumber = await page.locator("#labNumber").inputValue();
      await expect(selectedCard(page, SITE)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await expect(selectedCard(page, "Optimus Prime")).toBeVisible();
      await expect(page.locator("#rememberSiteAndRequester")).toBeChecked();
      await expect(page.locator(".save-status-indicator")).toHaveCount(0);
    });

    await test.step("the next order is saved with them", async () => {
      await selectPatient(page, second);
      await chooseSerumTest(page);
      await saveAndExit(page, nextLabNumber);
      const saved = await (
        await page.request.get(
          `${API}/order/search?labNumber=${encodeURIComponent(nextLabNumber)}`,
        )
      ).json();
      expect(saved.sampleOrderItems).toEqual(
        expect.objectContaining({
          referringSiteName: SITE,
          providerFirstName: "Optimus",
          providerLastName: "Prime",
        }),
      );
    });
  });

  /**
   * OGC-1239: a provider typed in by hand was created again by every later save
   * of the order (Prepare Samples, Sample Check), and the order ended up
   * pointing at the copy made by its last save.
   */
  test("a provider typed in by hand is stored once, however often the order is saved", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const mode = await acceptanceMode(page);
    test.skip(
      mode === "MANDATORY",
      "a mandatory acceptance checklist needs answers this walk does not give",
    );
    const patient = await seedPatient(page);
    const firstName = `Typed${letters(6)}`;
    const lastName = `Requester${letters(6)}`;
    await page.goto("/order/clinical", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );
    let labNumber = "";
    let storedOnEnter = "";

    await test.step("enter the order with a provider who is not on file", async () => {
      labNumber = await openNewOrder(page);
      await selectPatient(page, patient);
      await chooseSerumTest(page);
      await chooseSite(page);
      await page.locator("#providerFirstName").fill(firstName);
      await page.locator("#providerLastName").fill(lastName);
      const saved = page.waitForResponse(
        (response) =>
          response.url().includes("/rest/SamplePatientEntry") &&
          response.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page
        .getByRole("button", { name: "Save and next", exact: true })
        .click();
      expect((await saved).status()).toBe(200);
      storedOnEnter = await storedProviderOf(page, labNumber);
      expect(storedOnEnter).not.toBe("");
    });

    await test.step("prepare the sample and release it, saving the order twice more", async () => {
      await prepareAndRelease(page, mode);
    });

    await test.step("the order still names the provider Enter Order stored, and there is one", async () => {
      expect(await storedProviderOf(page, labNumber)).toBe(storedOnEnter);
      const found = await (
        await page.request.get(
          `${API}/provider/search?search=${encodeURIComponent(lastName)}`,
        )
      ).json();
      const typed = (found.providers ?? []).filter(
        (provider: { firstName: string; lastName: string }) =>
          provider.firstName === firstName && provider.lastName === lastName,
      );
      expect(typed).toHaveLength(1);
    });
  });

  /**
   * OGC-1239: a provider typed in by hand was remembered by name only, so each
   * next order started from it stored that provider again.
   */
  test("a remembered provider typed in by hand is not stored again by the next order", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    const first = await seedPatient(page);
    const second = await seedPatient(page);
    const firstName = `Kept${letters(6)}`;
    const lastName = `Requester${letters(6)}`;
    await page.goto("/order/clinical", { waitUntil: "domcontentloaded" });
    await page.evaluate(
      (key) => window.localStorage.removeItem(key),
      REMEMBERED_KEY,
    );
    let storedOnFirst = "";

    await test.step("save an order with a typed provider, remembering it", async () => {
      const labNumber = await openNewOrder(page);
      await selectPatient(page, first);
      await chooseSerumTest(page);
      await chooseSite(page);
      await page.locator("#providerFirstName").fill(firstName);
      await page.locator("#providerLastName").fill(lastName);
      await page.locator('label[for="rememberSiteAndRequester"]').click();
      await saveAndExit(page, labNumber);
      storedOnFirst = await storedProviderOf(page, labNumber);
      expect(storedOnFirst).not.toBe("");
    });

    await test.step("the next order names the same provider, and there is one", async () => {
      await page
        .getByRole("button", { name: "New Order", exact: true })
        .click();
      await expect(page.locator("#labNumber")).not.toHaveValue("", {
        timeout: NAV_TIMEOUT,
      });
      const nextLabNumber = await page.locator("#labNumber").inputValue();
      await expect(selectedCard(page, `${firstName} ${lastName}`)).toBeVisible({
        timeout: UI_TIMEOUT,
      });
      await selectPatient(page, second);
      await chooseSerumTest(page);
      await saveAndExit(page, nextLabNumber);

      expect(await storedProviderOf(page, nextLabNumber)).toBe(storedOnFirst);
      const found = await (
        await page.request.get(
          `${API}/provider/search?search=${encodeURIComponent(lastName)}`,
        )
      ).json();
      expect(
        (found.providers ?? []).filter(
          (provider: { firstName: string; lastName: string }) =>
            provider.firstName === firstName && provider.lastName === lastName,
        ),
      ).toHaveLength(1);
    });
  });
});
