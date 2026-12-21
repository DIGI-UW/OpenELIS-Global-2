import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { withAuthedPage } from "../../../helpers/api-session";
import { createSampleOrder } from "../../../helpers/seed-tat-data";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * Reflex rules on a test that another test's reflex added (OGC-1810): every
 * rule of the added test is evaluated against its result, as when the test is
 * ordered directly.
 *
 * A screen whose Positive adds a confirm test, and three rules on the confirm
 * test, one per answer, each adding a test of its own. Before the fix only the
 * rule at the confirm test's depth in the chain was evaluated, so two of the
 * three answers added nothing.
 *
 * A malaria screen whose Positive adds a species test, and two rules on the
 * species test whose conditions must all hold ("ALL"), both on Pf. Each rule is
 * judged by its own conditions, so Pf adds both tests whether the species test
 * was added by the screen or ordered directly.
 *
 * One more ALL rule needs malaria Positive and species Pf. Results Entry saves
 * each row on its own, so the rule counts a condition met by a result already
 * saved on the sample, and adds its test once.
 */

const API = "/api/OpenELIS-Global";
const CATALOG = `${API}/rest/test-catalog`;
const SERUM_SAMPLE_TYPE_ID = "2";
const STAMP = Date.now().toString().slice(-8);

const SCREEN = `Reflex screen ${STAMP}`;
const CONFIRM = `Reflex confirm ${STAMP}`;
const TARGETS = {
  "HIV-1": `Reflex target one ${STAMP}`,
  "HIV-2": `Reflex target two ${STAMP}`,
  Both: `Reflex target both ${STAMP}`,
} as const;
type ConfirmAnswer = keyof typeof TARGETS;
const RULE_PREFIX = `OGC1810 ${STAMP}`;
const MALARIA_SCREEN = `Reflex malaria ${STAMP}`;
const SPECIES = `Reflex species ${STAMP}`;
const GAMETOCYTE = `Reflex gametocyte ${STAMP}`;
const DENSITY = `Reflex density ${STAMP}`;
const COMBINED = `Reflex combined ${STAMP}`;

interface SelectTest {
  id: string;
  componentId: string;
  answers: Record<string, string>;
}

/** Creates an active single-component select-list test on serum. */
async function createSelectTest(
  page: Page,
  name: string,
  options: string[],
): Promise<string> {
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
  return result.testId as string;
}

/** Reads the component and answer ids the reflex rule editor offers. */
async function describeTests(page: Page, ids: string[]): Promise<SelectTest[]> {
  const response = await page.request.get(
    `${API}/rest/test-display-beans?sampleType=${SERUM_SAMPLE_TYPE_ID}`,
  );
  expect(response.ok()).toBe(true);
  const beans = (await response.json()) as Array<{
    id: string;
    resultList: Array<{ id: string; value: string }>;
    components: Array<{ id: string }>;
  }>;
  return ids.map((id) => {
    const bean = beans.find((candidate) => candidate.id === id);
    expect(bean, `test ${id} is offered for serum`).toBeDefined();
    return {
      id,
      componentId: bean!.components[0].id,
      answers: Object.fromEntries(
        bean!.resultList.map((answer) => [answer.value, answer.id]),
      ),
    };
  });
}

/** Saves a rule the way the reflex rule editor posts it. */
async function saveRule(
  page: Page,
  ruleName: string,
  conditions: Array<[SelectTest, string]>,
  reflexTestId: string,
  overall: "ANY" | "ALL" = "ANY",
) {
  const status = await page.evaluate(
    async ({ api, rule }) => {
      const response = await fetch(`${api}/rest/reflexrule`, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "X-CSRF-Token": localStorage.getItem("CSRF") || "",
        },
        body: JSON.stringify(rule),
      });
      return response.status;
    },
    {
      api: API,
      rule: {
        id: null,
        ruleName,
        overall,
        toggled: true,
        active: true,
        analyteId: null,
        conditions: conditions.map(([condition, answer]) => ({
          id: null,
          sampleId: SERUM_SAMPLE_TYPE_ID,
          testName: "",
          testId: condition.id,
          relation: "EQUALS",
          value: condition.answers[answer],
          value2: "0",
          testAnalyteId: null,
          componentId: condition.componentId,
        })),
        actions: [
          {
            id: null,
            sampleId: SERUM_SAMPLE_TYPE_ID,
            reflexTestName: "",
            reflexTestId,
            internalNote: "",
            externalNote: "",
            addNotification: "Y",
            testReflexId: null,
          },
        ],
      },
    },
  );
  expect(status, `${ruleName} must save`).toBe(200);
}

