import { randomInt } from "node:crypto";
import { test, expect, Page } from "../../../helpers/test-base";
import { NAV_TIMEOUT, UI_TIMEOUT } from "../../../helpers/timeouts";

/**
 * OGC-1015 slice 1: every instrument in one register. A balance that sends no
 * results is added from the Instruments list with its kind, serial number,
 * location and the tests it is used for; it is listed beside the analyzers as
 * not connected and in service, found by its serial number, filtered by
 * connection, edited, retired and restored, all through the screen. It is
 * never deleted (FR-A5): the spec leaves it retired under a random name.
 */

const API = "/api/OpenELIS-Global";

async function retireInstrument(page: Page, id: string) {
  await page.evaluate(
    async ({ api, id }) => {
      const csrf = localStorage.getItem("CSRF") || "";
      await fetch(`${api}/rest/analyzer/analyzers/${id}/retire`, {
        method: "POST",
        credentials: "include",
        headers: { "X-CSRF-Token": csrf },
      });
    },
    { api: API, id },
  );
}

async function rowAction(page: Page, id: string, action: string) {
  await page.getByTestId(`analyzer-row-overflow-${id}`).click();
  await page.getByTestId(`analyzer-action-${action}-${id}`).click();
}

test.describe("OGC-1015 instrument register", () => {
  let createdId = "";

  test.afterEach(async ({ page }) => {
    if (createdId) {
      await retireInstrument(page, createdId);
      createdId = "";
    }
  });

  test("a balance that sends no results is registered, edited, retired and restored from the Instruments list, never deleted", async ({
    page,
  }) => {
    test.setTimeout(180_000);
    const suffix = randomInt(100000, 999999);
    const name = `PW Balance ${suffix}`;
    const serial = `PWB-${suffix}`;

    await page.goto("/analyzers", {
      waitUntil: "domcontentloaded",
      timeout: NAV_TIMEOUT,
    });
    await expect(
      page.getByRole("heading", { name: "Instruments", exact: true }),
    ).toBeVisible({ timeout: NAV_TIMEOUT });

    await test.step("the form says what is missing before it saves", async () => {
      await page.getByTestId("add-instrument-button").click();
      const form = page.getByTestId("instrument-form");
      await expect(
        form.getByRole("heading", { name: "Add a not-connected instrument" }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(form.getByLabel("Name (required)")).toBeVisible();
      await form.getByTestId("instrument-form-save").click();
      await expect(form.getByText("Enter a name.")).toBeVisible();
      await expect(form.getByText("Choose a kind.")).toBeVisible();
      await expect(
        form.getByText("Choose at least one test this instrument is used for."),
      ).toBeVisible();
    });

    await test.step("the balance is added with its kind, serial, room and test", async () => {
      const form = page.getByTestId("instrument-form");
      await form.getByLabel("Name (required)").fill(name);
      const kind = form.getByRole("combobox", { name: "Kind (required)" });
      await kind.click();
      await kind.fill("balance");
      await form.getByRole("option", { name: "Analytical balance" }).click();
      await form.getByLabel("Serial number").fill(serial);
      await form.getByLabel("Location (room)").fill("Room 4");
      await form
        .getByRole("combobox", { name: /^Used for \(tests, required\)/ })
        .click();
      await form.getByRole("option").first().click();
      await page.keyboard.press("Escape");

      const created = page.waitForResponse(
        (response) =>
          response.url().endsWith("/rest/analyzer/instruments") &&
          response.request().method() === "POST",
      );
      await form.getByTestId("instrument-form-save").click();
      const body = await (await created).json();
      createdId = String(body.id || "");
      expect(createdId).not.toBe("");
      await expect(page.getByTestId("instrument-saved-notice")).toContainText(
        `${name} saved.`,
        { timeout: UI_TIMEOUT },
      );
      await expect(page.getByTestId("instrument-form")).toBeHidden();
    });

    const row = () => page.getByTestId(`analyzer-row-${createdId}`);

    await test.step("it is listed as not connected and in service, found by its serial", async () => {
      await page.getByTestId("analyzer-search-input").fill(serial);
      await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(row()).toContainText(name);
      await expect(row()).toContainText("Not connected");
      await expect(row()).toContainText("In service");
      await expect(row()).toContainText("Room 4");
      await expect(
        page.getByTestId(`analyzer-kind-${createdId}`),
      ).toContainText("Analytical balance");
      await page.getByTestId(`analyzer-row-overflow-${createdId}`).click();
      await expect(
        page.getByTestId(`analyzer-action-edit-details-${createdId}`),
      ).toBeVisible();
      await expect(
        page.getByTestId(`analyzer-action-edit-setup-${createdId}`),
      ).toHaveCount(0);
      await expect(
        page.getByTestId(`analyzer-action-view-results-${createdId}`),
      ).toHaveCount(0);
      await expect(
        page.getByTestId(`analyzer-action-delete-${createdId}`),
      ).toHaveCount(0);
      await page.keyboard.press("Escape");
    });

    await test.step("the connection filter keeps it under not connected only", async () => {
      await page.getByTestId("analyzer-connection-filter").click();
      await page
        .getByRole("option", { name: "Connected", exact: true })
        .click();
      await expect(row()).toHaveCount(0, { timeout: UI_TIMEOUT });
      await page.getByTestId("analyzer-connection-filter").click();
      await page.getByRole("option", { name: "Not connected" }).click();
      await expect(row()).toBeVisible({ timeout: UI_TIMEOUT });
    });

    await test.step("its details are edited from the list", async () => {
      await rowAction(page, createdId, "edit-details");
      const form = page.getByTestId("instrument-form");
      await expect(
        form.getByRole("heading", { name: `Edit ${name}` }),
      ).toBeVisible({ timeout: UI_TIMEOUT });
      await expect(form.getByLabel("Serial number")).toHaveValue(serial);
      await form.getByLabel("Location (room)").fill("Room 7");
      await form.getByTestId("instrument-form-save").click();
      await expect(form).toBeHidden({ timeout: UI_TIMEOUT });
      await expect(row()).toContainText("Room 7", { timeout: UI_TIMEOUT });
    });

    await test.step("it is retired, shown with retired instruments and restored", async () => {
      await rowAction(page, createdId, "retire");
      await page.getByRole("button", { name: "Retire instrument" }).click();
      await expect(row()).toHaveCount(0, { timeout: UI_TIMEOUT });
      await page.locator("label[for='analyzer-show-retired']").click();
      await expect(row()).toContainText("Retired", { timeout: UI_TIMEOUT });
      await expect(row()).not.toContainText("In service");
      await rowAction(page, createdId, "restore");
      await page.getByRole("button", { name: "Restore instrument" }).click();
      await expect(row()).toContainText("In service", { timeout: UI_TIMEOUT });
    });

    await test.step("it is retired again, with no way to delete it", async () => {
      await page.getByTestId(`analyzer-row-overflow-${createdId}`).click();
      await expect(
        page.getByTestId(`analyzer-action-delete-${createdId}`),
      ).toHaveCount(0);
      await page.getByTestId(`analyzer-action-retire-${createdId}`).click();
      await page.getByRole("button", { name: "Retire instrument" }).click();
      await expect(row()).toContainText("Retired", { timeout: UI_TIMEOUT });
      createdId = "";
    });
  });
});
