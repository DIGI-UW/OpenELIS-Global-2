import { test, expect, type Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1787: Calculated Value Tests Management drew one card per rule, all at
 * once, with no search; a few hundred rules froze the tab for over a minute.
 * The rules now come a page at a time and a rule can be found by name or by
 * the test it computes. Handlers stay keyed on the rule itself, so a rule
 * found on a later page is saved and switched as itself.
 *
 * The seed rules have fixed names and are made only when missing, so repeated
 * runs on a long-lived server do not pile up rules (the app has no delete).
 *
 * Run with:
 *   cd frontend && npm run pw:test:core-foundational -- ogc-1787-calculation-rules-paging
 */

const API = "/api/OpenELIS-Global";
const SERUM_SAMPLE_TYPE_ID = "2";
const SEEDED = 21;
const ruleName = (n: number) =>
  `PW1787 paging rule ${String(n).padStart(2, "0")}`;

interface SavedRule {
  id: number;
  name: string;
  active: boolean;
}

async function savedRules(page: Page): Promise<SavedRule[]> {
  return page.evaluate(async (api) => {
    const res = await fetch(`${api}/rest/test-calculations`, {
      credentials: "include",
    });
    return res.json();
  }, API);
}

async function ruleNamed(page: Page, name: string): Promise<SavedRule> {
  const found = (await savedRules(page)).find((rule) => rule.name === name);
  expect(found, `${name} must be saved`).toBeTruthy();
  return found as SavedRule;
}

/** Saves the inactive seed rules that are not there yet, through the API. */
async function seedRules(page: Page) {
  const existing = new Set((await savedRules(page)).map((rule) => rule.name));
  const missing = Array.from({ length: SEEDED }, (_, i) =>
    ruleName(i + 1),
  ).filter((name) => !existing.has(name));
  if (missing.length === 0) {
    return;
  }
  const result = await page.evaluate(
    async ({ api, sampleTypeId, names }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const tests = await (
        await fetch(
          `${api}/rest/test-display-beans-map?samplesTypes=${sampleTypeId}`,
          { credentials: "include" },
        )
      ).json();
      const numeric = (tests[sampleTypeId] || []).find(
        (t) => t.resultType === "N" && t.components?.length,
      );
      if (!numeric) {
        return { error: "no numeric Serum test to compute" };
      }
      for (const name of names) {
        const res = await fetch(`${api}/rest/test-calculation`, {
          method: "POST",
          credentials: "include",
          headers,
          body: JSON.stringify({
            name,
            testId: Number(numeric.id),
            componentId: numeric.components[0].id,
            sampleId: Number(sampleTypeId),
            active: false,
            toggled: false,
            note: "",
            result: "",
            operations: [{ order: 0, type: "INTEGER", value: "1" }],
          }),
        });
        if (res.status !== 200) {
          return { error: `${name}: ${res.status} ${await res.text()}` };
        }
      }
      return { error: undefined };
    },
    { api: API, sampleTypeId: SERUM_SAMPLE_TYPE_ID, names: missing },
  );
  expect(result.error, "the seed rules must save").toBeUndefined();
}

async function deactivate(page: Page, id: number) {
  await page.evaluate(
    async ({ api, id }) => {
      await fetch(`${api}/rest/deactivate-test-calculation/${id}`, {
        method: "POST",
        credentials: "include",
        headers: { "X-CSRF-Token": localStorage.getItem("CSRF") || "" },
      });
    },
    { api: API, id },
  );
}

const ruleCards = (page: Page) => page.locator("div.rules");
const searchBox = (page: Page) =>
  page.getByRole("searchbox", { name: "Search calculation rules" });
const itemRange = (page: Page) =>
  page.locator(".cds--pagination__left .cds--pagination__text").last();

/** Opens the page once the saved rules have arrived; the seed makes 20+. */
async function openRules(page: Page) {
  const loaded = page.waitForResponse((r) =>
    r.url().includes("/rest/test-calculations"),
  );
  await page.goto("/MasterListsPage/calculatedValue", {
    waitUntil: "domcontentloaded",
  });
  await loaded;
  await expect(itemRange(page)).toHaveText(/^1-20 of \d+ items$/, {
    timeout: NAV_TIMEOUT,
  });
}

test.describe("OGC-1787 calculation rules a page at a time", () => {
  test.beforeEach(async ({ page }) => {
    await page.goto("/", { waitUntil: "domcontentloaded" });
    await seedRules(page);
  });

  test.afterEach(async ({ page }) => {
    for (const rule of await savedRules(page)) {
      if (rule.name.startsWith("PW1787 paging rule") && rule.active) {
        await deactivate(page, rule.id);
      }
    }
  });

  test("shows one page of rules and finds a rule by name", async ({ page }) => {
    await openRules(page);

    await expect(ruleCards(page)).toHaveCount(20);

    await searchBox(page).fill(ruleName(SEEDED));
    await expect(ruleCards(page)).toHaveCount(1);
    await expect(
      ruleCards(page).getByRole("textbox", { name: "Calculation Name" }),
    ).toHaveValue(ruleName(SEEDED));
    await expect(itemRange(page)).toHaveText("1-1 of 1 items");

    await searchBox(page).fill("PW1787 no such rule");
    await expect(ruleCards(page)).toHaveCount(0);
    await expect(
      page.getByText('No calculation rule matches "PW1787 no such rule".'),
    ).toBeVisible();
  });

  test("a found rule stays on screen while renamed and switches on as itself", async ({
    page,
  }) => {
    const target = await ruleNamed(page, ruleName(SEEDED));
    await openRules(page);

    await searchBox(page).fill(ruleName(SEEDED));
    const card = ruleCards(page).first();
    const name = card.getByRole("textbox", { name: "Calculation Name" });
    await name.fill("PW1787 renamed while found");
    await expect(ruleCards(page)).toHaveCount(1);
    await expect(name).toHaveValue("PW1787 renamed while found");

    await openRules(page);
    await searchBox(page).fill(ruleName(SEEDED));
    const switchedOn = page.waitForResponse((r) =>
      r.url().includes(`/rest/activate-test-calculation/${target.id}`),
    );
    await card.locator("label.cds--toggle__label").click();
    await switchedOn;
    await expect(card.getByText("Active: True")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    const activeNow = (await savedRules(page))
      .filter((rule) => rule.active)
      .map((rule) => rule.name);
    expect(activeNow).toContain(ruleName(SEEDED));
    expect(activeNow.filter((n) => n.startsWith("PW1787 paging rule"))).toEqual(
      [ruleName(SEEDED)],
    );

    const switchedOff = page.waitForResponse((r) =>
      r.url().includes(`/rest/deactivate-test-calculation/${target.id}`),
    );
    await card.locator("label.cds--toggle__label").click();
    await switchedOff;
    await expect(card.getByText("Active: False")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
  });

  test("a new rule opens on the last page with the search cleared", async ({
    page,
  }) => {
    await openRules(page);
    const total = Number(
      ((await itemRange(page).innerText()).match(/of (\d+) items/) || [])[1],
    );
    await searchBox(page).fill(ruleName(5));
    await expect(ruleCards(page)).toHaveCount(1);

    await page.getByRole("button", { name: "Add Rule" }).click();

    await expect(searchBox(page)).toHaveValue("");
    const firstOnLastPage = Math.floor(total / 20) * 20 + 1;
    await expect(itemRange(page)).toHaveText(
      `${firstOnLastPage}-${total + 1} of ${total + 1} items`,
    );
    await expect(
      ruleCards(page).last().getByRole("textbox", { name: "Calculation Name" }),
    ).toHaveValue("");
  });
});
