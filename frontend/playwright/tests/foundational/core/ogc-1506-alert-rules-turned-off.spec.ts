import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1506 FR-E9: alert rules are turned off, never deleted. The Alerts
 * section of a test hides a rule that is off until "Show inactive rules" is
 * on, offers "Turn off rule" where Delete used to be, and turns a rule back
 * on from the inactive list. The API refuses a DELETE and keeps the rule.
 *
 * A rule can outlive its sample type's link to the test: it can still be
 * turned off, the list names the sample type as gone, a Turn on is refused in
 * words, and the rule is re-scoped from its edit.
 *
 * Every record the spec creates is turned off and its test retired.
 */

const API = "/api/OpenELIS-Global";
const TC = `${API}/rest/test-catalog`;

const csrfToken = async (page: Page): Promise<string> => {
  const state = await page.context().storageState();
  for (const origin of state.origins) {
    for (const item of origin.localStorage) {
      if (item.name === "CSRF") return item.value;
    }
  }
  return "";
};

const stamp = () => `${Date.now()}`.slice(-7);

const seedTest = async (
  page: Page,
  headers: Record<string, string>,
  sampleTypeIds: string[] = ["2"],
) => {
  const s = stamp();
  const name = `PW1506E9 ${s}`;
  const labUnits = await (await page.request.get(`${TC}/lab-units`)).json();
  const created = await page.request.post(`${TC}/tests`, {
    headers,
    data: {
      name,
      reportingName: name,
      code: `PWE9${s}`,
      domain: "CLINICAL",
      labUnitId: labUnits[0].id,
      sampleTypeIds,
      description: name,
    },
  });
  expect(created.status(), await created.text()).toBe(201);
  return String((await created.json()).testId);
};

const retire = async (
  page: Page,
  headers: Record<string, string>,
  testId: string,
) => {
  const info = await (
    await page.request.get(`${TC}/tests/${testId}/basic-info`)
  ).json();
  await page.request.put(`${TC}/tests/${testId}/basic-info`, {
    headers,
    data: { ...info, active: false, orderable: false },
  });
};

const ruleBody = (name: string, enabled: boolean) => ({
  name,
  enabled,
  triggerType: "CRITICAL",
  triggerValue: null,
  componentId: null,
  sampleTypeId: null,
  notifySms: false,
  notifyEmail: true,
  notifyOrderingPhysician: false,
  notifyPatient: false,
  notifyReferringFacility: false,
  notifyCustomPhone: null,
  notifyCustomEmail: "qa@example.org",
  notifyRoleId: null,
  acknowledgmentRequired: false,
});

type StoredRule = { id: string; name: string; enabled: boolean };