const ids: Record<string, string> = {};

async function openOrder(page: Page, testId: string) {
  const now = new Date();
  const pad = (n: number) => String(n).padStart(2, "0");
  const accession = await createSampleOrder(page, {
    labNo: "",
    receivedDate: `${now.getUTCFullYear()}-${pad(now.getUTCMonth() + 1)}-${pad(now.getUTCDate())}`,
    receivedTime: `${pad(now.getUTCHours())}:${pad(now.getUTCMinutes())}`,
    sampleTypeId: SERUM_SAMPLE_TYPE_ID,
    testIds: testId,
  });
  await page.goto(`/Results?accessionNumber=${encodeURIComponent(accession)}`, {
    waitUntil: "domcontentloaded",
  });
  return page.getByRole("main");
}

/** Picks an answer on the test's row and saves the row. */
async function saveAnswer(page: Page, testName: string, answer: string) {
  const row = page
    .getByRole("main")
    .getByRole("row")
    .filter({ hasText: testName })
    .first();
  await expect(row).toBeVisible({ timeout: NAV_TIMEOUT });
  await row
    .locator('select[id^="unifiedResultValue-"]')
    .selectOption({ label: answer });
  const saved = page.waitForResponse(
    (response) =>
      response.url().includes("/rest/results-entry/analysis/") &&
      response.request().method() === "POST",
    { timeout: LONG_TIMEOUT },
  );
  await row.getByRole("button", { name: /^save$/i }).click();
  await saved;
}

function rowOf(page: Page, testName: string) {
  return page.getByRole("main").getByRole("row").filter({ hasText: testName });
}

