import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1753 — a facility names the facility that supervises it, such as an aid
 * post's health centre, while its location stays the geographic area. The
 * link is picked on the record form, refused when it would close a loop, and
 * loaded from the import file, which says which rows load without it.
 */

const API = "/api/OpenELIS-Global";
const LOCATIONS = "/MasterListsPage/locations";

async function apiCall(
  page: Page,
  method: string,
  path: string,
  body?: unknown,
) {
  return page.evaluate(
    async ({ api, method, path, body }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      const response = await fetch(`${api}${path}`, {
        method,
        credentials: "include",
        headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      return { status: response.status, json: await response.json() };
    },
    { api: API, method, path, body },
  );
}

async function facilityType(page: Page): Promise<{ id: string; name: string }> {
  const response = await page.request.get(`${API}/rest/locations/lists`);
  expect(response.ok()).toBeTruthy();
  const types = ((await response.json()).facilityTypes || []) as Array<{
    id: string;
    name: string;
  }>;
  expect(types.length).toBeGreaterThan(0);
  return types[0];
}

async function createFacility(
  page: Page,
  typeId: string,
  name: string,
  code: string,
  supervisingFacilityId?: string,
): Promise<string> {
  const created = await apiCall(page, "POST", "/rest/locations/organizations", {
    kind: "facility",
    name,
    typeIds: [typeId],
    identifiers: [{ label: "Code", value: code, reporting: true }],
    supervisingFacilityId,
  });
  expect(created.status).toBe(201);
  return created.json.detail.row.id;
}

/**
 * The record's supervising facility, or null when it has none: the API leaves
 * null fields out of its JSON, so a missing field means no supervisor.
 */
async function supervisorOf(page: Page, id: string) {
  const response = await page.request.get(
    `${API}/rest/locations/organizations/${id}`,
  );
  expect(response.ok()).toBeTruthy();
  return (await response.json()).supervisingFacility ?? null;
}

async function idOf(page: Page, code: string): Promise<string> {
  const response = await page.request.get(
    `${API}/rest/locations/organizations?view=organizations&q=${code}&status=all`,
  );
  expect(response.ok()).toBeTruthy();
  const listed = await response.json();
  expect(listed.total).toBe(1);
  return listed.items[0].id;
}

async function deactivate(page: Page, ids: string[]) {
  if (ids.length) {
    await apiCall(page, "POST", "/rest/locations/organizations/active", {
      ids,
      active: false,
      includeChildren: true,
    });
  }
}

test.describe("OGC-1753 Supervising facility", () => {
  test("a facility's supervising facility is found by code, saved, shown again and cleared", async ({
    page,
  }) => {
    await page.goto(LOCATIONS, { waitUntil: "domcontentloaded" });
    const stamp = String(Date.now()).slice(-9);
    const type = await facilityType(page);
    const centreName = `QA 1753 Health Centre ${stamp}`;
    const centreCode = `QA1753HC${stamp}`;
    const centre = await createFacility(page, type.id, centreName, centreCode);
    const post = await createFacility(
      page,
      type.id,
      `QA 1753 Aid Post ${stamp}`,
      `QA1753AP${stamp}`,
    );
    try {
      await page.goto(`${LOCATIONS}?id=${post}`, {
        waitUntil: "domcontentloaded",
      });
      const form = page.getByTestId(`locations-form-${post}`);
      await expect(form).toBeVisible({ timeout: NAV_TIMEOUT });
      const picker = form.locator(`#supervising-${post}`);
      await picker.fill(centreCode);
      await page.getByRole("option", { name: new RegExp(centreName) }).click();
      await form.getByTestId("locations-save").click();
      await expect(page.locator(".locationsToast").first()).toContainText(
        "saved.",
        { timeout: UI_TIMEOUT },
      );
      expect((await supervisorOf(page, post))?.id).toBe(centre);
      await expect(form).toBeHidden({ timeout: UI_TIMEOUT });

      await page.goto(`${LOCATIONS}?id=${post}`, {
        waitUntil: "domcontentloaded",
      });
      await expect(form.locator(`#supervising-${post}`)).toHaveValue(
        centreName,
        { timeout: NAV_TIMEOUT },
      );

      await form
        .locator(`#supervising-${post}`)
        .locator("xpath=..")
        .getByRole("button", { name: "Clear selected item" })
        .click();
      await form.getByTestId("locations-save").click();
      await expect(page.locator(".locationsToast").first()).toContainText(
        "saved.",
        { timeout: UI_TIMEOUT },
      );
      expect(await supervisorOf(page, post)).toBeNull();
    } finally {
      await deactivate(page, [post, centre]);
    }
  });

  test("a supervising facility that would close a loop is refused with the reason", async ({
    page,
  }) => {
    await page.goto(LOCATIONS, { waitUntil: "domcontentloaded" });
    const stamp = String(Date.now()).slice(-9);
    const type = await facilityType(page);
    const centreName = `QA 1753 Loop Centre ${stamp}`;
    const centre = await createFacility(
      page,
      type.id,
      centreName,
      `QA1753LC${stamp}`,
    );
    const postName = `QA 1753 Loop Post ${stamp}`;
    const postCode = `QA1753LP${stamp}`;
    const post = await createFacility(
      page,
      type.id,
      postName,
      postCode,
      centre,
    );
    try {
      await page.goto(`${LOCATIONS}?id=${centre}`, {
        waitUntil: "domcontentloaded",
      });
      const form = page.getByTestId(`locations-form-${centre}`);
      await expect(form).toBeVisible({ timeout: NAV_TIMEOUT });
      await form.locator(`#supervising-${centre}`).fill(postCode);
      await page.getByRole("option", { name: new RegExp(postName) }).click();
      await form.getByTestId("locations-save").click();

      await expect(
        form.getByText(
          `${postName} is already supervised, directly or not, by ${centreName}`,
        ),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      expect(await supervisorOf(page, centre)).toBeNull();
      expect((await supervisorOf(page, post))?.id).toBe(centre);
    } finally {
      await deactivate(page, [post, centre]);
    }
  });

  test("an import links a facility to a supervisor named later in the file and says which rows load without one", async ({
    page,
  }) => {
    await page.goto(`${LOCATIONS}/import`, { waitUntil: "domcontentloaded" });
    await expect(page.getByTestId("locations-import")).toBeVisible({
      timeout: NAV_TIMEOUT,
    });
    const stamp = String(Date.now()).slice(-9);
    const type = await facilityType(page);
    const postCode = `QA1753IP${stamp}`;
    const centreCode = `QA1753IC${stamp}`;
    const orphanCode = `QA1753IO${stamp}`;
    const centreName = `QA 1753 Imported Centre ${stamp}`;
    const missing = `QA 1753 Nowhere ${stamp}`;
    const csv = [
      "type,code,name,active,supervisingFacility",
      `${type.name},${postCode},QA 1753 Imported Post ${stamp},Y,${centreCode}`,
      `${type.name},${centreCode},${centreName},Y,`,
      `${type.name},${orphanCode},QA 1753 Imported Orphan ${stamp},Y,${missing}`,
    ].join("\n");
    const created: string[] = [];
    try {
      await page.locator('input[type="file"]').setInputFiles({
        name: `organizations-qa-1753-${stamp}.csv`,
        mimeType: "text/csv",
        buffer: Buffer.from(`${csv}\n`),
      });
      await page.getByTestId("locations-import-preview").click();
      await expect(
        page.getByTestId("locations-import-count-new"),
      ).toContainText("3", { timeout: UI_TIMEOUT });
      await expect(
        page.getByTestId("locations-import-supervising-skipped"),
      ).toContainText("Rows that load without their supervising facility: 1");
      await expect(page.getByTestId("locations-import-row-warning")).toHaveText(
        `supervising facility '${missing}' not found, so the facility loads without it`,
      );

      await page.getByTestId("locations-import-apply").click();
      const confirm = page.getByRole("dialog");
      await expect(
        confirm.getByTestId("locations-import-confirm-supervising-skipped"),
      ).toContainText("Rows that load without their supervising facility: 1");
      await confirm.getByRole("button", { name: "Apply" }).click();
      const done = page.getByTestId("locations-import-done");
      await expect(done).toBeVisible({ timeout: NAV_TIMEOUT });
      await expect(
        done.getByTestId("locations-import-supervising-skipped"),
      ).toBeVisible();

      const post = await idOf(page, postCode);
      const centre = await idOf(page, centreCode);
      const orphan = await idOf(page, orphanCode);
      created.push(post, centre, orphan);
      const supervisor = await supervisorOf(page, post);
      expect(supervisor?.id).toBe(centre);
      expect(supervisor?.name).toBe(centreName);
      expect(await supervisorOf(page, orphan)).toBeNull();

      const exported = await page.request.get(
        `${API}/rest/locations/export?view=organizations&q=${postCode}`,
      );
      expect(exported.ok()).toBeTruthy();
      const lines = (await exported.text()).trim().split(/\r?\n/);
      const header = lines[0].split(",");
      const row = lines
        .find((line) => line.includes(postCode))
        ?.split(",") as string[];
      expect(row[header.indexOf("supervisingFacility")]).toBe(centreCode);
    } finally {
      await deactivate(page, created);
    }
  });
});