test.describe("Alert rules are turned off, never deleted (OGC-1506 FR-E9)", () => {
  test.beforeEach(() => test.setTimeout(180_000));

  test("a rule is turned off, hidden until Show inactive rules, and turned back on", async ({
    page,
  }) => {
    await page.goto("/");
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const testId = await seedTest(page, headers);
    const s = stamp();
    const onRule = ruleBody(`PWE9 on ${s}`, true);
    const offRule = ruleBody(`PWE9 off ${s}`, false);
    const ids: string[] = [];
    for (const body of [onRule, offRule]) {
      const created = await page.request.post(`${TC}/${testId}/alerts`, {
        headers,
        data: body,
      });
      expect(created.status()).toBe(201);
      ids.push((await created.json()).id);
    }
    const [onId, offId] = ids;
    const stored = async () =>
      (await (
        await page.request.get(`${TC}/${testId}/alerts`)
      ).json()) as StoredRule[];

    try {
      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
      });
      const section = page.getByTestId("alerts-section");
      const onRow = page.getByTestId(`alert-row-${onId}`);
      const offRow = page.getByTestId(`alert-row-${offId}`);
      const showInactive = page.getByRole("switch", {
        name: "Show inactive rules",
      });
      const showInactiveLabel = page.locator("#alerts-show-inactive_label");

      await expect(onRow).toContainText(onRule.name, { timeout: NAV_TIMEOUT });
      await expect(showInactive).toHaveAttribute("aria-checked", "false");
      await expect(offRow, "a rule that is off is hidden").toHaveCount(0);
      await expect(
        section.getByRole("button", { name: /delete/i }),
        "no rule can be deleted",
      ).toHaveCount(0);

      const turnedOff = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${onId}`) && r.request().method() === "PUT",
      );
      await onRow.getByRole("button", { name: "Turn off rule" }).click();
      expect((await turnedOff).status()).toBe(200);
      await expect(
        section.getByText(
          `${onRule.name} is turned off and sends nothing. Show inactive rules lists it.`,
        ),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(onRow).toHaveCount(0);
      await expect(
        section.getByText(
          "Every alert rule on this test is turned off. Turn on Show inactive rules to see them.",
        ),
      ).toBeVisible();
      expect(
        (await stored()).map((r) => [r.name, r.enabled]).sort(),
        "both rules are kept, both off",
      ).toEqual(
        [
          [offRule.name, false],
          [onRule.name, false],
        ].sort(),
      );

      const refused = await page.request.delete(
        `${TC}/${testId}/alerts/${offId}`,
        { headers },
      );
      expect(refused.status(), "the API offers no delete").toBe(405);
      expect((await stored()).map((r) => r.id).sort()).toEqual(
        [onId, offId].sort(),
      );

      await showInactiveLabel.click();
      await expect(showInactive).toHaveAttribute("aria-checked", "true");
      await expect(offRow).toContainText(offRule.name, { timeout: UI_TIMEOUT });
      await expect(onRow).toContainText(onRule.name);
      await expect(
        offRow.getByRole("switch", { name: "Enabled" }),
      ).toHaveAttribute("aria-checked", "false");

      const turnedOn = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${offId}`) &&
          r.request().method() === "PUT",
      );
      await offRow.getByRole("button", { name: "Turn on rule" }).click();
      expect((await turnedOn).status()).toBe(200);
      await expect(
        offRow.getByRole("button", { name: "Turn off rule" }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(
        offRow.getByRole("switch", { name: "Enabled" }),
      ).toHaveAttribute("aria-checked", "true");
      expect(
        (await stored()).find((r) => r.id === offId)?.enabled,
        "turned back on",
      ).toBe(true);

      await showInactiveLabel.click();
      await expect(onRow).toHaveCount(0);
      await expect(offRow).toContainText(offRule.name);
    } finally {
      for (const [id, body] of [
        [onId, onRule],
        [offId, offRule],
      ] as const) {
        await page.request.put(`${TC}/${testId}/alerts/${id}`, {
          headers,
          data: { ...body, enabled: false },
        });
      }
      await retire(page, headers, testId);
    }
  });

  test("a rule whose sample type left the test is turned off, named and re-scoped", async ({
    page,
  }) => {
    await page.goto("/");
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const testId = await seedTest(page, headers, ["2", "3"]);
    const rule = {
      ...ruleBody(`PWE9 plasma ${stamp()}`, true),
      sampleTypeId: "3",
    };
    const created = await page.request.post(`${TC}/${testId}/alerts`, {
      headers,
      data: rule,
    });
    expect(created.status()).toBe(201);
    const ruleId = (await created.json()).id;
    const storedRule = async () =>
      (
        (await (
          await page.request.get(`${TC}/${testId}/alerts`)
        ).json()) as (StoredRule & { sampleTypeId: string | null })[]
      ).find((r) => r.id === ruleId);

    try {
      const info = await (
        await page.request.get(`${TC}/tests/${testId}/basic-info`)
      ).json();
      const unlinked = await page.request.put(
        `${TC}/tests/${testId}/basic-info`,
        { headers, data: { ...info, sampleTypeIds: ["2"] } },
      );
      expect(unlinked.status(), await unlinked.text()).toBe(200);

      await page.goto(`/MasterListsPage/TestCatalogEditor/${testId}/alerts`, {
        waitUntil: "domcontentloaded",
      });
      const section = page.getByTestId("alerts-section");
      const row = page.getByTestId(`alert-row-${ruleId}`);
      await expect(row).toContainText("Sample type no longer on this test", {
        timeout: NAV_TIMEOUT,
      });

      const turnedOff = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${ruleId}`) &&
          r.request().method() === "PUT",
      );
      await row.getByRole("button", { name: "Turn off rule" }).click();
      expect((await turnedOff).status(), "turning off always works").toBe(200);
      await expect(row).toHaveCount(0, { timeout: UI_TIMEOUT });
      expect(await storedRule()).toMatchObject({
        enabled: false,
        sampleTypeId: "3",
      });

      await page.locator("#alerts-show-inactive_label").click();
      const refused = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${ruleId}`) &&
          r.request().method() === "PUT",
      );
      await row.getByRole("button", { name: "Turn on rule" }).click();
      expect((await refused).status()).toBe(400);
      await expect(
        section.getByText(/A rule that is on must watch a sample type/),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      expect((await storedRule())?.enabled).toBe(false);

      await page.getByTestId(`edit-alert-${ruleId}`).click();
      const modal = page.getByRole("dialog");
      const specimen = modal.locator("#alert-sample-type");
      await expect(specimen).toContainText(
        "Sample type no longer on this test",
        { timeout: UI_TIMEOUT },
      );
      await specimen.getByRole("combobox").click();
      await modal.getByRole("option", { name: "Any sample type" }).click();
      const saved = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${ruleId}`) &&
          r.request().method() === "PUT",
      );
      await modal.getByRole("button", { name: "Save" }).click();
      expect((await saved).status()).toBe(200);
      await expect(modal).toBeHidden({ timeout: UI_TIMEOUT });
      await expect(row).toContainText("Whole test", { timeout: UI_TIMEOUT });

      const turnedOn = page.waitForResponse(
        (r) =>
          r.url().endsWith(`/alerts/${ruleId}`) &&
          r.request().method() === "PUT",
      );
      await row.getByRole("button", { name: "Turn on rule" }).click();
      expect((await turnedOn).status()).toBe(200);
      await expect(
        row.getByRole("button", { name: "Turn off rule" }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      const rescoped = await storedRule();
      expect(rescoped?.enabled).toBe(true);
      expect(
        rescoped?.sampleTypeId ?? null,
        "watches every sample type",
      ).toBeNull();
    } finally {
      await page.request.put(`${TC}/${testId}/alerts/${ruleId}`, {
        headers,
        data: { ...rule, sampleTypeId: null, enabled: false },
      });
      await retire(page, headers, testId);
    }
  });
});
