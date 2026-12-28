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
 * last page still fires at results entry. After a save or a switch the page
 * takes the rule's stored copy, so the rule saves and switches again without
 * a reload; a copy changed elsewhere is refused with the reason.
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
const SCREEN_TWO = `PW1821 screen two ${STAMP}`;
const TARGET_TWO = `PW1821 target two ${STAMP}`;
const TWO_CONDITIONS = `PW1821 two conditions ${STAMP}`;
const CHANGED_ELSEWHERE = (name: string) =>
  `The rule "${name}" was changed after this page loaded it. Reload the page, then make your change again.`;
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
  resultType: "D" | "N" = "D",
): Promise<void> {
  const result = await page.evaluate(
    async ({ catalog, name, sampleTypeId, options, resultType }) => {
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
              resultType,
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
    {
      catalog: CATALOG,
      name,
      sampleTypeId: SERUM_SAMPLE_TYPE_ID,
      options,
      resultType,
    },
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

/**
 * Saves the stored copy of a rule as another user would, so a copy the page
 * loaded before is older than the stored rule.
 */
async function saveElsewhere(page: Page, id: number) {
  const status = await page.evaluate(
    async ({ api, id }) => {
      const stored = (
        await (
          await fetch(`${api}/rest/reflexrules?id=${id}`, {
            credentials: "include",
          })
        ).json()
      )[0];
      const res = await fetch(`${api}/rest/reflexrule`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        },
        body: JSON.stringify(stored),
      });
      return res.status;
    },
    { api: API, id },
  );
  expect(status, "the save made elsewhere must succeed").toBe(200);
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
  row = 0,
) {
  const tests = page.waitForResponse((r) =>
    r
      .url()
      .includes(`/rest/test-display-beans?sampleType=${SERUM_SAMPLE_TYPE_ID}`),
  );
  await card
    .locator(`select[id$="_${row}_${field}"]`)
    .selectOption(SERUM_SAMPLE_TYPE_ID);
  await tests;
}

/** Fills one condition row: a select-list test equal to one of its options. */
async function fillCondition(
  page: Page,
  card: ReturnType<typeof ruleCards>,
  row: number,
  testName: string,
  option: string,
) {
  await pickSampleType(page, card, "conditionSample", row);
  await card.locator(`input[id$="_${row}_conditionTestId"]`).fill(testName);
  await card
    .locator("ul.suggestions li", { hasText: testName })
    .first()
    .click();
  await card.locator(`select[id$="_${row}_relation"]`).selectOption("EQUALS");
  await card
    .locator(`select[id$="_${row}_value"]`)
    .selectOption({ label: option });
}

/** Fills the first action row with the test the rule adds. */
async function fillAction(
  page: Page,
  card: ReturnType<typeof ruleCards>,
  testName: string,
) {
  await pickSampleType(page, card, "reflexSample");
  await card.locator('input[id$="_0_reflexTestId"]').fill(testName);
  await card
    .locator("ul.suggestions li", { hasText: testName })
    .first()
    .click();
}

const resultRow = (page: Page, testName: string) =>
  page.getByRole("main").getByRole("row").filter({ hasText: testName });

/**
 * Orders the test on a new serum sample and saves the option as its result
 * at results entry, then opens the order's results again so the tests the
 * save added are listed.
 */
async function enterResult(page: Page, testName: string, option: string) {
  const accession = await createSampleOrder(page, {
    labNo: "",
    receivedDate: "",
    receivedTime: "",
    sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    testIds: testIds[testName],
  });
  const results = `/Results?accessionNumber=${encodeURIComponent(accession)}`;
  await page.goto(results, { waitUntil: "domcontentloaded" });
  const row = resultRow(page, testName).first();
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  await row
    .locator('select[id^="unifiedResultValue-"]')
    .selectOption({ label: option });
  const saved = page.waitForResponse(
    (r) =>
      r.url().includes("/rest/results-entry/analysis/") &&
      r.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await row.getByRole("button", { name: /^save$/i }).click();
  expect((await saved).status()).toBe(200);
  await page.goto(results, { waitUntil: "domcontentloaded" });
  await expect(resultRow(page, testName).first()).toBeVisible({
    timeout: NAV_TIMEOUT,
  });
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
  const result = { request: await posted, response: await answered };
  await expect(card.getByRole("button", { name: "Submit" })).toBeEnabled({
    timeout: UI_TIMEOUT,
  });
  return result;
}

/**
 * Switches a card and waits for the answer and for the rule's stored copy,
 * which the page takes before it offers the switch again.
 */
async function switchCard(
  page: Page,
  card: ReturnType<typeof ruleCards>,
  endpoint: string,
) {
  await expect(card.getByRole("switch")).toBeEnabled({ timeout: UI_TIMEOUT });
  const answered = page.waitForResponse((r) => r.url().includes(endpoint));
  await card.locator("label.cds--toggle__label").click();
  const response = await answered;
  await expect(card.getByRole("switch")).toBeEnabled({ timeout: UI_TIMEOUT });
  return response;
}

test.describe("OGC-1821 reflex rules a page at a time", () => {
  test.beforeAll(async ({ browser }) => {
    test.setTimeout(NAV_TIMEOUT * 4);
    await withAuthedPage(browser, async (page) => {
      await page.goto("/", { waitUntil: "domcontentloaded" });
      await seedRules(page);
      await createSelectTest(page, SCREEN, ["Positive", "Negative"]);
      await createSelectTest(page, TARGET, ["Reactive", "Non-reactive"]);
      await createSelectTest(page, SCREEN_TWO, ["Positive", "Negative"]);
      await createSelectTest(page, TARGET_TWO, ["Reactive", "Non-reactive"]);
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

  test("a found rule saves, switches and saves again as itself", async ({
    page,
  }) => {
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

    const secondNote = `${note} again`;
    await card
      .getByRole("textbox", { name: "Add Internal Note" })
      .fill(secondNote);
    const savedAgain = await submitCard(page, card);
    expect(savedAgain.response.status()).toBe(200);
    expect(
      (await ruleNamed(page, ruleName(SEEDED))).actions[0].internalNote,
    ).toBe(secondNote);

    const switchedOn = await switchCard(
      page,
      card,
      `/rest/activate-reflexrule/${target.id}`,
    );
    expect(switchedOn.status()).toBe(200);
    await expect(card.getByText("Active: True")).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    expect(
      (await savedRules(page))
        .filter((r) => r.ruleName.startsWith("PW1821 paging rule") && r.active)
        .map((r) => r.ruleName),
    ).toEqual([ruleName(SEEDED)]);

    const switchedOff = await switchCard(
      page,
      card,
      `/rest/deactivate-reflexrule/${target.id}`,
    );
    expect(switchedOff.status()).toBe(200);
    await expect(card.getByText("Active: False")).toBeVisible({
      timeout: UI_TIMEOUT,
    });

    const afterSwitch = `${note} after the switch`;
    await card
      .getByRole("textbox", { name: "Add Internal Note" })
      .fill(afterSwitch);
    const savedAfterSwitch = await submitCard(page, card);
    expect(savedAfterSwitch.response.status()).toBe(200);
    const stored = await ruleNamed(page, ruleName(SEEDED));
    expect(stored.actions[0].internalNote).toBe(afterSwitch);
    expect(stored.active).toBe(false);
  });

  test("a save of a rule changed since the page loaded it says why", async ({
    page,
  }) => {
    const target = await ruleNamed(page, ruleName(SEEDED - 2));
    await openRules(page);
    await searchBox(page).fill(ruleName(SEEDED - 2));
    const card = ruleCards(page).first();
    await card.getByRole("button", { name: "View Rule" }).click();
    await saveElsewhere(page, target.id);

    const { response } = await submitCard(page, card);

    expect(response.status()).toBe(409);
    await expect(
      page.getByText(CHANGED_ELSEWHERE(ruleName(SEEDED - 2))).first(),
    ).toBeVisible({ timeout: UI_TIMEOUT });
  });

  test("a switch of a rule changed since the page loaded it says why and leaves the rule as stored", async ({
    page,
  }) => {
    const target = await ruleNamed(page, ruleName(SEEDED - 3));
    expect(target.active).toBe(false);
    await openRules(page);
    await searchBox(page).fill(ruleName(SEEDED - 3));
    const card = ruleCards(page).first();
    await saveElsewhere(page, target.id);

    const refused = await switchCard(
      page,
      card,
      `/rest/activate-reflexrule/${target.id}`,
    );

    expect(refused.status()).toBe(409);
    await expect(
      page.getByText(CHANGED_ELSEWHERE(ruleName(SEEDED - 3))).first(),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(card.getByRole("switch")).not.toBeChecked();
    expect((await ruleNamed(page, ruleName(SEEDED - 3))).active).toBe(false);
  });

  test("a condition taken off a rule stops firing, and the condition kept still fires", async ({
    page,
  }) => {
    test.setTimeout(NAV_TIMEOUT * 6);
    await openRules(page);
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = ruleCards(page).last();
    await card.getByRole("textbox", { name: "Rule Name" }).fill(TWO_CONDITIONS);
    await card.getByRole("button", { name: "View Rule" }).click();
    await card.locator('select[id$="_overall"]').selectOption("ANY");
    await fillCondition(page, card, 0, SCREEN_TWO, "Positive");
    await card.getByRole("button", { name: "Add Condition" }).click();
    await fillCondition(page, card, 1, SCREEN_TWO, "Negative");
    await fillAction(page, card, TARGET_TWO);
    expect((await submitCard(page, card)).response.status()).toBe(200);
    expect((await ruleNamed(page, TWO_CONDITIONS)).conditions).toHaveLength(2);

    await card.getByRole("button", { name: "Remove Condition" }).nth(1).click();
    await expect(card.locator('select[id$="_1_value"]')).toHaveCount(0);
    expect((await submitCard(page, card)).response.status()).toBe(200);
    expect((await ruleNamed(page, TWO_CONDITIONS)).conditions).toHaveLength(1);

    await enterResult(page, SCREEN_TWO, "Positive");
    await expect(resultRow(page, TARGET_TWO)).toHaveCount(1, {
      timeout: LONG_TIMEOUT,
    });

    await enterResult(page, SCREEN_TWO, "Negative");
    await expect(resultRow(page, TARGET_TWO)).toHaveCount(0);
  });

  test("the condition below a removed one keeps its own test and value and saves", async ({
    page,
  }) => {
    const name = `PW1821 kept below ${STAMP}`;
    await openRules(page);
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = ruleCards(page).last();
    await card.getByRole("textbox", { name: "Rule Name" }).fill(name);
    await card.getByRole("button", { name: "View Rule" }).click();
    await card.locator('select[id$="_overall"]').selectOption("ANY");
    await fillCondition(page, card, 0, SCREEN, "Positive");
    await card.getByRole("button", { name: "Add Condition" }).click();
    await fillCondition(page, card, 1, TARGET, "Reactive");
    await fillAction(page, card, TARGET_TWO);
    expect((await submitCard(page, card)).response.status()).toBe(200);

    await card
      .getByRole("button", { name: "Remove Condition" })
      .first()
      .click();

    await expect(card.locator('select[id$="_1_value"]')).toHaveCount(0);
    await expect(card.locator('input[id$="_0_conditionTestId"]')).toHaveValue(
      `${TARGET}(Serum)`,
    );
    await expect(
      card.locator('select[id$="_0_value"] option:checked'),
    ).toHaveText("Reactive");
    expect((await submitCard(page, card)).response.status()).toBe(200);
    const stored = await ruleNamed(page, name);
    expect(stored.conditions.map((c) => String(c.testId))).toEqual([
      String(testIds[TARGET]),
    ]);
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

  test("an action whose sample type changed asks for its test again, and a rule without one is refused", async ({
    page,
  }) => {
    const name = `PW1821 no action test ${STAMP}`;
    await openRules(page);
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = ruleCards(page).last();
    await card.getByRole("textbox", { name: "Rule Name" }).fill(name);
    await card.getByRole("button", { name: "View Rule" }).click();
    await card.locator('select[id$="_overall"]').selectOption("ANY");
    await fillCondition(page, card, 0, SCREEN, "Positive");
    await fillAction(page, card, TARGET);
    const actionSample = card.locator('select[id$="_0_reflexSample"]');
    const otherSampleType = await actionSample
      .locator("option")
      .evaluateAll(
        (options, serum) =>
          options
            .map((option) => (option as HTMLOptionElement).value)
            .find((value) => value !== "" && value !== serum) || "",
        SERUM_SAMPLE_TYPE_ID,
      );
    await actionSample.selectOption(otherSampleType);

    const actionTest = card.locator('input[id$="_0_reflexTestId"]');
    await expect(actionTest).toHaveValue("");
    let posted = 0;
    page.on("request", (request) => {
      if (
        request.url().endsWith("/rest/reflexrule") &&
        request.method() === "POST"
      ) {
        posted += 1;
      }
    });
    await card.getByRole("button", { name: "Submit" }).click();
    await expect(actionTest).toBeFocused();
    expect(
      await actionTest.evaluate(
        (input) => (input as HTMLInputElement).validity.valueMissing,
      ),
    ).toBe(true);
    expect(posted).toBe(0);

    const refused = await page.evaluate(
      async ({ api, body }) => {
        const res = await fetch(`${api}/rest/reflexrule`, {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
            "X-CSRF-Token": localStorage.getItem("CSRF") || "",
          },
          body: JSON.stringify(body),
        });
        return { status: res.status, body: await res.json() };
      },
      {
        api: API,
        body: {
          id: null,
          ruleName: name,
          overall: "ANY",
          toggled: true,
          active: true,
          conditions: [
            {
              sampleId: SERUM_SAMPLE_TYPE_ID,
              testId: testIds[SCREEN],
              relation: "EQUALS",
              value: "Positive",
              value2: "0",
            },
          ],
          actions: [{ sampleId: SERUM_SAMPLE_TYPE_ID, reflexTestId: "" }],
        },
      },
    );
    expect(refused.status).toBe(400);
    expect(refused.body.messageKey).toBe("reflex.error.actionIncomplete");
    expect(
      (await savedRules(page)).some((rule) => rule.ruleName === name),
    ).toBe(false);
  });

  test("a calculation asks for its final result test, and one without it is refused with the reason", async ({
    page,
  }) => {
    const loaded = page.waitForResponse((r) =>
      r.url().includes("/rest/test-calculations"),
    );
    await page.goto("/MasterListsPage/calculatedValue", {
      waitUntil: "domcontentloaded",
    });
    await loaded;
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = page.locator("div.rules").last();
    await card.locator(".cds--accordion__heading").first().click();
    await expect(card.locator('input[id$="_finalresult"]')).toHaveJSProperty(
      "required",
      true,
    );

    const refused = await page.evaluate(
      async ({ api, name }) => {
        const res = await fetch(`${api}/rest/test-calculation`, {
          method: "POST",
          credentials: "include",
          headers: {
            "Content-Type": "application/json",
            "X-CSRF-Token": localStorage.getItem("CSRF") || "",
          },
          body: JSON.stringify({
            id: null,
            name,
            sampleId: 2,
            testId: null,
            active: false,
            toggled: false,
            operations: [{ id: null, order: 0, type: "INTEGER", value: "2" }],
          }),
        });
        return { status: res.status, body: await res.json() };
      },
      { api: API, name: `PW1821 calc no final ${STAMP}` },
    );
    expect(refused.status).toBe(400);
    expect(refused.body.messageKey).toBe(
      "calculation.error.finalResultRequired",
    );
  });

  test("a calculation asks for each operation's test, and a sample type left out or named oddly is refused with the reason", async ({
    page,
  }) => {
    const loaded = page.waitForResponse((r) =>
      r.url().includes("/rest/test-calculations"),
    );
    await page.goto("/MasterListsPage/calculatedValue", {
      waitUntil: "domcontentloaded",
    });
    await loaded;
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = page.locator("div.rules").last();
    await card.locator(".cds--accordion__heading").first().click();
    await card.getByRole("button", { name: "Test Result" }).click();
    await expect(card.locator('input[id$="_0_testresult"]')).toHaveJSProperty(
      "required",
      true,
    );

    const answers = await page.evaluate(
      async ({ api, name, screen }) => {
        const post = async (path: string, body: unknown) => {
          const res = await fetch(`${api}${path}`, {
            method: "POST",
            credentials: "include",
            headers: {
              "Content-Type": "application/json",
              "X-CSRF-Token": localStorage.getItem("CSRF") || "",
            },
            body: JSON.stringify(body),
          });
          return { status: res.status, body: await res.json() };
        };
        return {
          calculation: await post("/rest/test-calculation", {
            id: null,
            name,
            testId: Number(screen),
            active: false,
            toggled: false,
            operations: [{ id: null, order: 0, type: "INTEGER", value: "2" }],
          }),
          reflex: await post("/rest/reflexrule", {
            id: null,
            ruleName: name,
            overall: "ANY",
            toggled: false,
            active: false,
            conditions: [
              {
                sampleId: "serum",
                testId: screen,
                relation: "EQUALS",
                value: "Positive",
                value2: "0",
              },
            ],
            actions: [{ sampleId: "2", reflexTestId: screen }],
          }),
        };
      },
      {
        api: API,
        name: `PW1821 odd sample type ${STAMP}`,
        screen: testIds[SCREEN],
      },
    );
    expect(answers.calculation.status).toBe(400);
    expect(answers.calculation.body.messageKey).toBe(
      "calculation.error.finalSampleTypeRequired",
    );
    expect(answers.reflex.status).toBe(400);
    expect(answers.reflex.body.messageKey).toBe(
      "reflex.error.testNotOnSampleType",
    );
    expect(answers.reflex.body.messageArgs.test).toBe(SCREEN);
  });

  test("a rule whose watched test was retired while it was off is refused when switched on, and says why", async ({
    page,
  }) => {
    const retired = `PW1821 retired ${STAMP}`;
    const name = `PW1821 watches retired ${STAMP}`;
    await page.goto("/", { waitUntil: "domcontentloaded" });
    await createSelectTest(page, retired, ["Positive", "Negative"]);
    const setUp = await page.evaluate(
      async ({ api, catalog, name, watched, added, serum }) => {
        const headers = {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        };
        const saved = await fetch(`${api}/rest/reflexrule`, {
          method: "POST",
          credentials: "include",
          headers,
          body: JSON.stringify({
            id: null,
            ruleName: name,
            overall: "ANY",
            toggled: false,
            active: false,
            conditions: [
              {
                sampleId: serum,
                testId: watched,
                relation: "EQUALS",
                value: "Positive",
                value2: "0",
              },
            ],
            actions: [{ sampleId: serum, reflexTestId: added }],
          }),
        });
        const info = await (
          await fetch(`${catalog}/tests/${watched}/basic-info`, {
            credentials: "include",
          })
        ).json();
        const retiredTest = await fetch(
          `${catalog}/tests/${watched}/basic-info`,
          {
            method: "PUT",
            credentials: "include",
            headers,
            body: JSON.stringify({ ...info, active: false, orderable: false }),
          },
        );
        return { saved: saved.status, retired: retiredTest.status };
      },
      {
        api: API,
        catalog: CATALOG,
        name,
        watched: testIds[retired],
        added: testIds[TARGET],
        serum: SERUM_SAMPLE_TYPE_ID,
      },
    );
    expect(setUp).toEqual({ saved: 200, retired: 200 });
    const rule = await ruleNamed(page, name);
    expect(rule.active).toBe(false);

    await openRules(page);
    await searchBox(page).fill(name);
    const card = ruleCards(page).first();
    await expect(nameBox(page).first()).toHaveValue(name);
    const refused = await switchCard(
      page,
      card,
      `/rest/activate-reflexrule/${rule.id}`,
    );

    expect(refused.status()).toBe(409);
    await expect(
      page
        .getByText(
          `${retired} is not offered on the sample type chosen for it. Pick the test again.`,
        )
        .first(),
    ).toBeVisible({ timeout: UI_TIMEOUT });
    await expect(card.getByRole("switch")).not.toBeChecked();
    expect((await ruleNamed(page, name)).active).toBe(false);
  });

  test("a calculation made with Add Rule switches and saves again without a reload", async ({
    page,
  }) => {
    test.setTimeout(NAV_TIMEOUT * 3);
    const finalTest = `PW1821 calc final ${STAMP}`;
    const operandTest = `PW1821 calc operand ${STAMP}`;
    const name = `PW1821 calc saves again ${STAMP}`;
    await page.goto("/", { waitUntil: "domcontentloaded" });
    await createSelectTest(page, finalTest, [], "N");
    await createSelectTest(page, operandTest, [], "N");
    const loaded = page.waitForResponse((r) =>
      r.url().includes("/rest/test-calculations"),
    );
    await page.goto("/MasterListsPage/calculatedValue", {
      waitUntil: "domcontentloaded",
    });
    await loaded;
    await page.getByRole("button", { name: "Add Rule" }).click();
    const card = page.locator("div.rules").last();
    const place = (
      (await card.locator('input[id$="_name"]').getAttribute("id")) as string
    ).split("_")[0];
    await card.locator(`[id="${place}_name"]`).fill(name);
    await card.locator(".cds--accordion__heading").first().click();
    const pickTest = async (sample: string, box: string, testName: string) => {
      const tests = page.waitForResponse((r) =>
        r
          .url()
          .includes(
            `/rest/test-display-beans?sampleType=${SERUM_SAMPLE_TYPE_ID}`,
          ),
      );
      await card
        .locator(`select[id="${sample}"]`)
        .selectOption(SERUM_SAMPLE_TYPE_ID);
      await tests;
      await card.locator(`input[id="${box}"]`).fill(testName);
      await card
        .locator("ul.suggestions li", { hasText: testName })
        .first()
        .click();
    };
    await pickTest(`${place}_0_sample`, `${place}_0_testresult`, operandTest);
    await pickTest(`${place}_sample`, `${place}_finalresult`, finalTest);
    const submit = card.locator(`[id="submit_${place}"]`);
    const submitCard = async () => {
      const answered = page.waitForResponse(
        (r) =>
          r.url().endsWith("/rest/test-calculation") &&
          r.request().method() === "POST",
      );
      await submit.click();
      const response = await answered;
      await expect(submit).toBeEnabled({ timeout: UI_TIMEOUT });
      return response;
    };
    const stored = async () =>
      (
        (await (
          await page.request.get(`${API}/rest/test-calculations`)
        ).json()) as Array<{ id: number; name: string; active: boolean }>
      ).filter((calculation) => calculation.name === name);

    const firstSave = await submitCard();
    expect(firstSave.status()).toBe(200);
    const id = (await firstSave.json()).id as number;
    expect((await stored()).map((calculation) => calculation.id)).toEqual([id]);

    const switched = await switchCard(
      page,
      card,
      `/rest/deactivate-test-calculation/${id}`,
    );
    expect(switched.status()).toBe(200);
    await expect(card.getByRole("switch")).not.toBeChecked();
    expect((await stored())[0].active).toBe(false);

    const secondSave = await submitCard();
    expect(secondSave.status()).toBe(200);
    const afterSecond = await stored();
    expect(afterSecond).toHaveLength(1);
    expect(afterSecond[0].active).toBe(false);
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
    await fillCondition(page, card, 0, SCREEN, "Positive");
    await fillAction(page, card, TARGET);
    const { response } = await submitCard(page, card);
    expect(response.status()).toBe(200);
    const made = await ruleNamed(page, FIRING_RULE);
    expect(made.active).toBe(true);
    expect(made.conditions[0].testId).toBe(String(testIds[SCREEN]));
    expect(made.actions[0].reflexTestId).toBe(String(testIds[TARGET]));

    const switchedOff = await switchCard(
      page,
      card,
      `/rest/deactivate-reflexrule/${made.id}`,
    );
    expect(switchedOff.status()).toBe(200);
    expect((await ruleNamed(page, FIRING_RULE)).active).toBe(false);
    const switchedOn = await switchCard(
      page,
      card,
      `/rest/activate-reflexrule/${made.id}`,
    );
    expect(switchedOn.status()).toBe(200);
    await card
      .getByRole("textbox", { name: "Add Internal Note" })
      .fill(`PW1821 made note ${STAMP}`);
    const savedAgain = await submitCard(page, card);
    expect(JSON.parse(savedAgain.request.postData() || "{}").id).toBe(made.id);
    expect(savedAgain.response.status()).toBe(200);
    const remade = await ruleNamed(page, FIRING_RULE);
    expect(remade.active).toBe(true);
    expect(remade.actions[0].internalNote).toBe(`PW1821 made note ${STAMP}`);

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
