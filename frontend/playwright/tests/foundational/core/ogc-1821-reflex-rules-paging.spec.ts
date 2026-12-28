import { test, expect, type Page } from "../../../helpers/test-base";
import { withAuthedPage } from "../../../helpers/api-session";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1821: Reflex Tests Management drew one card per rule, all at once,
 * with no search; with 500 rules the page took about 18 s to settle and each
 * keystroke about 1.4 s to show. The rules now come a page at a time and a
 * rule can be found by name or by a test its conditions read or its actions
 * order. Handlers stay keyed on the rule itself, so a rule found on a later
 * page is saved and switched as itself, and a rule made from Add Rule on the
 * last page still fires at results entry.
 *
 * The paging rules have fixed names and are made only when missing, so
 * repeated runs on a long-lived server do not pile up rules (the app has no
 * delete). They are switched off and can never fire (greater than 999999).
 *
 * Run with:
 *   cd frontend && npm run pw:test:core-foundational -- ogc-1821-reflex-rules-paging
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";
const SEEDED = 21;
const STAMP = Date.now().toString().slice(-8);
const SCREEN = `PW1821 screen ${STAMP}`;
const TARGET = `PW1821 target ${STAMP}`;
const FIRING_RULE = `PW1821 fires ${STAMP}`;
const ruleName = (n: number) =>
  `PW1821 paging rule ${String(n).padStart(2, "0")}`;

interface SavedRule {
  id: number;
  ruleName: string;
  active: boolean;
  conditions: Array<{ sampleId: string; testId: string }>;
  actions: Array<{
    sampleId: string;
    reflexTestId: string;
    internalNote: string;
  }>;
}

async function savedRules(page: Page): Promise<SavedRule[]> {
  const response = await page.request.get(`${API}/rest/reflexrules`);
  expect(response.ok()).toBe(true);
  return response.json();
}

async function ruleNamed(page: Page, name: string): Promise<SavedRule> {
  const found = (await savedRules(page)).find((rule) => rule.ruleName === name);
  expect(found, `${name} must be saved`).toBeTruthy();
  return found as SavedRule;
}

