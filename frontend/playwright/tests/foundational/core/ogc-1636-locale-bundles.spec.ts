import fs from "fs";
import { fileURLToPath } from "url";
import { test, expect } from "../../../helpers/test-base";
import { UI_TIMEOUT } from "../../../helpers/timeouts";

// The locale files the frontend ships, read from the source tree so a new
// Transifex pull is covered without touching this spec. English is part of
// the main bundle and never downloaded on its own.
const LOCALE_CODES = fs
  .readdirSync(
    fileURLToPath(new URL("../../../../src/languages", import.meta.url)),
  )
  .filter((file) => file.endsWith(".json") && file !== "en.json")
  .map((file) => file.replace(/\.json$/, ""));

// A production build serves a locale as `/assets/messages-<code>-<hash>.js`
// (vite.config.ts names the locale chunks apart from the code chunks); the
// Vite dev server serves the JSON module itself.
function bundleCode(url: string): string | undefined {
  return LOCALE_CODES.find((code) =>
    new RegExp(
      `/(?:assets/messages-${code}-[\\w-]+\\.js|src/languages/${code}\\.json)(?:\\?|$)`,
    ).test(url),
  );
}

function recordBundles(page: import("@playwright/test").Page): string[] {
  const codes: string[] = [];
  page.on("request", (request) => {
    const code = bundleCode(request.url());
    if (code) {
      codes.push(code);
    }
  });
  return codes;
}

const ENGLISH_LABEL = "Select Locale";
const FRENCH_LABEL = "Sélectionner la langue";

async function openUserPanel(page: import("@playwright/test").Page) {
  const icon = page.locator("#user-Icon");
  await expect(icon).toBeVisible({ timeout: UI_TIMEOUT });
  if (!(await page.locator("#selector").isVisible())) {
    await icon.click();
  }
  await expect(page.locator("#selector")).toBeVisible({ timeout: UI_TIMEOUT });
}

/**
 * A language switch remounts the app, which closes the user panel, and the
 * language label lives inside it. Open the panel again before looking, and
 * retry because the remount can land after the first look.
 */
async function expectLocaleLabel(
  page: import("@playwright/test").Page,
  label: string,
) {
  await expect(async () => {
    await openUserPanel(page);
    await expect(page.getByText(label, { exact: true })).toBeVisible({
      timeout: 2_000,
    });
  }).toPass({ timeout: UI_TIMEOUT });
}

/**
 * Picks a language and waits for the server to take it as well. The switch
 * changes the signed-in session's language on the server, and that session is
 * the one every later spec in the shard uses: a switch still in flight when
 * the test ends, or one answered out of order, left it in French.
 */
async function switchLanguage(
  page: import("@playwright/test").Page,
  code: string,
) {
  await openUserPanel(page);
  const answered = page.waitForResponse((response) =>
    response.url().includes(`/Home?lang=${code}`),
  );
  await page.locator("#selector").selectOption(code);
  await answered;
}

test.describe("Locale bundles load on demand", () => {
  test("the shell starts with English only and downloads no other locale", async ({
    page,
  }) => {
    await page.addInitScript(() => {
      localStorage.setItem("locale", "en");
    });
    const downloaded = recordBundles(page);

    await page.goto("/Dashboard", { waitUntil: "domcontentloaded" });
    await openUserPanel(page);
    await expect(page.getByText(ENGLISH_LABEL, { exact: true })).toBeVisible();

    expect(downloaded, "no locale bundle for an English shell").toEqual([]);
  });

  test("switching the language downloads that locale once and translates in place", async ({
    page,
  }) => {
    await page.addInitScript(() => {
      localStorage.setItem("locale", "en");
    });
    const downloaded = recordBundles(page);
    await page.goto("/Dashboard", { waitUntil: "domcontentloaded" });

    try {
      await switchLanguage(page, "fr");
      await expectLocaleLabel(page, FRENCH_LABEL);
      expect(downloaded).toEqual(["fr"]);
      expect(await page.evaluate(() => localStorage.getItem("locale"))).toBe(
        "fr",
      );

      await switchLanguage(page, "en");
      await expectLocaleLabel(page, ENGLISH_LABEL);

      await switchLanguage(page, "fr");
      await expectLocaleLabel(page, FRENCH_LABEL);
      expect(downloaded, "a bundle is downloaded once per page").toEqual([
        "fr",
      ]);
    } finally {
      await switchLanguage(page, "en");
      await expectLocaleLabel(page, ENGLISH_LABEL);
    }
  });

  test("a stored locale is downloaded before the shell renders, and a regional code without a bundle uses its base language", async ({
    page,
  }) => {
    await page.addInitScript(() => {
      localStorage.setItem("locale", "fr-HT");
    });
    const downloaded = recordBundles(page);

    await page.goto("/Dashboard", { waitUntil: "domcontentloaded" });
    await expectLocaleLabel(page, FRENCH_LABEL);

    expect(downloaded, "the base language only").toEqual(["fr"]);
  });
});
