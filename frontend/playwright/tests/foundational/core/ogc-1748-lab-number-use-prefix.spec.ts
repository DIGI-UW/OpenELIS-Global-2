import type { Page } from "@playwright/test";
import { API_PREFIX, apiPost } from "../../../helpers/admin-ui";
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

function randomPrefix() {
  const letters = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  let prefix = "Q";
  for (let index = 0; index < 3; index++) {
    prefix += letters[Math.floor(Math.random() * letters.length)];
  }
  return prefix;
}

test.describe("OGC-1748 Lab Number Management Use Prefix", () => {
  test("unticking Use Prefix stops lab numbers carrying the prefix", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const original = await settings(page);
    const prefix = randomPrefix();
    try {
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
      ).toHaveText(
        new RegExp(`^Current Format: \\d{2}-${prefix}-\\d{3}-\\d{3}$`),
      );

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
      ).toHaveText(/^Current Format: \d{2}-\d{3}-\d{3}$/);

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
    } finally {
      await apiPost(page, SETTINGS, original);
    }
    expect(await settings(page), "the site's settings are back").toEqual(
      original,
    );
  });
});
