import { readFileSync } from "fs";
import { test, expect, Page } from "../../../helpers/test-base";
import { SiteInformationPage } from "../../../fixtures/esig-admin";
import { text } from "../../../helpers/app-messages";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-556: the settings menus list a setting under a name, not its stored key,
 * with a yes/no value as True or False in the reader's language. Its edit page
 * keeps the server's French description while the catalogue's own description
 * is still English, whether missing from fr.json or copied there untranslated
 * by a Transifex sync; once Transifex translates it, the French text.
 */

const MENU = "/MasterListsPage/NonConformityConfigurationMenu";
const SETTING = "sortQaEvents";
const ENGLISH_DESCRIPTION = text(`siteInformation.description.${SETTING}`);
const FRENCH = JSON.parse(
  readFileSync(
    new URL("../../../../src/languages/fr.json", import.meta.url),
    "utf8",
  ),
) as Record<string, string>;
const FRENCH_NAME = FRENCH[`siteInformation.name.${SETTING}`];
const CATALOGUE_DESCRIPTION = FRENCH[`siteInformation.description.${SETTING}`];
const FRENCH_DESCRIPTION =
  CATALOGUE_DESCRIPTION && CATALOGUE_DESCRIPTION !== ENGLISH_DESCRIPTION
    ? CATALOGUE_DESCRIPTION
    : /Allumer va trier/;

async function openSetting(page: Page, locale: string, modify: RegExp) {
  await page.addInitScript(
    (code) => localStorage.setItem("locale", code),
    locale,
  );
  await page.goto(MENU, { waitUntil: "domcontentloaded" });
  const row = new SiteInformationPage(page).settingRow(
    locale === "fr" && FRENCH_NAME ? FRENCH_NAME : SETTING,
  );
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  return {
    row,
    open: async () => {
      await row.locator("label").first().click();
      await page.getByRole("button", { name: modify }).click();
    },
  };
}

test.describe("OGC-556 settings in the reader's language", () => {
  test("English lists the setting by name with True or False and opens its description", async ({
    page,
  }) => {
    const { row, open } = await openSetting(page, "en", /^Modify$/);

    await expect(
      row.getByRole("cell", { name: /^(True|False)$/ }),
    ).toBeVisible();
    await expect(
      page.getByRole("cell", { name: SETTING, exact: true }),
    ).toHaveCount(0);

    await open();
    await expect(page.getByText(ENGLISH_DESCRIPTION)).toBeVisible({
      timeout: UI_TIMEOUT,
    });
  });

  test("French shows Vrai or Faux and keeps the server's French description", async ({
    page,
  }) => {
    const { row, open } = await openSetting(page, "fr", /^Modifier$/);

    await expect(
      row.getByRole("cell", { name: /^(Vrai|Faux)$/ }),
    ).toBeVisible();

    await open();
    await expect(page.getByText(FRENCH_DESCRIPTION)).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    await expect(page.getByText(ENGLISH_DESCRIPTION)).toHaveCount(0);
  });
});