/** Saves the switched-off paging rules that are not there yet. */
async function seedRules(page: Page) {
  const existing = new Set((await savedRules(page)).map((r) => r.ruleName));
  const missing = Array.from({ length: SEEDED }, (_, i) =>
    ruleName(i + 1),
  ).filter((name) => !existing.has(name));
  if (missing.length === 0) {
    return;
  }
  const result = await page.evaluate(
    async ({ api, sampleTypeId, names }) => {
      const tests = await (
        await fetch(
          `${api}/rest/test-display-beans-map?samplesTypes=${sampleTypeId}`,
          { credentials: "include" },
        )
      ).json();
      const numeric = (tests[sampleTypeId] || []).filter(
        (t) => t.resultType === "N" && t.components?.length,
      );
      if (numeric.length < 2) {
        return { error: "two numeric Serum tests are needed" };
      }
      for (const name of names) {
        const res = await fetch(`${api}/rest/reflexrule`, {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
            "X-CSRF-Token": localStorage.getItem("CSRF") || "",
          },
          body: JSON.stringify({
            id: null,
            ruleName: name,
            overall: "ANY",
            toggled: true,
            active: false,
            analyteId: null,
            conditions: [
              {
                id: null,
                sampleId: sampleTypeId,
                testName: "",
                testId: numeric[0].id,
                relation: "GREATER_THAN",
                value: "999999",
                value2: "0",
                testAnalyteId: null,
                componentId: null,
              },
            ],
            actions: [
              {
                id: null,
                sampleId: sampleTypeId,
                reflexTestName: "",
                reflexTestId: numeric[1].id,
                internalNote: "",
                externalNote: "",
                addNotification: "Y",
                testReflexId: null,
              },
            ],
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
  expect(result.error, "the paging rules must save").toBeUndefined();
}

/**
 * How many saved rules a search should find: by rule name, or by the name of
 * a test a condition reads or an action orders.
 */
async function rulesFoundBy(page: Page, search: string): Promise<number> {
  const rules = await savedRules(page);
  const sampleTypes = [
    ...new Set(
      rules.flatMap((rule) =>
        [...rule.conditions, ...rule.actions]
          .map((item) => item.sampleId)
          .filter(Boolean),
      ),
    ),
  ];
  const tests = (await (
    await page.request.get(
      `${API}/rest/test-display-beans-map?samplesTypes=${sampleTypes.join(",")}`,
    )
  ).json()) as Record<string, Array<{ id: string; value: string }>>;
  const nameOf = (sampleId: string, testId: string) =>
    (tests[sampleId] || []).find((t) => String(t.id) === String(testId))
      ?.value || "";
  const wanted = search.toLowerCase();
  return rules.filter(
    (rule) =>
      rule.ruleName.toLowerCase().includes(wanted) ||
      rule.conditions.some((c) =>
        nameOf(c.sampleId, c.testId).toLowerCase().includes(wanted),
      ) ||
      rule.actions.some((a) =>
        nameOf(a.sampleId, a.reflexTestId).toLowerCase().includes(wanted),
      ),
  ).length;
}

/** Creates an active single-component select-list test on serum. */
async function createSelectTest(
  page: Page,
  name: string,
  options: string[],
): Promise<void> {
  const result = await page.evaluate(
    async ({ catalog, name, sampleTypeId, options }) => {
      const headers = {
        "Content-Type": "application/json",
        "X-CSRF-Token": localStorage.getItem("CSRF") || "",
      };
      const call = (url: string, method: string, body?: unknown) =>
        fetch(url, {
          method,
          credentials: "include",
          headers,
          body: body === undefined ? undefined : JSON.stringify(body),
        });
      const labUnits = await (await call(`${catalog}/lab-units`, "GET")).json();
      const created = await call(`${catalog}/tests`, "POST", {
        name,
        reportingName: name,
        code: name.replace(/\W/g, "").slice(-12),
        labUnitId: Array.isArray(labUnits) && labUnits[0]?.id,
        sampleTypeIds: [sampleTypeId],
        domain: "CLINICAL",
        orderable: true,
      });
      if (!created.ok) {
        return { error: `create ${created.status}` };
      }
      const testId = (await created.json()).testId as string;
      const configured = await call(
        `${catalog}/tests/${testId}/sample-results`,
        "PUT",
        {
          testId,
          components: [
            {
              code: "PRIMARY",
              label: name,
              displayOrder: 0,
              resultType: "D",
              isPrimary: true,
              showOnReport: true,
              interpretations: [],
              options: options.map((value, index) => ({
                value,
                sortOrder: index + 1,
                normal: false,
              })),
            },
          ],
        },
      );
      if (!configured.ok) {
        return { error: `sample-results ${configured.status}` };
      }
      const activated = await call(
        `${catalog}/tests/${testId}/activate`,
        "POST",
        {},
      );
      return activated.ok
        ? { testId }
        : { error: `activate ${activated.status}` };
    },
    { catalog: CATALOG, name, sampleTypeId: SERUM_SAMPLE_TYPE_ID, options },
  );
  expect(result.error, `${name} setup must succeed`).toBeUndefined();
  testIds[name] = result.testId as string;
}

const testIds: Record<string, string> = {};

async function deactivate(page: Page, id: number) {
  await page.evaluate(
    async ({ api, id }) => {
      await fetch(`${api}/rest/deactivate-reflexrule/${id}`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        },
        body: "{}",
      });
    },
    { api: API, id },
  );
}

const ruleCards = (page: Page) => page.locator("div.rules");
const nameBox = (page: Page) =>
  ruleCards(page).getByRole("textbox", { name: "Rule Name" });
const searchBox = (page: Page) =>
  page.getByRole("searchbox", { name: "Search reflex rules" });
const itemRange = (page: Page) =>
  page.locator(".cds--pagination__left .cds--pagination__text").last();

/** Opens the page once the saved rules and their tests have arrived. */
async function openRules(page: Page) {
  const loaded = page.waitForResponse((r) =>
    r.url().includes("/rest/test-display-beans-map"),
  );
  await page.goto("/MasterListsPage/reflex", { waitUntil: "domcontentloaded" });
  await loaded;
  await expect(itemRange(page)).toHaveText(/^1-20 of \d+ items$/, {
    timeout: NAV_TIMEOUT,
  });
}

/**
 * Picks Serum on a card's condition or action and waits for its tests, since
 * the test search filters the list it has when the name is typed.
 */
async function pickSampleType(
  page: Page,
  card: ReturnType<typeof ruleCards>,
  field: "conditionSample" | "reflexSample",
) {
  const tests = page.waitForResponse((r) =>
    r
      .url()
      .includes(`/rest/test-display-beans?sampleType=${SERUM_SAMPLE_TYPE_ID}`),
  );
  await card
    .locator(`select[id$="_0_${field}"]`)
    .selectOption(SERUM_SAMPLE_TYPE_ID);
  await tests;
}

/** Saves a found card and waits for the answer, which is returned. */
async function submitCard(page: Page, card: ReturnType<typeof ruleCards>) {
  const posted = page.waitForRequest(
    (r) => r.url().endsWith("/rest/reflexrule") && r.method() === "POST",
  );
  const answered = page.waitForResponse((r) =>
    r.url().endsWith("/rest/reflexrule"),
  );
  await card.getByRole("button", { name: "Submit" }).click();
  return { request: await posted, response: await answered };
}

test.describe("OGC-1821 reflex rules a page at a time", () => {
  test.beforeAll(async ({ browser }) => {
    test.setTimeout(NAV_TIMEOUT * 4);
    await withAuthedPage(browser, async (page) => {
      await page.goto("/", { waitUntil: "domcontentloaded" });
      await seedRules(page);
      await createSelectTest(page, SCREEN, ["Positive", "Negative"]);
      await createSelectTest(page, TARGET, ["Reactive", "Non-reactive"]);
    });
  });

  test.afterAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      await page.goto("/", { waitUntil: "domcontentloaded" });
      for (const rule of await savedRules(page)) {
        if (rule.ruleName.startsWith("PW1821 ") && rule.active) {
          await deactivate(page, rule.id);
        }
      }
    });
  });

  test("shows one page of rules and finds a rule by name or by a test it uses", async ({
    page,
  }) => {
    await openRules(page);
    await expect(ruleCards(page)).toHaveCount(20);

    await searchBox(page).fill(ruleName(SEEDED));
    await expect(ruleCards(page)).toHaveCount(1);
    await expect(nameBox(page)).toHaveValue(ruleName(SEEDED));
    await expect(itemRange(page)).toHaveText("1-1 of 1 items");

    const seeded = await ruleNamed(page, ruleName(SEEDED));
    const tests = (await (
      await page.request.get(
        `${API}/rest/test-display-beans?sampleType=${SERUM_SAMPLE_TYPE_ID}`,
      )
    ).json()) as Array<{ id: string; value: string }>;
    const actionTest = tests.find(
      (t) => String(t.id) === String(seeded.actions[0].reflexTestId),
    )?.value as string;
    const expected = await rulesFoundBy(page, actionTest);
    await searchBox(page).fill(actionTest);
    await expect(itemRange(page)).toHaveText(
      `1-${Math.min(expected, 20)} of ${expected} items`,
    );

    await searchBox(page).fill("PW1821 no such rule");
    await expect(ruleCards(page)).toHaveCount(0);
    await expect(
      page.getByText('No reflex rule matches "PW1821 no such rule".'),
    ).toBeVisible();
  });

  test("a found rule saves and switches as itself", async ({ page }) => {
    const target = await ruleNamed(page, ruleName(SEEDED));
    await openRules(page);
    await searchBox(page).fill(ruleName(SEEDED));
    const card = ruleCards(page).first();

    await card.getByRole("button", { name: "View Rule" }).click();
    const note = `PW1821 note ${STAMP}`;
    await card.getByRole("textbox", { name: "Add Internal Note" }).fill(note);
    const { request, response } = await submitCard(page, card);
    expect(JSON.parse(request.postData() || "{}").id).toBe(target.id);
    expect(response.status()).toBe(200);
    await expect(page.getByText("Successfully saved").first()).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    expect(
      (await ruleNamed(page, ruleName(SEEDED))).actions[0].internalNote,
    ).toBe(note);

    const switchedOn = page.waitForResponse((r) =>
      r.url().includes(`/rest/activate-reflexrule/${target.id}`),
    );
    await card.locator("label.cds--toggle__label").click();
    expect((await switchedOn).status()).toBe(200);
    await expect(card.getByText("Active: True")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    expect(
      (await savedRules(page))
        .filter((r) => r.ruleName.startsWith("PW1821 paging rule") && r.active)
        .map((r) => r.ruleName),
    ).toEqual([ruleName(SEEDED)]);

    const switchedOff = page.waitForResponse((r) =>
      r.url().includes(`/rest/deactivate-reflexrule/${target.id}`),
    );
    await card.locator("label.cds--toggle__label").click();
    expect((await switchedOff).status()).toBe(200);
    await expect(card.getByText("Active: False")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
  });

  test("a refused save says why", async ({ page }) => {
    await openRules(page);
    await searchBox(page).fill(ruleName(SEEDED - 1));
    const card = ruleCards(page).first();
    await nameBox(page).fill(ruleName(SEEDED));
    await card.getByRole("button", { name: "View Rule" }).click();

    const { response } = await submitCard(page, card);

    expect(response.status()).toBe(400);
    await expect(
      page
        .getByText(
          `A rule named "${ruleName(SEEDED)}" already exists and is switched off.`,
        )
        .first(),
    ).toBeVisible({ timeout: UI_TIMEOUT });
  });

  test("a rule made from Add Rule opens on the last page and fires at results entry", async ({
    page,
  }) => {
    test.setTimeout(NAV_TIMEOUT * 4);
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
    const card = ruleCards(page).last();
    await expect(card.getByRole("textbox", { name: "Rule Name" })).toHaveValue(
      "",
    );

    await card.getByRole("textbox", { name: "Rule Name" }).fill(FIRING_RULE);
    await card.getByRole("button", { name: "View Rule" }).click();
    await card.locator('select[id$="_overall"]').selectOption("ANY");
    await pickSampleType(page, card, "conditionSample");
    await card.locator('input[id$="_0_conditionTestId"]').fill(SCREEN);
    await card
      .locator("ul.suggestions li", { hasText: SCREEN })
      .first()
      .click();
    await card.locator('select[id$="_0_relation"]').selectOption("EQUALS");
    await card
      .locator('select[id$="_0_value"]')
      .selectOption({ label: "Positive" });
    await pickSampleType(page, card, "reflexSample");
    await card.locator('input[id$="_0_reflexTestId"]').fill(TARGET);
    await card
      .locator("ul.suggestions li", { hasText: TARGET })
      .first()
      .click();
    const { response } = await submitCard(page, card);
    expect(response.status()).toBe(200);
    const made = await ruleNamed(page, FIRING_RULE);
    expect(made.active).toBe(true);
    expect(made.conditions[0].testId).toBe(String(testIds[SCREEN]));
    expect(made.actions[0].reflexTestId).toBe(String(testIds[TARGET]));

    const accession = await createSampleOrder(page, {
      labNo: "",
      receivedDate: "",
      receivedTime: "",
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
      testIds: testIds[SCREEN],
    });
    await page.goto(
      `/Results?accessionNumber=${encodeURIComponent(accession)}`,
      { waitUntil: "domcontentloaded" },
    );
    const row = page
      .getByRole("main")
      .getByRole("row")
      .filter({ hasText: SCREEN })
      .first();
    await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
    await row
      .locator('select[id^="unifiedResultValue-"]')
      .selectOption({ label: "Positive" });
    const saved = page.waitForResponse(
      (r) =>
        r.url().includes("/rest/results-entry/analysis/") &&
        r.request().method() === "POST",
      { timeout: LONG_TIMEOUT },
    );
    await row.getByRole("button", { name: /^save$/i }).click();
    await saved;

    await expect(
      page.getByRole("main").getByRole("row").filter({ hasText: TARGET }),
    ).toBeVisible({ timeout: LONG_TIMEOUT });
  });
});
