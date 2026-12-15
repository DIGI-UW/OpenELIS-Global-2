import type { Page } from "@playwright/test";
import { API_PREFIX, apiPost } from "../../../helpers/admin-ui";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1748: on Lab Number Management, Use Prefix decides whether alphanumeric
 * lab numbers carry the prefix. Unticking it used to keep the saved prefix, so
 * order entry still generated numbers with it and refused numbers without it,
 * while the page previewed numbers without a prefix.
 *
 * The lab number format is a site-wide setting: the test puts back what it
 * found, whatever happens.
 */

const SETTINGS = "/rest/labnumbermanagement";
const SAVED = "Successfully Added/Edited";
/**
 * The six characters that count alphanumeric lab numbers are base 27
 * (IntegerUtil), so after 9 come C, D, F...
 */
const COUNT = "[0-9CDFGHJKLMNPRTVWXY]{3}-[0-9CDFGHJKLMNPRTVWXY]{3}";

type LabNumberSettings = {
  labNumberType: string;
  usePrefix: boolean;
  alphanumPrefix: string;
};

async function settings(page: Page): Promise<LabNumberSettings> {
  const response = await page.request.get(`${API_PREFIX}${SETTINGS}`);
  expect(response.status(), "the lab number settings are readable").toBe(200);
  return response.json();
}

async function openSettings(page: Page) {
  await page.goto("/MasterListsPage/labNumber", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const main = page.getByRole("main");
  await expect(main.getByText(/^Current Format: /)).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
  return main;
}

async function submit(page: Page) {
  const main = page.getByRole("main");
  await main.getByRole("button", { name: "Submit" }).click();
  await expect(page.getByText(SAVED).first()).toBeVisible({
    timeout: UI_TIMEOUT,
  });
}

/**
 * Sample Management > Print Barcode for an order numbered under an earlier
 * format: its labels still print (the label servlet used to answer "Accession
 * Number is an invalid format").
 */
async function reprintFromSampleManagement(page: Page, labNo: string) {
  await page.goto("/SampleManagement", {
    waitUntil: "domcontentloaded",
    timeout: NAV_TIMEOUT,
  });
  const main = page.getByRole("main");
  await main.getByRole("searchbox", { name: "Search Samples" }).fill(labNo);
  await main.getByRole("searchbox", { name: "Search Samples" }).press("Enter");
  await expect(main.getByText(`${labNo}-1`)).toBeVisible({
    timeout: UI_TIMEOUT,
  });
  await main
    .getByRole("row", { name: /Select all rows/ })
    .locator("label")
    .click();
  const labels = page
    .context()
    .waitForEvent("response", (response) =>
      response.url().includes("/LabelMakerServlet"),
    );
  const popup = page.waitForEvent("popup");
  await main.getByRole("button", { name: "Print Barcode" }).click();
  const response = await labels;
  expect(
    response.status(),
    `the labels of ${labNo} print after the prefix is removed`,
  ).toBe(200);
  expect(response.headers()["content-type"]).toContain("application/pdf");
  await (await popup).close();
}

function randomPrefix() {
  const letters = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  let prefix = "Q";
  for (let index = 0; index < 3; index++) {
    prefix += letters[Math.floor(Math.random() * letters.length)];
  }
  return prefix;
}

test.describe("OGC-1748 Lab Number Management Use Prefix", () => {
  let original: LabNumberSettings | undefined;

  test.beforeEach(async ({ page }) => {
    original = await settings(page);
  });

  /**
   * Puts the site's settings back in afterEach rather than a finally block: on
   * a timeout Playwright closes the page before a finally runs, which left the
   * site on Alpha Numeric for every later spec.
   */
  test.afterEach(async ({ page }) => {
    if (!original) {
      return;
    }
    await apiPost(page, SETTINGS, original);
    expect(await settings(page), "the site's settings are back").toEqual(
      original,
    );
  });

  test("unticking Use Prefix stops lab numbers carrying the prefix", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const prefix = randomPrefix();
    let main = await openSettings(page);
    await main
      .getByRole("combobox", { name: "Lab Number Type" })
      .selectOption("ALPHANUM");
    const usePrefix = main.getByRole("checkbox", { name: "Use Prefix" });
    if (!(await usePrefix.isChecked())) {
      await main.locator("label").filter({ hasText: "Use Prefix" }).click();
    }
    await expect(usePrefix).toBeChecked();
    await main.getByRole("textbox", { name: "Prefix" }).fill(prefix);
    await expect(main.getByText(/^New Format: /)).toHaveText(
      new RegExp(`^New Format: \\d{2}-${prefix}-000-000$`),
    );
    await submit(page);

    main = await openSettings(page);
    await expect(usePrefix).toBeChecked();
    await expect(main.getByRole("textbox", { name: "Prefix" })).toHaveValue(
      prefix,
    );
    await expect(
      main.getByText(/^Current Format: /),
      "new lab numbers carry the prefix",
    ).toHaveText(new RegExp(`^Current Format: \\d{2}-${prefix}-${COUNT}$`));

    const prefixed = await createSampleOrder(page, {
      labNo: "",
      receivedDate: "",
      receivedTime: "",
    });
    expect(prefixed, "an order is saved under the prefix").toContain(prefix);

    main = await openSettings(page);
    await main.locator("label").filter({ hasText: "Use Prefix" }).click();
    await expect(usePrefix).not.toBeChecked();
    await expect(main.getByText(/^New Format: /)).toHaveText(
      /^New Format: \d{2}-000-000$/,
    );
    await submit(page);

    main = await openSettings(page);
    await expect(
      usePrefix,
      "the page shows the prefix is not used",
    ).not.toBeChecked();
    const current = main.getByText(/^Current Format: /);
    await expect(
      current,
      "new lab numbers are generated without the prefix, as the preview said",
    ).toHaveText(new RegExp(`^Current Format: \\d{2}-${COUNT}$`));

    const next = ((await current.textContent()) || "")
      .replace("Current Format: ", "")
      .replaceAll("-", "");
    const check = await page.request.get(
      `${API_PREFIX}/rest/SampleEntryAccessionNumberValidation?accessionNumber=${next}&recordType=&isRequired=&projectFormName=`,
    );
    expect(
      await check.json(),
      `order entry accepts ${next}, a lab number without the prefix`,
    ).toMatchObject({ status: true });

    await reprintFromSampleManagement(page, prefixed);
  });
});