test.describe("OGC-1810 reflex rules on a test added by a reflex", () => {
  test.beforeAll(async ({ browser }) => {
    test.setTimeout(NAV_TIMEOUT * 4);
    await withAuthedPage(browser, async (page) => {
      await page.goto("/", { waitUntil: "domcontentloaded" });
      ids.screen = await createSelectTest(page, SCREEN, [
        "Positive",
        "Negative",
      ]);
      ids.confirm = await createSelectTest(page, CONFIRM, [
        "HIV-1",
        "HIV-2",
        "Both",
        "Negative",
      ]);
      for (const [answer, name] of Object.entries(TARGETS)) {
        ids[answer] = await createSelectTest(page, name, [
          "Reactive",
          "Non-reactive",
        ]);
      }
      const [screen, confirm] = await describeTests(page, [
        ids.screen,
        ids.confirm,
      ]);
      await saveRule(
        page,
        `${RULE_PREFIX} screen`,
        [[screen, "Positive"]],
        confirm.id,
      );
      for (const answer of Object.keys(TARGETS)) {
        await saveRule(
          page,
          `${RULE_PREFIX} ${answer}`,
          [[confirm, answer]],
          ids[answer],
        );
      }
      ids.malaria = await createSelectTest(page, MALARIA_SCREEN, [
        "Positive",
        "Negative",
      ]);
      ids.species = await createSelectTest(page, SPECIES, ["Pf", "Pv"]);
      ids.gametocyte = await createSelectTest(page, GAMETOCYTE, [
        "Seen",
        "Not seen",
      ]);
      ids.density = await createSelectTest(page, DENSITY, ["Low", "High"]);
      ids.combined = await createSelectTest(page, COMBINED, ["Done"]);
      const [malaria, species] = await describeTests(page, [
        ids.malaria,
        ids.species,
      ]);
      await saveRule(
        page,
        `${RULE_PREFIX} malaria`,
        [[malaria, "Positive"]],
        species.id,
      );
      await saveRule(
        page,
        `${RULE_PREFIX} gametocyte`,
        [[species, "Pf"]],
        ids.gametocyte,
        "ALL",
      );
      await saveRule(
        page,
        `${RULE_PREFIX} density`,
        [[species, "Pf"]],
        ids.density,
        "ALL",
      );
      await saveRule(
        page,
        `${RULE_PREFIX} combined`,
        [
          [malaria, "Positive"],
          [species, "Pf"],
        ],
        ids.combined,
        "ALL",
      );
    });
  });

  test.afterAll(async ({ browser }) => {
    await withAuthedPage(browser, async (page) => {
      await page.goto("/", { waitUntil: "domcontentloaded" });
      const rules = (await (
        await page.request.get(`${API}/rest/reflexrules`)
      ).json()) as Array<{ id: number; ruleName: string }>;
      for (const rule of rules.filter((candidate) =>
        candidate.ruleName.startsWith(RULE_PREFIX),
      )) {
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
          { api: API, id: rule.id },
        );
      }
    });
  });

  for (const answer of Object.keys(TARGETS) as ConfirmAnswer[]) {
    test(`a confirm test added by the screen answers ${answer} with the test its own rule names`, async ({
      page,
    }) => {
      await openOrder(page, ids.screen);
      await saveAnswer(page, SCREEN, "Positive");
      await expect(rowOf(page, CONFIRM)).toBeVisible({
        timeout: LONG_TIMEOUT,
      });

      await saveAnswer(page, CONFIRM, answer);

      await expect(rowOf(page, TARGETS[answer])).toBeVisible({
        timeout: LONG_TIMEOUT,
      });
      for (const other of Object.keys(TARGETS) as ConfirmAnswer[]) {
        if (other !== answer) {
          await expect(rowOf(page, TARGETS[other])).toHaveCount(0, {
            timeout: UI_TIMEOUT,
          });
        }
      }
    });
  }

  test("a confirm test ordered directly still adds the test its rule names", async ({
    page,
  }) => {
    await openOrder(page, ids.confirm);
    await saveAnswer(page, CONFIRM, "HIV-1");

    await expect(rowOf(page, TARGETS["HIV-1"])).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, TARGETS.Both)).toHaveCount(0, {
      timeout: UI_TIMEOUT,
    });
  });

  test("a species test added by the screen fires both of its ALL rules on Pf", async ({
    page,
  }) => {
    await openOrder(page, ids.malaria);
    await saveAnswer(page, MALARIA_SCREEN, "Positive");
    await expect(rowOf(page, SPECIES)).toBeVisible({ timeout: LONG_TIMEOUT });

    await saveAnswer(page, SPECIES, "Pf");

    await expect(rowOf(page, GAMETOCYTE)).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, DENSITY)).toBeVisible({ timeout: LONG_TIMEOUT });
    await expect(rowOf(page, COMBINED)).toHaveCount(1, {
      timeout: LONG_TIMEOUT,
    });
  });

  test("a species test ordered directly fires both of its ALL rules on Pf, and Pv fires neither", async ({
    page,
  }) => {
    await openOrder(page, ids.species);
    await saveAnswer(page, SPECIES, "Pf");

    await expect(rowOf(page, GAMETOCYTE)).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, DENSITY)).toBeVisible({ timeout: LONG_TIMEOUT });
    await expect(rowOf(page, COMBINED)).toHaveCount(0, {
      timeout: UI_TIMEOUT,
    });

    await openOrder(page, ids.species);
    await saveAnswer(page, SPECIES, "Pv");
    await page.reload({ waitUntil: "domcontentloaded" });
    await expect(rowOf(page, SPECIES).first()).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, GAMETOCYTE)).toHaveCount(0, {
      timeout: UI_TIMEOUT,
    });
    await expect(rowOf(page, DENSITY)).toHaveCount(0, { timeout: UI_TIMEOUT });
  });

  test("a rule on two tests of one order fires once, when the second of them is saved", async ({
    page,
  }) => {
    await openOrder(page, `${ids.malaria},${ids.species}`);
    await saveAnswer(page, SPECIES, "Pf");
    await expect(rowOf(page, GAMETOCYTE)).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, COMBINED)).toHaveCount(0, {
      timeout: UI_TIMEOUT,
    });

    await saveAnswer(page, MALARIA_SCREEN, "Positive");

    await expect(rowOf(page, COMBINED)).toHaveCount(1, {
      timeout: LONG_TIMEOUT,
    });
    await page.reload({ waitUntil: "domcontentloaded" });
    await expect(rowOf(page, MALARIA_SCREEN)).toBeVisible({
      timeout: LONG_TIMEOUT,
    });
    await expect(rowOf(page, COMBINED)).toHaveCount(1, {
      timeout: UI_TIMEOUT,
    });
  });
});
