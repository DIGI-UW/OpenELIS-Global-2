import { Page } from "@playwright/test";
import { test, expect } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1498: a sampling site added on the Locations page keeps the short name
 * typed for it instead of taking the site code, and an edit keeps it too.
 */

const API = "/api/OpenELIS-Global";
const SITES = "/MasterListsPage/locations/sites";

async function deactivate(page: Page, ids: string[]) {
  if (!ids.length) {
    return;
  }
  await page.evaluate(
    async ({ api, ids }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      await fetch(`${api}/rest/locations/organizations/active`, {
        method: "POST",
        credentials: "include",
        headers: { "Content-Type": "application/json", "X-CSRF-Token": csrf },
        body: JSON.stringify({ ids, active: false, includeChildren: true }),
      });
    },
    { api: API, ids },
  );
}

async function storedShortName(page: Page, id: string): Promise<string> {
  const response = await page.request.get(
    `${API}/rest/locations/organizations/${id}`,
  );
  expect(response.status()).toBe(200);
  return (await response.json()).row.shortName;
}

test("a sampling site keeps the short name typed when it is added and when it is edited", async ({
  page,
}) => {
  const stamp = Date.now().toString().slice(-7);
  const name = `QA 1498 site ${stamp}`;
  const code = `QA1498-${stamp}`;
  const created: string[] = [];

  try {
    await page.goto(SITES, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await page.getByTestId("locations-add").click();
    const form = page.getByTestId("locations-form-new");
    await expect(form).toBeVisible({ timeout: UI_TIMEOUT });
    await form.locator("#name-new").fill(name);
    await form.locator("#shortName-new").fill("QA short 1498");
    await form.getByLabel("Code Value").fill(code);
    const added = page.waitForResponse(
      (response) =>
        response.url().endsWith("/rest/locations/organizations") &&
        response.request().method() === "POST",
    );
    await form.getByTestId("locations-save").click();
    const response = await added;
    expect(response.status()).toBe(201);
    const id = String((await response.json()).detail.row.id);
    created.push(id);
    await expect(page.getByText(`${name} added.`)).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    expect(await storedShortName(page, id)).toBe("QA short 1498");

    await page.goto(`${SITES}?id=${id}`, {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    const shortName = page.locator(`#shortName-${id}`);
    await expect(shortName).toHaveValue("QA short 1498", {
      timeout: UI_TIMEOUT,
    });

    await shortName.fill("QA weir 1498");
    await page
      .getByTestId(`locations-form-${id}`)
      .getByTestId("locations-save")
      .click();
    await expect(page.getByText(`${name} saved.`)).toBeVisible({
      timeout: UI_TIMEOUT,
    });
    expect(await storedShortName(page, id)).toBe("QA weir 1498");
  } finally {
    await deactivate(page, created);
  }
});
