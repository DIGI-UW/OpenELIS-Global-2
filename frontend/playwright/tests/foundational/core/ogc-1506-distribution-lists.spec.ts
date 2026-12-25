import type { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { csrfToken } from "../../../helpers/api-session";
import {
  seedOrderForPatient,
  seedPatient,
} from "../../../helpers/seed-patient-order";
import {
  openValidationQueue,
  validateAndReleaseFirst,
} from "../../../helpers/validation-queue";
import {
  LONG_TIMEOUT,
  NAV_TIMEOUT,
  UI_TIMEOUT,
} from "../../../helpers/timeouts";

/**
 * OGC-1506 FR-B7 and FR-E2 (distribution lists).
 *
 * An administrator keeps named lists of officials on the Distribution Lists
 * page: a list needs a name that no other list holds, a member needs an email
 * address or a phone number, members are deactivated rather than deleted and
 * stay hidden until "Show inactive members" is on, and deactivating a list an
 * alert rule uses asks first, naming how many rules use it. The page is
 * walked at a laptop width (1024 px), where an open list holding a long
 * address once widened the lists table past the page and hid its last
 * columns.
 *
 * An alert rule names lists, and validating a result that matches the rule
 * sends the alert to every active member of those lists on the rule's
 * channels: once per address, never to an inactive member.
 *
 * Lists and rules are never deleted, so every list the spec creates is
 * deactivated, every rule turned off and every seeded test retired.
 */

const API = "/api/OpenELIS-Global";
const LISTS = `${API}/rest/notification/distribution-lists`;
const TC = `${API}/rest/test-catalog`;
const SERUM = "2";

type Headers = Record<string, string>;
type Stored = { id: string; version: string };
type WorklistRow = { analysisId: string; testName: string };
type SentRow = {
  ruleName: string;
  recipientType: string;
  recipientDisplayName: string;
  recipientEmail: string | null;
  recipientPhone: string | null;
  channels: { channel: string }[];
};

const run = () => Date.now().toString(36);

const rule = (name: string, overrides: Record<string, unknown> = {}) => ({
  name,
  enabled: true,
  triggerType: "ALL",
  triggerValue: null,
  componentId: null,
  sampleTypeId: null,
  notifySms: false,
  notifyEmail: true,
  notifyOrderingPhysician: false,
  notifyPatient: false,
  notifyReferringFacility: false,
  notifyCustomPhone: null,
  notifyCustomEmail: null,
  notifyRoleId: null,
  acknowledgmentRequired: false,
  distributionListIds: [],
  ...overrides,
});

async function seedTest(page: Page, headers: Headers, name: string) {
  const labUnits = await (await page.request.get(`${TC}/lab-units`)).json();
  const created = await page.request.post(`${TC}/tests`, {
    headers,
    data: {
      name,
      reportingName: name,
      code: `PWB7${Date.now().toString().slice(-6)}`,
      domain: "CLINICAL",
      labUnitId: labUnits[0].id,
      sampleTypeIds: [SERUM],
      description: name,
    },
  });
  expect(created.status(), await created.text()).toBe(201);
  return String((await created.json()).testId);
}

async function retireTest(page: Page, headers: Headers, testId: string) {
  const info = await (
    await page.request.get(`${TC}/tests/${testId}/basic-info`)
  ).json();
  await page.request.put(`${TC}/tests/${testId}/basic-info`, {
    headers,
    data: { ...info, active: false, orderable: false },
  });
}

async function addRule(
  page: Page,
  headers: Headers,
  testId: string,
  body: ReturnType<typeof rule>,
) {
  const created = await page.request.post(`${TC}/${testId}/alerts`, {
    headers,
    data: body,
  });
  expect(created.status(), await created.text()).toBe(201);
  return (await created.json()).id as string;
}

async function turnRuleOff(
  page: Page,
  headers: Headers,
  testId: string,
  ruleId: string,
) {
  const rules = (await (
    await page.request.get(`${TC}/${testId}/alerts`)
  ).json()) as (ReturnType<typeof rule> & { id: string; version: string })[];
  const stored = rules.find((r) => r.id === ruleId);
  if (stored) {
    const editable = Object.keys(rule("")) as (keyof ReturnType<typeof rule>)[];
    await page.request.put(`${TC}/${testId}/alerts/${ruleId}`, {
      headers,
      data: {
        ...Object.fromEntries(editable.map((key) => [key, stored[key]])),
        enabled: false,
        version: stored.version,
      },
    });
  }
}

async function addList(page: Page, headers: Headers, name: string) {
  const created = await page.request.post(LISTS, {
    headers,
    data: { name, description: "", mayReceiveIdentifiers: false },
  });
  expect(created.status(), await created.text()).toBe(201);
  return (await created.json()).id as string;
}

async function addMember(
  page: Page,
  headers: Headers,
  listId: string,
  member: { name: string; email?: string; phone?: string },
) {
  const created = await page.request.post(`${LISTS}/${listId}/members`, {
    headers,
    data: member,
  });
  expect(created.status(), await created.text()).toBe(201);
  return (await created.json()) as Stored;
}

async function deactivateList(page: Page, headers: Headers, listId: string) {
  const list = await (await page.request.get(`${LISTS}/${listId}`)).json();
  if (list.active) {
    await page.request.put(`${LISTS}/${listId}`, {
      headers,
      data: {
        version: list.version,
        name: list.name,
        description: list.description,
        mayReceiveIdentifiers: list.mayReceiveIdentifiers,
        active: false,
      },
    });
  }
}

/** The alerts one rule sent for one order. */
async function alertsFor(page: Page, accession: string, ruleName: string) {
  const response = await page.request.get(
    `${API}/rest/delivery/messages?product=ALERT&labNo=${encodeURIComponent(accession)}&page=1&pageSize=20`,
  );
  expect(response.status()).toBe(200);
  return ((await response.json()) as { rows: SentRow[] }).rows.filter(
    (row) => row.ruleName === ruleName,
  );
}

test.describe("Distribution lists (OGC-1506 FR-B7, FR-E2)", () => {
  test("an administrator keeps a list and its members, and is asked before deactivating a list a rule uses", async ({
    page,
  }) => {
    test.setTimeout(240_000);
    await page.setViewportSize({ width: 1024, height: 768 });
    const r = run();
    const name = `PW Lists ${r}`;
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    let listId = "";
    let testId = "";
    let ruleId = "";

    try {
      await page.goto("/MasterListsPage/notificationTriggerConfig/lists", {
        waitUntil: "domcontentloaded",
        timeout: NAV_TIMEOUT,
      });
      await expect(
        page.getByRole("tab", { name: "Distribution Lists" }),
      ).toHaveAttribute("aria-selected", "true", { timeout: NAV_TIMEOUT });

      await page.getByRole("button", { name: "Add list", exact: true }).click();
      const listModal = page.getByRole("dialog", { name: "Add list" });
      await listModal.getByRole("button", { name: "Save" }).click();
      await expect(
        listModal.getByText("Enter a name for the list."),
      ).toBeVisible();
      await listModal.locator("#list-name").fill(name);
      await listModal
        .locator("#list-description")
        .fill("Duty officers for notifiable results");
      const created = page.waitForResponse(
        (res) =>
          res.url().endsWith("/rest/notification/distribution-lists") &&
          res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await listModal.getByRole("button", { name: "Save" }).click();
      const createdResponse = await created;
      expect(createdResponse.status()).toBe(201);
      listId = (await createdResponse.json()).id;
      const row = page.getByTestId(`list-row-${listId}`);
      await expect(row).toContainText(name, { timeout: UI_TIMEOUT });
      await expect(row).toContainText("0 members");
      await expect(row).toContainText("Not used by any rule");

      await page.getByRole("button", { name: "Add list", exact: true }).click();
      await listModal.locator("#list-name").fill(name.toUpperCase());
      await listModal.getByRole("button", { name: "Save" }).click();
      await expect(
        listModal.getByText(
          `A list named "${name.toUpperCase()}" already exists.`,
        ),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await listModal.getByRole("button", { name: "Cancel" }).click();
      await expect(listModal).toBeHidden();

      await page
        .getByRole("button", { name: `Show the members of ${name}` })
        .click();
      await page.getByRole("button", { name: "Add member" }).click();
      const memberModal = page.getByRole("dialog", { name: "Add member" });
      await memberModal.locator("#member-name").fill("Officer One");
      await memberModal.getByRole("button", { name: "Save" }).click();
      await expect(
        memberModal
          .getByText("Enter an email address or a phone number.")
          .first(),
      ).toBeVisible();
      await memberModal
        .locator("#member-email")
        .fill(
          `surveillance.duty.officer.${r}@district-health-office.example.org`,
        );
      await memberModal.locator("#member-phone").fill("+256700000101");
      await memberModal.getByRole("button", { name: "Save" }).click();
      await expect(memberModal).toBeHidden({ timeout: UI_TIMEOUT });

      await page.getByRole("button", { name: "Add member" }).click();
      await memberModal.locator("#member-name").fill("Officer Two");
      await memberModal.locator("#member-email").fill(`two.${r}@example.org`);
      await memberModal.getByRole("button", { name: "Save" }).click();
      await expect(memberModal).toBeHidden({ timeout: UI_TIMEOUT });
      await expect(row).toContainText("2 members", { timeout: UI_TIMEOUT });
      expect(
        await row.evaluate((el) => {
          const content = el.closest(".cds--data-table-content")!;
          return content.scrollWidth - content.clientWidth;
        }),
        "an open list with a long address keeps the lists table inside the page",
      ).toBeLessThanOrEqual(0);

      const detail = await (
        await page.request.get(`${LISTS}/${listId}`)
      ).json();
      const two = (detail.members as { id: string; name: string }[]).find(
        (m) => m.name === "Officer Two",
      );
      expect(two, "Officer Two is stored").toBeTruthy();
      const twoRow = page.getByTestId(`member-row-${two!.id}`);
      await twoRow.getByRole("button", { name: "Deactivate" }).click();
      await expect(twoRow).toBeHidden({ timeout: UI_TIMEOUT });
      await expect(row).toContainText("1 member", { timeout: UI_TIMEOUT });
      await page.locator(`#members-inactive-${listId}_label`).click();
      await expect(twoRow).toContainText("Inactive", { timeout: UI_TIMEOUT });
      await expect(
        twoRow.getByRole("button", { name: "Reactivate" }),
      ).toBeVisible();

      const testName = `PW1506B7 ${r}`;
      testId = await seedTest(page, headers, testName);
      ruleId = await addRule(
        page,
        headers,
        testId,
        rule(`PWB7 rule ${r}`, {
          notifyCustomEmail: "qa@example.org",
          distributionListIds: [listId],
        }),
      );
      await page.reload({ waitUntil: "domcontentloaded" });
      await expect(row).toContainText(`PWB7 rule ${r}`, {
        timeout: NAV_TIMEOUT,
      });

      await page
        .getByRole("button", { name: `Show the members of ${name}` })
        .click();
      await page.getByRole("button", { name: /Deactivate list$/ }).click();
      const confirm = page.getByRole("dialog", { name: "Deactivate list" });
      await expect(
        confirm.getByText(
          "1 alert rule uses this list. A deactivated list receives no alerts. Deactivate it?",
        ),
      ).toBeVisible();
      await confirm.getByRole("button", { name: "Cancel" }).click();
      await expect(row).toContainText("Active");

      await page.getByRole("button", { name: /Deactivate list$/ }).click();
      await confirm.getByRole("button", { name: /Deactivate list$/ }).click();
      await expect(row).toBeHidden({ timeout: UI_TIMEOUT });
      await page.locator("#lists-status").selectOption("inactive");
      await expect(row).toContainText("Inactive", { timeout: UI_TIMEOUT });

      const stored = await (
        await page.request.get(`${LISTS}/${listId}`)
      ).json();
      expect(stored.active).toBe(false);
      const rules = (await (
        await page.request.get(`${TC}/${testId}/alerts`)
      ).json()) as { id: string; distributionListIds: string[] }[];
      expect(
        rules.find((x) => x.id === ruleId)?.distributionListIds,
        "the rule keeps the list it names after the list is deactivated",
      ).toEqual([listId]);
    } finally {
      if (ruleId) await turnRuleOff(page, headers, testId, ruleId);
      if (testId) await retireTest(page, headers, testId);
      if (listId) await deactivateList(page, headers, listId);
    }
  });

  test("a validated result alerts the active members of the rule's lists once per address", async ({
    page,
  }) => {
    test.setTimeout(420_000);
    const r = run();
    const headers = { "X-CSRF-Token": await csrfToken(page) };
    const catalog = (await (
      await page.request.get(
        `${API}/rest/sample-type-tests?sampleType=${SERUM}`,
      )
    ).json()) as {
      tests?: { id: string; name: string; resultType?: string }[];
    };
    const numeric = (catalog.tests ?? []).filter((t) => t.resultType === "N");
    const chosen = numeric.find((t) => t.name === "GPT/ALAT") ?? numeric[0];
    expect(chosen, "a numeric Serum test").toBeTruthy();
    const testId = chosen!.id;
    const value = "47";
    const ruleName = `PWB7 delivery ${r}`;
    let listId = "";
    let ruleId = "";

    try {
      listId = await addList(page, headers, `PW Delivery ${r}`);
      await addMember(page, headers, listId, {
        name: "Officer One",
        email: `one.${r}@example.org`,
        phone: "+256 700 000101",
      });
      await addMember(page, headers, listId, {
        name: "Officer Two",
        email: `two.${r}@example.org`,
      });
      await addMember(page, headers, listId, {
        name: "Officer Shared Phone",
        phone: "+256 (700) 000-101",
      });
      const three = await addMember(page, headers, listId, {
        name: "Officer Three",
        email: `three.${r}@example.org`,
      });
      const off = await page.request.put(
        `${LISTS}/${listId}/members/${three.id}`,
        {
          headers,
          data: {
            version: three.version,
            name: "Officer Three",
            email: `three.${r}@example.org`,
            active: false,
          },
        },
      );
      expect(off.status(), await off.text()).toBe(200);

      ruleId = await addRule(
        page,
        headers,
        testId,
        rule(ruleName, {
          triggerType: "SPECIFIC_VALUE",
          triggerValue: value,
          notifySms: true,
          notifyEmail: true,
          notifyCustomEmail: `ONE.${r}@Example.org`,
          distributionListIds: [listId],
        }),
      );

      const patient = await seedPatient(page);
      const accession = await seedOrderForPatient(page, patient, {
        sampleTypeId: SERUM,
        testIds: [testId],
      });
      const rows = (
        (await (
          await page.request.get(
            `${API}/rest/LogbookResults?labNumber=${encodeURIComponent(accession)}`,
          )
        ).json()) as { testResult: WorklistRow[] }
      ).testResult;
      expect(rows).toHaveLength(1);

      await page.goto(
        `/Results?accessionNumber=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      const field = page.getByRole("textbox", {
        name: `Result for ${rows[0].testName}`,
        exact: true,
      });
      await expect(field).toBeVisible({ timeout: NAV_TIMEOUT });
      await field.fill(value);
      const entered = page.waitForResponse(
        (res) =>
          res
            .url()
            .includes(
              `/rest/results-entry/analysis/${rows[0].analysisId}/result`,
            ) && res.request().method() === "POST",
        { timeout: LONG_TIMEOUT },
      );
      await page
        .getByRole("row")
        .filter({ has: field })
        .first()
        .getByRole("button", { name: "Save", exact: true })
        .click();
      expect((await entered).status()).toBeLessThan(300);
      expect(
        await alertsFor(page, accession, ruleName),
        "nothing goes out before validation",
      ).toHaveLength(0);

      await openValidationQueue(page, accession);
      await validateAndReleaseFirst(page);

      await expect
        .poll(async () => (await alertsFor(page, accession, ruleName)).length, {
          timeout: LONG_TIMEOUT,
        })
        .toBe(3);
      const sent = (await alertsFor(page, accession, ruleName))
        .map(
          (row) =>
            `${row.recipientType}|${row.recipientDisplayName}|${row.channels
              .map((c) => c.channel)
              .join(",")}|${row.recipientEmail || row.recipientPhone}`,
        )
        .sort();
      expect(sent).toEqual(
        [
          `TYPED_ADDRESS|ONE.${r}@Example.org|EMAIL|ONE.${r}@Example.org`,
          "DISTRIBUTION_LIST|Officer One|SMS|+256 700 000101",
          `DISTRIBUTION_LIST|Officer Two|EMAIL|two.${r}@example.org`,
        ].sort(),
      );

      await page.goto(
        `/SentMessages?product=alert&labNo=${encodeURIComponent(accession)}`,
        { waitUntil: "domcontentloaded", timeout: NAV_TIMEOUT },
      );
      const sentRows = page
        .locator('[data-testid^="sent-row-"]')
        .filter({ hasText: ruleName });
      await expect(sentRows).toHaveCount(3, { timeout: NAV_TIMEOUT });
      await expect(sentRows.filter({ hasText: "Officer One" })).toHaveCount(1);
      await expect(sentRows.filter({ hasText: "Officer Two" })).toHaveCount(1);
      await expect(sentRows.filter({ hasText: "Officer Three" })).toHaveCount(
        0,
      );
      await expect(
        sentRows.filter({ hasText: "Officer Shared Phone" }),
        "a phone number Officer One has, punctuated differently, gets no second text",
      ).toHaveCount(0);
    } finally {
      if (ruleId) await turnRuleOff(page, headers, testId, ruleId);
      if (listId) await deactivateList(page, headers, listId);
    }
  });
});
